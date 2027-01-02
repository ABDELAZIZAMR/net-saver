package com.zizo.netsaver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.random.Random

class SaverVpnService : VpnService() {
    companion object {
        const val ACTION_START = "start"
        const val ACTION_STOP = "stop"
        const val ACTION_RESTART = "restart"
        @Volatile var running = false
        @Volatile var lastError: String = ""
        @Volatile var lastAttemptAt: Long = 0L
        @Volatile var lastStartedAt: Long = 0L
        @Volatile var controlledCount: Int = 0
        val passedPackets = java.util.concurrent.atomic.AtomicLong(0)
        val passedBytes = java.util.concurrent.atomic.AtomicLong(0)
        val blockedPackets = java.util.concurrent.atomic.AtomicLong(0)
        val blockedBytes = java.util.concurrent.atomic.AtomicLong(0)
        val throttledBytes = java.util.concurrent.atomic.AtomicLong(0)
        val perPkgPassed = ConcurrentHashMap<String, Long>()
        val perPkgBlocked = ConcurrentHashMap<String, Long>()
        val events = java.util.ArrayDeque<String>()
        fun logEvent(e: String) {
            val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            synchronized(events) { events.addFirst("$t  $e"); while (events.size > 100) events.removeLast() }
        }
        fun snapshot() = longArrayOf(passedPackets.get(), passedBytes.get(),
            blockedPackets.get(), blockedBytes.get(), throttledBytes.get())
    }

    private var tun: ParcelFileDescriptor? = null
    @Volatile private var alive = false
    @Volatile private var generation = 0
    private val lifecycleLock = Any()
    // Per-packet SharedPreferences reads (controlled() scans every key)
    // were the hot path; snapshot them and refresh at most every 2s.
    @Volatile private var cachedAt = 0L
    @Volatile private var cachedControlled: Set<String> = emptySet()
    @Volatile private var cachedBlocked: Set<String> = emptySet()
    @Volatile private var cachedProfile = "home"
    private fun refreshCacheIfStale() {
        val now = System.currentTimeMillis()
        if (now - cachedAt < 2000) return
        synchronized(lifecycleLock) {
            if (now - cachedAt < 2000) return
            cachedControlled = Prefs.controlled(this)
            cachedBlocked = Prefs.blocked(this)
            cachedProfile = Prefs.profile(this)
            cachedAt = now
        }
    }
    private val writeLock = Any()
    private var out: FileOutputStream? = null
    private val overLimit = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var deviceOverBudget = false
    @Volatile private var outsideWindow = false
    @Volatile private var timeOver = false
    private var lastPassedBytes = 0L
    private val pacers = ConcurrentHashMap<String, Smart.BurstPacer>()
    private val alerted = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var autoSaverActive = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopAll(); stopSelf() }
            // Restart in the same instance: the old stopSelf()+600ms-later
            // start raced Android service teardown and could lose the start.
            ACTION_RESTART -> { stopAll(); startVpn() }
            else -> startVpn()
        }
        return START_STICKY
    }

    override fun onRevoke() {
        val wanted = Prefs.controlWanted(this)
        stopAll()
        if (wanted) {
            logEvent("⚠️ التحكم اتقفل من بره التطبيق (VPN تاني أو من الإعدادات)")
            alert(null, "التحكم اتقفل من بره التطبيق. افتح ترشيد النت وشغّله تاني.")
        }
        super.onRevoke()
    }
    override fun onDestroy() { stopAll(); super.onDestroy() }

    /** A failed start always records a named reason (Prefs + event log +
     *  notification). The old code stopSelf()ed silently on every failure,
     *  so control simply looked dead with nothing to act on. */
    private fun failStart(code: String, detail: String = "") {
        val text = ControlDiag.describe(code, detail)
        lastError = "$code|$detail"
        Prefs.setLastControlError(this, code, detail)
        logEvent("❌ $text")
        alert(null, "$text. ${ControlDiag.advice(code)}", urgent = true)
        alive = false; running = false
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (e: Exception) { }
        stopSelf()
    }

    private fun goForeground(): Boolean = try {
        // Explicit specialUse type: required on Android 14+ targets.
        val type = ControlDiag.fgsType(android.os.Build.VERSION.SDK_INT)
        if (type != 0) startForeground(1, notification(), type)
        else startForeground(1, notification())
        true
    } catch (e: Exception) {
        failStart("foreground", e.javaClass.simpleName)
        false
    }

    /** Builds and establishes the tunnel. Returns (fd, added, skipped).
     *  IPv6 first; some devices reject the v6 route, so fall back to
     *  IPv4-only instead of failing the whole start. */
    private fun establish(controlled: List<String>, ipv6: Boolean):
            Triple<ParcelFileDescriptor?, Int, List<String>> {
        val builder = Builder()
            .setSession("ترشيد النت")
            .addAddress("10.7.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .setMtu(1400)
        if (ipv6) {
            builder.addAddress("fd00:7::2", 128)
                .addRoute("::", 0)
                .addDnsServer("2001:4860:4860::8888")
        }
        var added = 0; val skipped = ArrayList<String>()
        for (pkg in controlled) {
            try { builder.addAllowedApplication(pkg); added++ }
            catch (e: Exception) { skipped.add(pkg) }
        }
        if (added == 0) return Triple(null, 0, skipped)
        val fd = try { builder.establish() } catch (e: Exception) { null }
        return Triple(fd, added, skipped)
    }

    private fun startVpn(): Unit = synchronized(lifecycleLock) {
        if (alive) { logEvent("▶️ التحكم شغال أصلًا"); return }
        lastAttemptAt = System.currentTimeMillis()
        Prefs.setLastControlAttempt(this, lastAttemptAt)
        // Foreground FIRST, before any check that can return: a service
        // started with startForegroundService that stops without calling
        // startForeground crashes with ForegroundServiceDidNotStartInTime.
        if (!goForeground()) return
        val controlled = Prefs.controlled(this).filter { it != packageName }
        controlledCount = controlled.size
        if (controlled.isEmpty()) { failStart("no_apps"); return }
        if (VpnService.prepare(this) != null) { failStart("consent_needed"); return }
        var (established, added, skipped) = establish(controlled, ipv6 = true)
        var ipv6 = true
        if (established == null && added > 0) {
            val retry = establish(controlled, ipv6 = false)
            if (retry.first != null) {
                established = retry.first; added = retry.second
                skipped = retry.third; ipv6 = false
                logEvent("ℹ️ نفق IPv6 اترفض، التحكم اشتغل IPv4 بس")
            }
        }
        if (added == 0) { failStart("apps_missing", skipped.joinToString()); return }
        if (established == null) { failStart("establish_null"); return }
        tun = established
        out = FileOutputStream(established.fileDescriptor)
        cachedAt = 0L; refreshCacheIfStale()
        alive = true; running = true
        lastError = ""; Prefs.clearLastControlError(this)
        lastStartedAt = System.currentTimeMillis()
        Prefs.setLastControlOk(this, lastStartedAt)
        val gen = ++generation
        logEvent("▶️ التحكم اشتغل على $added برنامج" +
            (if (ipv6) " (IPv4+IPv6)" else " (IPv4 بس)") +
            (if (skipped.isEmpty()) "" else " — اتخطى غير المثبت: ${skipped.joinToString()}"))
        NotifCenter.record(this, NotifCenter.CAT_CONTROL, "التحكم اشتغل",
            "التحكم اشتغل على $added برنامج" + (if (ipv6) " (IPv4+IPv6)" else " (IPv4 بس)"))
        refreshControlNotification()
        thread(name = "tun-reader") { readLoop(gen) }
        thread(name = "limit-check") { limitLoop(gen) }
    }

    /** Persistent control-status notification: always visible while
     *  control runs (ongoing, cannot be swiped away), shows live state,
     *  and tapping it opens the notifications tab. Refreshed every
     *  limit-check pass (15s) with current counts. */
    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel("saver", "حالة التحكم", NotificationManager.IMPORTANCE_LOW))
        val open = android.app.PendingIntent.getActivity(this, 45,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("open_tab", 4),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                android.app.PendingIntent.FLAG_IMMUTABLE)
        val prof = Smart.profile(Prefs.profile(this)).name
        val unread = NotifCenter.unread(this)
        val todayBytes = listOf(true, false).sumOf { w ->
            (UsageRepo.usage(this, w, UsageRepo.startOfDay()) ?: emptyList()).sumOf { it.bytes } }
        val limitMb = Family.effectiveLimitMb(Prefs.deviceDailyMb(this),
            Prefs.bonusMbToday(this))
        val barPct = Family.usageBarPct(todayBytes, limitMb)
        val usageLine = "استخدامي النهارده: ${UsageRepo.fmt(todayBytes)}" +
            if (limitMb > 0) " من $limitMb MB ($barPct%)" else " • من غير حد يومي"
        val text = usageLine + " • بيتحكم في ${Prefs.controlled(this).size} برنامج • بروفايل $prof" +
            (if (overLimit.isNotEmpty()) " • ممنوع فوق الحد: ${overLimit.size}" else "") +
            (if (unread > 0) " • $unread إشعار جديد" else "")
        return (if (android.os.Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "saver") else @Suppress("DEPRECATION") Notification.Builder(this))
            .setContentTitle("🛡 شبكتي — $usageLine")
            .setContentText(text)
            .apply { if (barPct >= 0) setProgress(100, barPct, false) }
            .setStyle(Notification.BigTextStyle().bigText(
                "$text\nعدّى ${UsageRepo.fmt(passedBytes.get())} • اتحجب ${UsageRepo.fmt(blockedBytes.get())}" +
                "\nدوس عشان تشوف الإشعارات"))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(open).setOngoing(true).setShowWhen(false)
            .build()
    }
    private fun refreshControlNotification() {
        if (!alive) return
        try { getSystemService(NotificationManager::class.java).notify(1, notification()) }
        catch (e: Exception) { }
    }

    private fun stopAll(): Unit = synchronized(lifecycleLock) {
        if (alive) { logEvent("⏹ التحكم وقف")
            NotifCenter.record(this, NotifCenter.CAT_CONTROL, "التحكم وقف",
                "التحكم وقف، فالمنع والحدود والسرعة مش شغالين دلوقتي") }
        alive = false; running = false; generation++
        try { out?.close() } catch (e: Exception) { }
        out = null
        try { tun?.close() } catch (e: Exception) { }
        tun = null
        overLimit.clear(); pacers.clear()
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (e: Exception) { }
        TcpConn.closeAll(); UdpConn.closeAll()
    }

    private fun limitLoop(gen: Int) {
        while (alive && gen == generation) {
            try {
                val dayKey = UsageRepo.startOfDay()
                // Without usage permission every total reads 0 and the
                // daily limit would silently never fire. Say so, once a day.
                if (!UsageRepo.hasPermission(this) &&
                    Prefs.controlled(this).any { Prefs.dailyLimitMb(this, it) > 0 } &&
                    alerted.add("noperm:$dayKey")) {
                    logEvent("⚠️ إذن بيانات الاستخدام مش مفعّل: الحد اليومي مش هيتنفذ")
                    alert(null, "إذن بيانات الاستخدام مش مفعّل، فالحد اليومي مش بيتنفذ. فعّله من التطبيق",
                        urgent = true)
                }
                for (pkg in Prefs.controlled(this)) {
                    val limitMb = Prefs.dailyLimitMb(this, pkg)
                    if (limitMb <= 0) overLimit.remove(pkg)
                    if (limitMb > 0) {
                        val used = UsageRepo.todayTotalBytes(this, pkg)
                        val limitBytes = limitMb * 1_000_000L
                        if (used >= limitBytes) {
                            overLimit.add(pkg)
                            if (alerted.add("$pkg:$dayKey:100")) {
                                logEvent("⛔ $pkg عدّى حدّه اليومي (${limitMb} MB) واتمنع")
                                alert(pkg, "عدّى حدّه اليومي (${limitMb} MB) واتمنع من النت لآخر اليوم", urgent = true)
                            }
                        } else {
                            overLimit.remove(pkg)
                            if (used >= limitBytes * 4 / 5 && alerted.add("$pkg:$dayKey:80"))
                                alert(pkg, "قرب من حدّه اليومي: استهلك ${UsageRepo.fmt(used)} من ${limitMb} MB (عدّى 80%)", urgent = true)
                        }
                    }
                }
                if (Prefs.autoSaver(this)) {
                    var total = 0L
                    for (w in listOf(true, false))
                        total += (UsageRepo.usage(this, w, UsageRepo.startOfDay()) ?: emptyList()).sumOf { it.bytes }
                    val active = total >= Prefs.autoThresholdMb(this) * 1_000_000L
                    if (active && !autoSaverActive) alert(null, "وضع التوفير التلقائي اشتغل: سرعة البرامج المتحكم فيها قلّت")
                    autoSaverActive = active
                } else autoSaverActive = false
                deviceBudgetCheck()
                val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                val outWin = !Family.inWindow(Prefs.allowedStart(this),
                    Prefs.allowedEnd(this), hour)
                if (outWin && !outsideWindow)
                    alert(null, "بره وقت النت المسموح (${Prefs.allowedStart(this)}:00–${Prefs.allowedEnd(this)}:00): البرامج المتحكم فيها ممنوعة دلوقتي", urgent = true)
                outsideWindow = outWin
                // Real net-active time: count 15s slices with traffic.
                val passed = passedBytes.get()
                if (passed > lastPassedBytes) Prefs.addNetSecToday(this, 15)
                lastPassedBytes = passed
                val effMin = Family.effectiveMinutes(
                    Prefs.allowedHours(this), Prefs.bonusMinToday(this))
                val over = effMin > 0 && Prefs.netSecToday(this) >= effMin * 60L
                if (over && !timeOver)
                    alert(null, "وقت النت النهارده خلص (${Family.fmtDuration(effMin)}): البرامج المتحكم فيها ممنوعة لآخر اليوم", urgent = true)
                timeOver = over
                smartAlertCheck()
                refreshControlNotification()
            } catch (e: Exception) { }
            if (alerted.size > 500) alerted.clear()
            try { Thread.sleep(15_000) } catch (e: InterruptedException) { break }
        }
    }

    /** Per-phone budget (default target: 2.2GB/day, 66GB/month from a
     *  200GB bundle on 3 phones): instant urgent alert at 80% and 100%. */
    private fun deviceBudgetCheck() {
        val day = UsageRepo.startOfDay()
        val dailyMb = Family.effectiveLimitMb(Prefs.deviceDailyMb(this), Prefs.bonusMbToday(this))
        if (dailyMb > 0) {
            var total = 0L
            for (w in listOf(true, false))
                total += (UsageRepo.usage(this, w, day) ?: emptyList()).sumOf { it.bytes }
            val limit = dailyMb * 1_000_000L
            deviceOverBudget = total >= limit
            if (total >= limit && alerted.add("device:$day:100"))
                alert(null, "⛔ التليفون ده عدّى حصته اليومية: ${UsageRepo.fmt(total)} من ${dailyMb} MB", urgent = true)
            else if (total >= limit * 4 / 5 && alerted.add("device:$day:80"))
                alert(null, "⚠️ التليفون ده قرب من حصته اليومية: ${UsageRepo.fmt(total)} من ${dailyMb} MB (عدّى 80%)", urgent = true)
        }
        if (dailyMb <= 0) deviceOverBudget = false
        val monthlyGb = Prefs.deviceMonthlyGb(this)
        if (monthlyGb > 0) {
            val used = (UsageRepo.usage(this, true, UsageRepo.startOfMonth())
                ?: emptyList()).sumOf { it.bytes }
            val limit = monthlyGb * 1_000_000_000L
            val month = UsageRepo.startOfMonth()
            if (used >= limit && alerted.add("device:$month:100"))
                alert(null, "⛔ التليفون ده عدّى حصته الشهرية: ${UsageRepo.fmt(used)} من $monthlyGb GB", urgent = true)
            else if (used >= limit * 4 / 5 && alerted.add("device:$month:80"))
                alert(null, "⚠️ التليفون ده قرب من حصته الشهرية: ${UsageRepo.fmt(used)} من $monthlyGb GB (عدّى 80%)", urgent = true)
        }
    }

    /** Smart alert, at most once a day: quota forecast says the bundle
     *  will run out before month end, or usage already passed 80%. */
    private fun smartAlertCheck() {
        if (!Prefs.smartAlerts(this) || Prefs.quotaGb(this) <= 0) return
        val today = UsageRepo.startOfDay()
        val usedMonth = (UsageRepo.usage(this, true, UsageRepo.startOfMonth())
            ?: emptyList()).sumOf { it.bytes }
        val last7 = UsageRepo.series(this, true, 1) ?: return
        val avg = if (last7.isEmpty()) 0 else last7.sum() / last7.size
        val cal = java.util.Calendar.getInstance()
        val daysLeft = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH) -
            cal.get(java.util.Calendar.DAY_OF_MONTH)
        val f = Smart.forecast(Prefs.quotaGb(this), usedMonth, avg, daysLeft) ?: return
        // Instant alert the moment the bundle itself crosses 80%/100%,
        // once per crossing per day; forecast warning stays once a day.
        val cross = when {
            f.usedBytes >= f.quotaBytes -> 100
            f.usedBytes >= f.quotaBytes * 4 / 5 -> 80
            else -> 0 }
        if (cross > 0 && Prefs.lastQuotaAlert(this) != "$today:$cross") {
            Prefs.setLastQuotaAlert(this, "$today:$cross")
            alert(null, if (cross == 100)
                "⛔ الباقة خلصت: استهلكت ${UsageRepo.fmt(f.usedBytes)} من ${Prefs.quotaGb(this)} GB"
                else "⚠️ عدّيت 80% من الباقة: ${UsageRepo.fmt(f.usedBytes)} من ${Prefs.quotaGb(this)} GB",
                urgent = true)
        }
        if (f.level >= 1 && Prefs.lastSmartAlertDay(this) != today) {
            Prefs.setLastSmartAlertDay(this, today)
            alert(null, when (f.level) {
                3 -> "الباقة خلصت حسابيًا: استهلكت ${UsageRepo.fmt(f.usedBytes)} من ${Prefs.quotaGb(this)} GB"
                2 -> "تنبيه ذكي: بمعدلك الحالي الباقة هتخلص قبل آخر الشهر " +
                    "(متوقع ${UsageRepo.fmt(f.projectedBytes)} من ${Prefs.quotaGb(this)} GB)"
                else -> "تنبيه ذكي: قربت من حد الباقة " +
                    "(${UsageRepo.fmt(f.usedBytes)} من ${Prefs.quotaGb(this)} GB)"
            })
        }
    }

    internal fun isBlocked(pkg: String?): Boolean {
        // Only controlled apps enter the tunnel, so an unidentified owner
        // on Android 10+ (where lookup exists) fails closed, not open.
        if (pkg == null) {
            if (android.os.Build.VERSION.SDK_INT >= 29) return true
            refreshCacheIfStale()
            // API 24-28 has no owner lookup: device-wide limits and
            // block-all profiles still enforce on tunnel traffic.
            return deviceOverBudget || outsideWindow || timeOver ||
                Smart.profile(cachedProfile).blockControlled
        }
        refreshCacheIfStale()
        val prof = Smart.profile(cachedProfile)
        if (prof.blockControlled && cachedControlled.contains(pkg)) return true
        if (prof.id == "kids" && cachedControlled.contains(pkg) &&
            Smart.kidsNight(java.util.Calendar.getInstance()
                .get(java.util.Calendar.HOUR_OF_DAY))) return true
        if (cachedBlocked.contains(pkg) || overLimit.contains(pkg) ||
            deviceOverBudget || outsideWindow || timeOver) return true
        val sch = Prefs.schedule(this, pkg)
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return Prefs.inSchedule(sch[0], sch[1], hour)
    }

    internal fun speedFor(pkg: String?): Int {
        if (pkg == null) return 0
        val base = Prefs.speedKbps(this, pkg)
        var cap = base
        refreshCacheIfStale()
        val profileCap = Smart.profile(cachedProfile).speedCapKbps
        if (profileCap > 0 && cachedControlled.contains(pkg))
            cap = if (cap in 1..profileCap) cap else profileCap
        if (autoSaverActive) cap = if (cap in 1..512) cap else 512
        val devCap = Prefs.deviceSpeedKbps(this)
        if (devCap > 0 && cachedControlled.contains(pkg))
            cap = if (cap in 1..devCap) cap else devCap
        return cap
    }

    private fun alert(pkg: String?, text: String, urgent: Boolean = false) {
        val label = if (pkg == null) "ترشيد النت" else try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) { pkg }
        val cat = if (pkg != null || text.contains("حد") || text.contains("حصة") ||
            text.contains("الباقة") || text.contains("توفير")) NotifCenter.CAT_LIMIT
            else NotifCenter.CAT_CONTROL
        NotifCenter.post(this, cat, label, text, urgent, (pkg ?: "auto").hashCode())
    }

    /**
     * Adaptive burst pacing: a short burst fills the video buffer at once,
     * then the bucket refills at exactly the cap rate, so playback does not
     * stutter while the long-term average (the saving) is unchanged.
     * Upload and download have separate buckets so ACKs/requests never eat
     * the download budget. Wait is capped so a stall can never freeze a flow.
     */
    private fun throttle(uid: Int, bytes: Int, kbps: Int, download: Boolean) {
        if (kbps <= 0) return
        val key = "$uid:${if (download) "d" else "u"}:$kbps"
        val pacer = pacers.getOrPut(key) { Smart.BurstPacer(kbps) }
        val wait = pacer.reserve(bytes, System.currentTimeMillis())
        if (wait > 0) Thread.sleep(wait.coerceAtMost(2000))
    }

    private fun pkgForUid(uid: Int): String? =
        if (uid < 0) null else packageManager.getPackagesForUid(uid)?.firstOrNull()

    private fun readLoop(gen: Int) {
        val fd = tun?.fileDescriptor ?: return
        val input = FileInputStream(fd)
        val buf = ByteArray(32767)
        while (alive && gen == generation) {
            val n = try { input.read(buf) } catch (e: Exception) { break }
            if (n <= 0) continue
            val pkt = buf.copyOf(n)
            try { handle(pkt) } catch (e: Exception) { }
        }
    }

    private fun handle(pkt: ByteArray) {
        if (pkt.size < 20) return
        val version = (pkt[0].toInt() shr 4) and 0xF
        val ihl: Int; val proto: Int; val srcIp: ByteArray; val dstIp: ByteArray
        when (version) {
            4 -> {
                ihl = (pkt[0].toInt() and 0xF) * 4
                if (ihl < 20 || pkt.size < ihl) return
                proto = pkt[9].toInt() and 0xFF
                srcIp = pkt.copyOfRange(12, 16); dstIp = pkt.copyOfRange(16, 20)
            }
            6 -> {
                if (pkt.size < 40) return
                var next = pkt[6].toInt() and 0xFF
                var off = 40
                // walk extension headers (capped: a crafted packet must
                // not keep the reader thread busy)
                var hops = 0
                while (next in intArrayOf(0, 43, 60, 51) && hops++ < 8) {
                    if (pkt.size < off + 2) return
                    val len = if (next == 51) (pkt[off + 1].toInt() and 0xFF) * 4 + 8
                              else ((pkt[off + 1].toInt() and 0xFF) + 1) * 8
                    next = pkt[off].toInt() and 0xFF
                    off += len
                    if (off > pkt.size) return
                }
                if (next == 44) return // fragmented IPv6: dropped, apps retry unfragmented
                ihl = off; proto = next
                srcIp = pkt.copyOfRange(8, 24); dstIp = pkt.copyOfRange(24, 40)
            }
            else -> return
        }
        if (proto != 6 && proto != 17) {
            // ICMP/other: count as blocked so nothing leaks past control
            blockedPackets.incrementAndGet(); blockedBytes.addAndGet(pkt.size.toLong())
            return
        }
        // Full transport header must be present before any field access:
        // UDP needs 8 bytes, TCP at least 20. Short packets are dropped.
        if (proto == 17 && pkt.size < ihl + 8) return
        if (proto == 6 && pkt.size < ihl + 20) return
        if (pkt.size < ihl + 4) return
        val srcPort = u16(pkt, ihl); val dstPort = u16(pkt, ihl + 2)
        val uid = try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val cm = getSystemService(android.net.ConnectivityManager::class.java)
                cm.getConnectionOwnerUid(proto,
                    InetSocketAddress(addr(srcIp), srcPort),
                    InetSocketAddress(addr(dstIp), dstPort))
            } else -1
        } catch (e: Exception) { -1 }
        val pkg = pkgForUid(uid)
        if (isBlocked(pkg)) {
            blockedPackets.incrementAndGet(); blockedBytes.addAndGet(pkt.size.toLong())
            if (pkg != null) perPkgBlocked.merge(pkg, pkt.size.toLong()) { a, b -> a + b }
            if (blockedPackets.get() % 20L == 1L) logEvent("🚫 حُجبت حزمة ${pkt.size}B من ${pkg ?: "غير معروف"}")
            return
        }
        passedPackets.incrementAndGet(); passedBytes.addAndGet(pkt.size.toLong())
        if (pkg != null) perPkgPassed.merge(pkg, pkt.size.toLong()) { a, b -> a + b }
        when (proto) {
            17 -> UdpConn.handle(this, pkt, ihl, srcIp, dstIp, srcPort, dstPort, uid, speedFor(pkg), pkg)
            6 -> TcpConn.handle(this, pkt, ihl, srcIp, dstIp, srcPort, dstPort, uid, speedFor(pkg), pkg)
        }
    }

    fun writeTun(packet: ByteArray) {
        synchronized(writeLock) { try { out?.write(packet) } catch (e: Exception) { } }
    }

    fun pace(uid: Int, bytes: Int, kbps: Int, download: Boolean = true) {
        if (kbps > 0) throttledBytes.addAndGet(bytes.toLong())
        throttle(uid, bytes, kbps, download)
    }
    fun aliveNow() = alive

    // ---------- UDP ----------
    object UdpConn {
        private val map = ConcurrentHashMap<String, DatagramChannel>()
        private val seen = ConcurrentHashMap<String, Long>()
        fun closeAll() { map.values.forEach { try { it.close() } catch (e: Exception) { } }
            map.clear(); seen.clear() }
        private fun evictStale() {
            // v25: run at any size; below the old 256 threshold stale
            // flows and their reader threads were never cleaned up.
            val cutoff = System.currentTimeMillis() - 120_000
            for ((k, t) in seen) if (t < cutoff) {
                map.remove(k)?.let { try { it.close() } catch (e: Exception) { } }
                seen.remove(k)
            }
        }
        fun handle(svc: SaverVpnService, pkt: ByteArray, ihl: Int, srcIp: ByteArray,
                   dstIp: ByteArray, srcPort: Int, dstPort: Int, uid: Int, kbps: Int, pkg: String? = null) {
            if (pkt.size < ihl + 8) return
            val payload = pkt.copyOfRange(ihl + 8, pkt.size)
            val key = flowKey(srcIp, srcPort, dstIp, dstPort)
            seen[key] = System.currentTimeMillis(); evictStale()
            if (map.size >= 512 && !map.containsKey(key)) return
            var ch = map[key]
            if (ch == null || !ch.isOpen) {
                ch = DatagramChannel.open()
                svc.protect(ch.socket())
                ch.configureBlocking(true)
                try { ch.socket().soTimeout = 120_000 } catch (e: Exception) { }
                ch.connect(InetSocketAddress(addr(dstIp), dstPort))
                map[key] = ch
                val chan = ch
                thread(name = "udp-$srcPort") {
                    val rb = ByteBuffer.allocate(32767)
                    while (svc.aliveNow() && chan.isOpen) {
                        rb.clear()
                        val r = try { chan.read(rb) } catch (e: Exception) { break }
                        if (r <= 0) continue
                        if (svc.isBlocked(pkg)) break
                        svc.pace(uid, r, svc.speedFor(pkg))
                        val data = ByteArray(r); rb.flip(); rb.get(data)
                        svc.writeTun(buildPacket(dstIp, srcIp, 17,
                            udpSegment(dstPort, srcPort, data, dstIp, srcIp)))
                    }
                }
            }
            svc.pace(uid, payload.size, kbps, download = false)
            try { ch?.write(ByteBuffer.wrap(payload)) } catch (e: Exception) { }
        }
    }

    // ---------- TCP ----------
    object TcpConn {
        class Conn(val srcIp: ByteArray, val dstIp: ByteArray, val srcPort: Int, val dstPort: Int) {
            var channel: SocketChannel? = null
            var clientSeq: Long = 0
            val pending = java.util.TreeMap<Long, ByteArray>()
            var serverSeq: Long = Random.nextInt(1, Int.MAX_VALUE).toLong()
            @Volatile var open = true
        }
        private val map = ConcurrentHashMap<String, Conn>()
        fun closeAll() {
            map.values.forEach { it.open = false; try { it.channel?.close() } catch (e: Exception) { } }
            map.clear()
        }
        fun handle(svc: SaverVpnService, pkt: ByteArray, ihl: Int, srcIp: ByteArray,
                   dstIp: ByteArray, srcPort: Int, dstPort: Int, uid: Int, kbps: Int, pkg: String? = null) {
            if (pkt.size < ihl + 20) return
            val dataOff = ((pkt[ihl + 12].toInt() shr 4) and 0xF) * 4
            if (dataOff < 20 || ihl + dataOff > pkt.size) return
            val flags = pkt[ihl + 13].toInt() and 0xFF
            val seq = u32(pkt, ihl + 4)
            val payload = if (pkt.size > ihl + dataOff) pkt.copyOfRange(ihl + dataOff, pkt.size)
                          else ByteArray(0)
            val syn = flags and 0x02 != 0; val ackF = flags and 0x10 != 0
            val fin = flags and 0x01 != 0; val rst = flags and 0x04 != 0
            val key = flowKey(srcIp, srcPort, dstIp, dstPort)
            if (rst) { map.remove(key)?.let { it.open = false; try { it.channel?.close() } catch (e: Exception) { } }; return }
            if (syn && !ackF) {
                if (map.size >= 256 && !map.containsKey(key)) return
                val conn = Conn(srcIp, dstIp, srcPort, dstPort)
                conn.clientSeq = seq + 1
                map[key] = conn
                thread(name = "tcp-$srcPort") {
                    try {
                        val ch = SocketChannel.open()
                        svc.protect(ch.socket())
                        ch.configureBlocking(true)
                try { ch.socket().soTimeout = 120_000 } catch (e: Exception) { }
                        ch.socket().tcpNoDelay = true
                        ch.connect(InetSocketAddress(addr(dstIp), dstPort))
                        conn.channel = ch
                        svc.writeTun(buildPacket(dstIp, srcIp, 6, tcpSegment(
                            dstPort, srcPort, conn.serverSeq, conn.clientSeq, 0x12, ByteArray(0), dstIp, srcIp)))
                        conn.serverSeq += 1
                        val rb = ByteBuffer.allocate(16384)
                        while (svc.aliveNow() && conn.open) {
                            rb.clear()
                            val r = try { ch.read(rb) } catch (e: Exception) { break }
                            if (r < 0) break
                            if (r == 0) continue
                            if (svc.isBlocked(pkg)) break
                            var off = 0
                            while (off < r) {
                                val chunk = minOf(1200, r - off)
                                val data = ByteArray(chunk); rb.position(off); rb.get(data)
                                svc.pace(uid, chunk, svc.speedFor(pkg))
                                svc.writeTun(buildPacket(dstIp, srcIp, 6, tcpSegment(
                                    dstPort, srcPort, conn.serverSeq, conn.clientSeq, 0x18, data, dstIp, srcIp)))
                                conn.serverSeq += chunk; off += chunk
                            }
                        }
                    } catch (e: Exception) {
                        svc.writeTun(buildPacket(dstIp, srcIp, 6, tcpSegment(
                            dstPort, srcPort, conn.serverSeq, conn.clientSeq, 0x14, ByteArray(0), dstIp, srcIp)))
                    } finally {
                        if (conn.open) {
                            svc.writeTun(buildPacket(dstIp, srcIp, 6, tcpSegment(
                                dstPort, srcPort, conn.serverSeq, conn.clientSeq, 0x11, ByteArray(0), dstIp, srcIp)))
                        }
                        conn.open = false
                        try { conn.channel?.close() } catch (e: Exception) { }
                        map.remove(key)
                    }
                }
                return
            }
            val conn = map[key] ?: return
            if (payload.isNotEmpty()) {
                synchronized(conn) {
                    var data = payload; var dataSeq = seq
                    if (dataSeq < conn.clientSeq) { // retransmit: trim overlap
                        val overlap = (conn.clientSeq - dataSeq).toInt()
                        if (overlap < data.size) { data = data.copyOfRange(overlap, data.size); dataSeq = conn.clientSeq }
                        else data = ByteArray(0)
                    }
                    if (data.isNotEmpty()) {
                        if (dataSeq == conn.clientSeq) {
                            svc.pace(uid, data.size, kbps, download = false)
                            try { conn.channel?.write(ByteBuffer.wrap(data)) } catch (e: Exception) { }
                            conn.clientSeq += data.size
                            while (true) { // flush buffered out-of-order segments
                                val nxt = conn.pending.remove(conn.clientSeq) ?: break
                                svc.pace(uid, nxt.size, kbps, download = false)
                                try { conn.channel?.write(ByteBuffer.wrap(nxt)) } catch (e: Exception) { }
                                conn.clientSeq += nxt.size
                            }
                        } else if (conn.pending.size < 64 &&
                            conn.pending.values.sumOf { it.size } < 262_144)
                            conn.pending[dataSeq] = data
                    }
                }
                svc.writeTun(buildPacket(dstIp, srcIp, 6, tcpSegment(
                    dstPort, srcPort, conn.serverSeq, conn.clientSeq, 0x10, ByteArray(0), dstIp, srcIp)))
            }
            if (fin) {
                conn.clientSeq += 1
                svc.writeTun(buildPacket(dstIp, srcIp, 6, tcpSegment(
                    dstPort, srcPort, conn.serverSeq, conn.clientSeq, 0x10, ByteArray(0), dstIp, srcIp)))
                conn.open = false
                try { conn.channel?.close() } catch (e: Exception) { }
                map.remove(key)
            }
        }
    }
}

// ---------- packet helpers ----------
fun addr(b: ByteArray): java.net.InetAddress = java.net.InetAddress.getByAddress(b)
fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
fun u32(b: ByteArray, o: Int): Long =
    ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
    ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)

fun checksum(data: ByteArray, off: Int, len: Int, pseudo: ByteArray? = null): Int {
    var sum = 0L
    fun add(bytes: ByteArray, o: Int, l: Int) {
        var i = o
        while (i + 1 < o + l) { sum += u16(bytes, i).toLong(); i += 2 }
        if (i < o + l) sum += (bytes[i].toInt() and 0xFF) shl 8
    }
    if (pseudo != null) add(pseudo, 0, pseudo.size)
    add(data, off, len)
    while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
    return (sum.inv() and 0xFFFF).toInt()
}

fun flowKey(src: ByteArray, srcPort: Int, dst: ByteArray, dstPort: Int): String =
    src.joinToString(".") { (it.toInt() and 0xFF).toString() } + ":$srcPort>" +
    dst.joinToString(".") { (it.toInt() and 0xFF).toString() } + ":$dstPort"

fun pseudo(src: ByteArray, dst: ByteArray, proto: Int, len: Int): ByteArray {
    if (src.size == 16) { // IPv6 pseudo-header
        val p = ByteArray(40)
        src.copyInto(p, 0); dst.copyInto(p, 16)
        p[34] = (len shr 8).toByte(); p[35] = len.toByte()
        p[39] = proto.toByte()
        return p
    }
    val p = ByteArray(12)
    src.copyInto(p, 0); dst.copyInto(p, 4)
    p[9] = proto.toByte(); p[10] = (len shr 8).toByte(); p[11] = len.toByte()
    return p
}

fun buildPacket(src: ByteArray, dst: ByteArray, proto: Int, segment: ByteArray): ByteArray {
    if (src.size == 16) { // IPv6
        val pkt = ByteArray(40 + segment.size)
        pkt[0] = 0x60
        pkt[4] = (segment.size shr 8).toByte(); pkt[5] = segment.size.toByte()
        pkt[6] = proto.toByte(); pkt[7] = 64
        src.copyInto(pkt, 8); dst.copyInto(pkt, 24)
        segment.copyInto(pkt, 40)
        return pkt
    }
    val pkt = ByteArray(20 + segment.size)
    pkt[0] = 0x45
    val total = pkt.size
    pkt[2] = (total shr 8).toByte(); pkt[3] = total.toByte()
    pkt[6] = 0x40 // DF
    pkt[8] = 64
    pkt[9] = proto.toByte()
    src.copyInto(pkt, 12); dst.copyInto(pkt, 16)
    val cs = checksum(pkt, 0, 20)
    pkt[10] = (cs shr 8).toByte(); pkt[11] = cs.toByte()
    segment.copyInto(pkt, 20)
    return pkt
}

fun udpSegment(srcPort: Int, dstPort: Int, data: ByteArray, src: ByteArray, dst: ByteArray): ByteArray {
    val seg = ByteArray(8 + data.size)
    seg[0] = (srcPort shr 8).toByte(); seg[1] = srcPort.toByte()
    seg[2] = (dstPort shr 8).toByte(); seg[3] = dstPort.toByte()
    seg[4] = (seg.size shr 8).toByte(); seg[5] = seg.size.toByte()
    data.copyInto(seg, 8)
    var cs = checksum(seg, 0, seg.size, pseudo(src, dst, 17, seg.size))
    if (cs == 0) cs = 0xFFFF // UDP checksum 0 means "none" in IPv4, illegal in IPv6
    seg[6] = (cs shr 8).toByte(); seg[7] = cs.toByte()
    return seg
}

fun tcpSegment(srcPort: Int, dstPort: Int, seq: Long, ack: Long, flags: Int,
               data: ByteArray, src: ByteArray, dst: ByteArray): ByteArray {
    val seg = ByteArray(20 + data.size)
    seg[0] = (srcPort shr 8).toByte(); seg[1] = srcPort.toByte()
    seg[2] = (dstPort shr 8).toByte(); seg[3] = dstPort.toByte()
    for (i in 0..3) seg[4 + i] = (seq shr (24 - 8 * i)).toByte()
    for (i in 0..3) seg[8 + i] = (ack shr (24 - 8 * i)).toByte()
    seg[12] = (5 shl 4).toByte()
    seg[13] = flags.toByte()
    seg[14] = 0xFF.toByte(); seg[15] = 0xFF.toByte() // window
    data.copyInto(seg, 20)
    val cs = checksum(seg, 0, seg.size, pseudo(src, dst, 6, seg.size))
    seg[16] = (cs shr 8).toByte(); seg[17] = cs.toByte()
    return seg
}
