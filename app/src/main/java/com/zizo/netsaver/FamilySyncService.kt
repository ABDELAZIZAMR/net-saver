package com.zizo.netsaver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread

/** Local family sync: signed UDP broadcast on the home Wi-Fi only.
 *  No server, no cloud: phones with the same family code see each other. */
class FamilySyncService : Service() {
    companion object {
        const val ACTION_START = "family_start"
        const val ACTION_STOP = "family_stop"
        @Volatile var running = false
    }
    @Volatile private var alive = false
    @Volatile private var generation = 0
    private val lifecycleLock = Any()
    private var socket: DatagramSocket? = null
    private var serverSocket: java.net.ServerSocket? = null

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopAll(); stopSelf() } else startSync()
        return START_STICKY
    }
    override fun onDestroy() { stopAll(); super.onDestroy() }

    private fun startSync(): Unit = synchronized(lifecycleLock) {
        if (alive) return
        // Foreground first (startForegroundService contract) with the
        // explicit specialUse type Android 14+ requires; a failure must
        // not leave running=true stuck on a dead service.
        try {
            val nm = getSystemService(NotificationManager::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("family", "مزامنة العائلة", NotificationManager.IMPORTANCE_LOW))
            val notif = (if (android.os.Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "family") else @Suppress("DEPRECATION") Notification.Builder(this))
                .setContentTitle("مزامنة العائلة شغالة")
                .setContentText(if (Prefs.cloudEnabled(this))
                    "مزامنة العائلة شغالة: واي فاي البيت + سحابة مشفرة بره البيت"
                    else "بيشارك ملخص الاستهلاك مع تليفونات البيت على نفس الواي فاي بس")
                .setSmallIcon(android.R.drawable.ic_dialog_info).build()
            val type = ControlDiag.fgsType(android.os.Build.VERSION.SDK_INT)
            if (type != 0) startForeground(2, notif, type) else startForeground(2, notif)
        } catch (e: Exception) {
            alive = false; running = false; stopSelf(); return
        }
        val code = Prefs.familyCode(this)
        if (code.isEmpty() || (!Prefs.familyEnabled(this) && !Prefs.cloudEnabled(this))) {
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (e: Exception) { }
            stopSelf(); return }
        alive = true; running = true
        val gen = ++generation
        if (Prefs.familyEnabled(this)) {
            thread(name = "family-rx") { receiveLoop(code, gen) }
            thread(name = "family-tx") { sendLoop(code, gen) }
            thread(name = "family-apk") { serveApkLoop(code, gen) }
        }
        if (Prefs.cloudEnabled(this)) thread(name = "family-cloud") { cloudLoop(code, gen) }
    }
    private fun stopAll(): Unit = synchronized(lifecycleLock) {
        alive = false; running = false; generation++
        try { socket?.close() } catch (e: Exception) { }
        socket = null
        // Closing the APK server socket is what actually frees the port
        // and unblocks accept(); without it a restart could not rebind.
        try { serverSocket?.close() } catch (e: Exception) { }
        serverSocket = null
    }
    /** Remote control: only if this phone opted in, command is fresh,
     *  signed with the family code, targeted here, and not replayed. */
    private fun applyCommand(cmd: Family.Command) {
        if (cmd.targetId != Prefs.deviceId(this) || cmd.fromId == Prefs.deviceId(this)) return
        val now = System.currentTimeMillis()
        if (cmd.ts < now - 30 * 60_000 || cmd.ts > now + 60_000) return
        if (cmd.ts <= Prefs.lastCommandTs(this)) return
        // v25: validate authorization/arguments BEFORE consuming ts, so a
        // forged invalid command cannot block the owner's real commands.
        val pinned = Prefs.pinnedOwnerId(this)
        if (pinned.isNotEmpty() && cmd.fromId != pinned) return
        if (cmd.action != "activate" && cmd.action != "deactivate" &&
            (!Prefs.remoteControl(this) || !Prefs.selfActivated(this))) return
        val argOk = when (cmd.action) {
            "profile" -> Smart.profile(cmd.arg).id == cmd.arg
            "limit_mb", "bonus_mb" -> cmd.arg.toLongOrNull()?.let { it in -100_000..100_000L } == true
            "time_window" -> Family.parseWindow(cmd.arg) != null
            "hours" -> cmd.arg.toIntOrNull()?.let { it in 0..24 } == true
            "bonus_min" -> cmd.arg.toIntOrNull()?.let { it in -1440..1440 } == true
            "device_speed" -> cmd.arg.toIntOrNull()?.let { it in 0..1_000_000 } == true
            else -> true
        }
        if (!argOk) return
        Prefs.setLastCommandTs(this, cmd.ts)
        // Owner activation (v24) works even before remote-control opt-in;
        // every other command needs opt-in AND owner activation.
        if (cmd.action == "activate" || cmd.action == "deactivate") {
            val on = cmd.action == "activate"
            if (Prefs.pinnedOwnerId(this).isEmpty())
                Prefs.setPinnedOwnerId(this, cmd.fromId)
            Prefs.setSelfActivated(this, on)
            notifyRemote(if (on) "صاحب العائلة فعّل التليفون ده في شبكتي ✅"
                else "صاحب العائلة ألغى تفعيل التليفون ده، فالتحكم عن بعد وقف")
            return
        }
        if (!Prefs.remoteControl(this) || !Prefs.selfActivated(this)) return
        when (cmd.action) {
            "profile" -> {
                val p = Smart.profile(cmd.arg)
                if (p.id == cmd.arg) {
                    Prefs.setProfile(this, p.id)
                    notifyRemote("اتطبق بروفايل ${p.name} من لوحة العائلة")
                    WidgetProvider.updateAll(this)
                }
            }
            "control_off" -> {
                Prefs.setControlWanted(this, false)
                try { startService(Intent(this, SaverVpnService::class.java)
                    .setAction(SaverVpnService.ACTION_STOP)) } catch (e: Exception) { }
                notifyRemote("التحكم اتقفل من لوحة العائلة")
            }
            "limit_mb" -> {
                val mb = cmd.arg.toLongOrNull()
                if (mb != null && mb in 0..100_000L) {
                    Prefs.setDeviceDailyMb(this, mb)
                    notifyRemote(if (mb == 0L) "حد النت اليومي للتليفون ده اتشال من لوحة العائلة"
                        else "حد النت اليومي للتليفون ده بقى $mb MB من لوحة العائلة")
                }
            }
            "time_window" -> {
                val w = Family.parseWindow(cmd.arg)
                if (w != null) {
                    Prefs.setAllowedWindow(this, w.first, w.second)
                    notifyRemote(if (w.first < 0) "حد وقت النت اتشال من لوحة العائلة"
                        else "وقت النت المسموح بقى من ${w.first}:00 لـ${w.second}:00 من لوحة العائلة")
                }
            }
            "hours" -> {
                val h = cmd.arg.toIntOrNull()
                if (h != null && h in 0..24) {
                    Prefs.setAllowedHours(this, h)
                    notifyRemote(if (h == 0) "حد وقت النت اتشال من لوحة العائلة"
                        else "وقت النت المسموح بقى $h ساعة في اليوم من لوحة العائلة")
                }
            }
            "bonus_mb" -> {
                val mb = cmd.arg.toLongOrNull()
                if (mb != null && mb in -100_000..100_000L) {
                    Prefs.addBonusMbToday(this, mb)
                    notifyRemote("تعديل سريع لنهارده بس: ${if (mb >= 0) "+" else ""}$mb MB من لوحة العائلة")
                }
            }
            "bonus_min" -> {
                val m = cmd.arg.toIntOrNull()
                if (m != null && m in -1440..1440) {
                    Prefs.addBonusMinToday(this, m)
                    notifyRemote("تعديل سريع لنهارده بس: ${if (m >= 0) "+" else ""}$m دقيقة نت من لوحة العائلة")
                }
            }
            "device_speed" -> {
                val k = cmd.arg.toIntOrNull()
                if (k != null && k in 0..1_000_000) {
                    Prefs.setDeviceSpeedKbps(this, k)
                    notifyRemote(if (k == 0) "حد السرعة اتشال من لوحة العائلة"
                        else "حد السرعة بقى $k kbps من لوحة العائلة")
                }
            }
            "control_on" -> {
                if (android.net.VpnService.prepare(this) == null &&
                    Prefs.controlled(this).isNotEmpty()) {
                    Prefs.setControlWanted(this, true)
                    try { startServiceCompat(Intent(this, SaverVpnService::class.java)
                        .setAction(SaverVpnService.ACTION_START)) }
                    catch (e: Exception) {
                        notifyRemote("طلب تشغيل التحكم وصل، افتح التطبيق وشغّل التحكم مرة واحدة")
                        return
                    }
                    notifyRemote("التحكم اشتغل من لوحة العائلة")
                } else notifyRemote("طلب تشغيل التحكم وصل، افتح التطبيق ووافق على VPN مرة واحدة")
            }
        }
    }
    private fun notifyRemote(text: String) {
        NotifCenter.post(this, NotifCenter.CAT_FAMILY,
            "ترشيد النت — العائلة", text, notifId = 77)
    }
    private fun summary(): Family.Peer {
        fun total(wifi: Boolean, start: Long): Long =
            (UsageRepo.usage(this, wifi, start) ?: emptyList()).sumOf { it.bytes }
        val today = UsageRepo.startOfDay(); val week = UsageRepo.startOfWeek()
        val month = UsageRepo.startOfMonth()
        val todayApps = (UsageRepo.usage(this, true, today) ?: emptyList())
        val top = todayApps.firstOrNull()
        val topApps = todayApps.take(4).joinToString(";") {
            it.label.replace(";", " ").replace("=", " ") + "=" + it.bytes }
        return Family.Peer(Prefs.deviceId(this), Prefs.deviceName(this),
            total(true, today), total(false, today), total(true, week) + total(false, week),
            Prefs.controlled(this).size, Prefs.blocked(this).size,
            SaverVpnService.running, System.currentTimeMillis(),
            top?.let { "${it.label} ${UsageRepo.fmt(it.bytes)}" } ?: "غير متاح",
            0, Updater.currentVersion(this).first, Updater.currentVersion(this).second,
            total(true, month) + total(false, month),
            Family.effectiveLimitMb(Prefs.deviceDailyMb(this), Prefs.bonusMbToday(this)),
            Prefs.allowedStart(this), Prefs.allowedEnd(this),
            Prefs.allowedHours(this), (Prefs.netSecToday(this) / 60).toInt(),
            Prefs.deviceSpeedKbps(this), topApps)
    }
    private fun sendLoop(code: String, gen: Int) {
        while (alive && gen == generation) {
            watchdog()
            try {
                val msg = Family.encode(code, summary()).toByteArray()
                DatagramSocket().use { s ->
                    s.broadcast = true
                    s.send(DatagramPacket(msg, msg.size,
                        InetAddress.getByName("255.255.255.255"), Family.PORT))
                }
            } catch (e: Exception) { }
            try { Thread.sleep(20_000) } catch (e: InterruptedException) { }
        }
    }
    /** Forced sync watchdog: if control was left on but died (killed by
     *  the system / another VPN), restart it where Android allows, and
     *  alert when a family phone goes silent. Never resurrects a control
     *  the user deliberately stopped (controlWanted=false). */
    private fun watchdog() {
        try {
            if (Prefs.controlWanted(this) && !SaverVpnService.running &&
                Prefs.controlled(this).isNotEmpty() &&
                android.net.VpnService.prepare(this) == null)
                startServiceCompat(Intent(this, SaverVpnService::class.java)
                    .setAction(SaverVpnService.ACTION_START))
            val now = System.currentTimeMillis()
            for (p in Prefs.peers(this)) {
                val silentMin = (now - p.seenAt) / 60_000
                if (p.seenAt > 0 && silentMin in 10..11)
                    NotifCenter.post(this, NotifCenter.CAT_FAMILY,
                        "⚠️ ${p.name} مش بيبعت مزامنة",
                        "آخر ظهور من $silentMin دقيقة وآخر حالة: التحكم ${if (p.running) "كان شغال" else "كان واقف"}. ممكن يكون وقف المزامنة أو التطبيق اتقفل.",
                        urgent = true, notifId = ("peer-silent-" + p.id).hashCode())
            }
        } catch (e: Exception) { }
    }
    private fun receiveLoop(code: String, gen: Int) {
        try {
            // reuseAddress must be set before bind to take effect.
            val s = DatagramSocket(null).apply {
                reuseAddress = true; broadcast = true
                bind(java.net.InetSocketAddress(Family.PORT))
            }
            socket = s
            val buf = ByteArray(16384)
            while (alive && gen == generation) {
                val pkt = DatagramPacket(buf, buf.size)
                try { s.receive(pkt) } catch (e: Exception) { break }
                // One malformed packet must never kill the receive loop.
                try {
                    val msg = String(pkt.data, 0, pkt.length)
                    handlePayload(code, msg, pkt.address.hostAddress)
                } catch (e: Exception) { }
            }
        } catch (e: Exception) { }
    }

    /** One signed payload, from LAN broadcast or the encrypted cloud relay. */
    private fun handlePayload(code: String, msg: String, fromIp: String?) {
        val cmd = Family.decodeCommand(code, msg)
        if (cmd != null) { applyCommand(cmd); return }
        val peer = Family.decode(code, msg) ?: return
        if (peer.id == Prefs.deviceId(this)) return
        if (!Family.freshSummary(peer.ts, System.currentTimeMillis())) return
        val existing = Prefs.peers(this).firstOrNull { it.id == peer.id }
        if (existing != null && existing.ts > peer.ts) return
        val seen = if (fromIp == null && peer.ts > 0)
            minOf(peer.ts, System.currentTimeMillis()) else System.currentTimeMillis()
        val prev = Prefs.peers(this).firstOrNull { it.id == peer.id }
        Prefs.savePeer(this, peer.copy(seenAt = seen))
        // Forced-sync alert: control stopped on a family phone.
        if (prev != null && prev.running && !peer.running)
            NotifCenter.post(this, NotifCenter.CAT_FAMILY,
                "⚠️ التحكم وقف عند ${peer.name}",
                "آخر حالة وصلت: التحكم واقف. افتح لوحة العائلة وشغّله عن بعد أو كلّمه يفتح التطبيق.",
                urgent = true, notifId = ("peer-off-" + peer.id).hashCode())
        // Family update offer only makes sense on the LAN (APK served locally).
        if (fromIp != null) {
            val mine = Updater.currentVersion(this).first
            if (Family.saneUpdateCode(peer.versionCode, mine) &&
                Family.sameAppKind(Prefs.isFamilyApp(this), peer.versionName)) {
                val url = "http://$fromIp:${Updater.LAN_PORT}/" +
                    "${Family.updateToken(code)}/net-saver.apk"
                val before = Prefs.updateOffer(this).firstOrNull()?.toIntOrNull() ?: 0
                Prefs.saveUpdateOffer(this, peer.versionCode,
                    peer.versionName.ifEmpty { "v${peer.versionCode}" }, url, "",
                    "تليفون ${peer.name}")
                if (peer.versionCode > before)
                    Updater.notifyUpdate(this, peer.versionName, "تليفون ${peer.name} في البيت")
            }
        }
    }

    /** Cloud sync/control outside the home: encrypted summaries out,
     *  encrypted summaries + signed commands in, via the HTTPS relay. */
    private fun cloudLoop(code: String, gen: Int) {
        var sinceSec = System.currentTimeMillis() / 1000 - 1800
        var lastPublish = 0L
        while (alive && gen == generation) {
            try {
                val now = System.currentTimeMillis()
                if (now - lastPublish >= 60_000) {
                    if (Cloud.publish(Prefs.cloudUrl(this), code,
                            Family.encode(code, summary()))) lastPublish = now
                }
                val pollStart = now / 1000
                for (plain in Cloud.poll(Prefs.cloudUrl(this), code, sinceSec))
                    handlePayload(code, plain, null)
                sinceSec = pollStart - 5
            } catch (e: Exception) { }
            try { Thread.sleep(30_000) } catch (e: InterruptedException) { }
        }
    }

    /** Serves this phone's own installed APK to family phones (token path). */
    private fun serveApkLoop(code: String, gen: Int) {
        try {
            val server = java.net.ServerSocket().apply {
                reuseAddress = true
                bind(java.net.InetSocketAddress(Updater.LAN_PORT))
            }
            serverSocket = server
            while (alive && gen == generation) {
                val client = try { server.accept() } catch (e: Exception) { break }
                thread(name = "apk-serve") {
                    try {
                        client.soTimeout = 10000
                        val req = client.getInputStream().bufferedReader().readLine() ?: ""
                        val ok = req.contains("/" + Family.updateToken(code) + "/net-saver.apk")
                        val apk = java.io.File(applicationInfo.sourceDir)
                        val out = client.getOutputStream()
                        if (!ok || !apk.exists()) {
                            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
                        } else {
                            out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.android.package-archive\r\n" +
                                "Content-Length: ${apk.length()}\r\nConnection: close\r\n\r\n").toByteArray())
                            apk.inputStream().use { it.copyTo(out) }
                        }
                        out.flush()
                    } catch (e: Exception) { }
                    try { client.close() } catch (e: Exception) { }
                }
            }
            try { server.close() } catch (e: Exception) { }
        } catch (e: Exception) { }
    }
}
