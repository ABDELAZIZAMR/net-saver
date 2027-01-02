package com.zizo.netsaver

import android.content.Context
import java.security.MessageDigest
import org.json.JSONObject

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("saver", Context.MODE_PRIVATE)
    // A corrupted or hand-edited value must never crash the app with a
    // ClassCastException: typed reads fall back to the default instead.
    private fun sStr(c: Context, k: String, d: String?) =
        try { sp(c).getString(k, d) } catch (e: Exception) { d }
    private fun sLong(c: Context, k: String, d: Long) =
        try { sp(c).getLong(k, d) } catch (e: Exception) { d }
    private fun sInt(c: Context, k: String, d: Int) =
        try { sp(c).getInt(k, d) } catch (e: Exception) { d }
    private fun sBool(c: Context, k: String, d: Boolean) =
        try { sp(c).getBoolean(k, d) } catch (e: Exception) { d }
    private fun sSet(c: Context, k: String): Set<String> =
        try { sp(c).getStringSet(k, emptySet()) ?: emptySet() } catch (e: Exception) { emptySet() }
    private val lock = Any()
    fun blocked(c: Context): MutableSet<String> =
        HashSet(sSet(c, "blocked"))
    fun setBlocked(c: Context, pkg: String, on: Boolean) = synchronized(lock) {
        val s = blocked(c); if (on) s.add(pkg) else s.remove(pkg)
        sp(c).edit().putStringSet("blocked", s).apply()
    }
    fun dailyLimitMb(c: Context, pkg: String): Long = sLong(c, "limit_$pkg", 0L).coerceIn(0L, 1_000_000L)
    fun setDailyLimitMb(c: Context, pkg: String, mb: Long) =
        sp(c).edit().putLong("limit_$pkg", mb).apply()
    fun speedKbps(c: Context, pkg: String): Int = sInt(c, "speed_$pkg", 0).coerceIn(0, 1_000_000)
    fun setSpeedKbps(c: Context, pkg: String, kbps: Int) =
        sp(c).edit().putInt("speed_$pkg", kbps).apply()
    fun hasPin(c: Context) = sStr(c, "pin_hash", null) != null
    fun setPin(c: Context, pin: String?) {
        if (pin.isNullOrEmpty()) sp(c).edit().remove("pin_hash").apply()
        else sp(c).edit().putString("pin_hash", hashPin(pin)).apply()
    }
    fun checkPin(c: Context, pin: String) = sStr(c, "pin_hash", null) == hashPin(pin)
    fun hashPin(pin: String): String =
        MessageDigest.getInstance("SHA-256").digest(("netsaver:" + pin).toByteArray())
            .joinToString("") { "%02x".format(it) }
    fun schedule(c: Context, pkg: String): IntArray =
        intArrayOf(sInt(c, "sched_s_$pkg", -1), sInt(c, "sched_e_$pkg", -1))
    fun setSchedule(c: Context, pkg: String, start: Int, end: Int) =
        sp(c).edit().putInt("sched_s_$pkg", start).putInt("sched_e_$pkg", end).apply()
    fun inSchedule(start: Int, end: Int, hour: Int): Boolean {
        if (start !in 0..23 || end !in 0..23 || hour !in 0..23 || start == end) return false
        return if (start < end) hour in start until end else hour >= start || hour < end
    }
    fun autoSaver(c: Context) = sBool(c, "auto_saver", false)
    fun setAutoSaver(c: Context, on: Boolean) = sp(c).edit().putBoolean("auto_saver", on).apply()
    fun autoThresholdMb(c: Context) = sLong(c, "auto_threshold_mb", 1000L)
    fun setAutoThresholdMb(c: Context, mb: Long) = sp(c).edit().putLong("auto_threshold_mb", mb).apply()
    fun exportJson(c: Context): String {
        val o = JSONObject()
        for ((k, v) in sp(c).all) if (k !in setOf("pin_hash","family_code","family_peers","device_id","cloud_url","family_activated","family_owner","family_self_activated","family_activation_v24","last_control_error","last_control_attempt","last_control_ok","notif_center_v1")) o.put(k, if (v is Set<*>) org.json.JSONArray(v) else v)
        return o.toString()
    }
    /** Restore settings from a backup. Only known keys with the right type
     *  and sane ranges are accepted; anything else is ignored so a bad
     *  clipboard can never poison preferences and crash later reads. */
    fun importJson(c: Context, text: String): Boolean = try {
        val o = JSONObject(text); val e = sp(c).edit()
        val boolKeys = setOf("auto_saver", "family_enabled", "smart_alerts",
            "remote_control", "cloud_enabled", "control_wanted")
        val longKeys = mapOf("auto_threshold_mb" to 1_000_000L, "quota_gb" to 100_000L,
            "device_daily_mb" to 1_000_000L, "device_monthly_gb" to 100_000L,
            "last_smart_alert_day" to Long.MAX_VALUE, "last_command_ts" to Long.MAX_VALUE,
            "last_update_check" to Long.MAX_VALUE)
        val strKeys = setOf("device_name", "profile", "update_url", "update_offer",
            "last_quota_alert")
        var accepted = 0
        for (k in o.keys()) {
            val v = o.get(k)
            when {
                k == "blocked" && v is org.json.JSONArray -> {
                    e.putStringSet(k, (0 until v.length()).mapNotNull {
                        v.optString(it).takeIf { p -> p.isNotEmpty() && p.length < 200 }
                    }.toSet()); accepted++ }
                k in boolKeys && v is Boolean -> { e.putBoolean(k, v); accepted++ }
                k in longKeys && v is Number -> {
                    e.putLong(k, v.toLong().coerceIn(0L, longKeys.getValue(k))); accepted++ }
                k in strKeys && v is String && v.length < 2000 -> { e.putString(k, v); accepted++ }
                k.startsWith("limit_") && v is Number ->
                    { e.putLong(k, v.toLong().coerceIn(0L, 1_000_000L)); accepted++ }
                k.startsWith("speed_") && v is Number ->
                    { e.putInt(k, v.toInt().coerceIn(0, 1_000_000)); accepted++ }
                (k.startsWith("sched_s_") || k.startsWith("sched_e_")) && v is Number ->
                    { e.putInt(k, v.toInt().coerceIn(-1, 23)); accepted++ }
                // pin_hash, family_code, family_peers, device_id, cloud_url
                // and every unknown key are deliberately never imported.
            }
        }
        if (accepted == 0) false else { e.apply(); true }
    } catch (ex: Exception) { false }
    // ---- family sync ----
    fun familyCode(c: Context) = sStr(c, "family_code", "") ?: ""
    fun setFamilyCode(c: Context, code: String) = sp(c).edit().putString("family_code", code).apply()
    fun familyEnabled(c: Context) = sBool(c, "family_enabled", false)
    fun setFamilyEnabled(c: Context, on: Boolean) = sp(c).edit().putBoolean("family_enabled", on).apply()
    fun deviceName(c: Context) = sStr(c, "device_name", null)
        ?: (android.os.Build.MODEL ?: "تليفون")
    fun setDeviceName(c: Context, n: String) = sp(c).edit().putString("device_name", n).apply()
    fun deviceId(c: Context): String {
        var id = sStr(c, "device_id", null)
        if (id == null) { id = java.util.UUID.randomUUID().toString().take(12)
            sp(c).edit().putString("device_id", id).apply() }
        return id
    }
    fun savePeer(c: Context, peer: Family.Peer) {
        val lines = sSet(c, "family_peers")
            .filter { !it.startsWith(peer.id + "|") }.toMutableSet()
        lines.add(listOf(peer.id, peer.name.replace("|", " "), peer.todayWifi, peer.todayData,
            peer.weekTotal, peer.controlled, peer.blocked, if (peer.running) 1 else 0,
            peer.seenAt, peer.top.replace("|", " "), peer.monthTotal,
            peer.deviceDailyMb, peer.winStart, peer.winEnd,
            peer.allowedHours, peer.netMinToday, peer.deviceSpeedKbps,
            peer.topApps.replace("|", " "), peer.ts).joinToString("|"))
        sp(c).edit().putStringSet("family_peers", lines.take(32).toSet()).apply()
    }
    fun peers(c: Context): List<Family.Peer> =
        sSet(c, "family_peers").mapNotNull { line ->
            val f = line.split("|"); if (f.size !in 10..19) null else try {
                Family.Peer(f[0], f[1], f[2].toLong(), f[3].toLong(), f[4].toLong(),
                    f[5].toInt(), f[6].toInt(), f[7] == "1", if (f.size >= 19) f[18].toLong() else 0L, f[9], f[8].toLong(),
                    monthTotal = if (f.size >= 11) f[10].toLong() else -1L,
                    deviceDailyMb = if (f.size >= 12) f[11].toLong() else -1L,
                    winStart = if (f.size >= 13) f[12].toInt() else -1,
                    winEnd = if (f.size >= 14) f[13].toInt() else -1,
                    allowedHours = if (f.size >= 15) f[14].toInt() else -1,
                    netMinToday = if (f.size >= 16) f[15].toInt() else -1,
                    deviceSpeedKbps = if (f.size >= 17) f[16].toInt() else -1,
                    topApps = if (f.size >= 18) f[17] else "")
            } catch (e: Exception) { null }
        }.sortedByDescending { it.seenAt }
    // ---- family activation (v24): owner activates any number of devices ----
    fun familyOwner(c: Context) = sBool(c, "family_owner", false)
    fun setFamilyOwner(c: Context, on: Boolean) = sp(c).edit().putBoolean("family_owner", on).apply()
    fun activatedIds(c: Context): Set<String> = sSet(c, "family_activated")
    fun setActivatedId(c: Context, id: String, on: Boolean) =
        sp(c).edit().putStringSet("family_activated",
            Family.setActivated(activatedIds(c), id, on)).apply()
    fun selfActivated(c: Context) = sBool(c, "family_self_activated", false)
    fun setSelfActivated(c: Context, on: Boolean) =
        sp(c).edit().putBoolean("family_self_activated", on).apply()
    /** One-time v24 migration: phones already in a family keep working —
     *  existing peers start activated and this phone starts activated;
     *  only devices joining after v24 wait for the owner's activation. */
    fun migrateFamilyActivation(c: Context) {
        if (sBool(c, "family_activation_v24", false)) return
        val e = sp(c).edit().putBoolean("family_activation_v24", true)
        if (familyCode(c).isNotEmpty()) {
            e.putBoolean("family_self_activated", true)
            e.putStringSet("family_activated", peers(c).map { it.id }.toSet())
        }
        e.apply()
    }
    fun clearPeers(c: Context) = sp(c).edit().remove("family_peers").apply()
    /** v25: pinned owner device id (first activate wins, TOFU). */
    fun pinnedOwnerId(c: Context) = sStr(c, "family_owner_id", "") ?: ""
    fun setPinnedOwnerId(c: Context, id: String) =
        sp(c).edit().putString("family_owner_id", id).apply()
    /** v25: leaving/joining must not carry activation or ownership over. */
    fun clearFamilyState(c: Context) = sp(c).edit()
        .remove("family_peers").remove("family_activated")
        .remove("family_owner").remove("family_self_activated")
        .remove("family_owner_id").remove("last_command_ts")
        .remove("update_offer").apply()
    /** Hidden/simplified family mode for parents' phones (v15): no dashboard
     *  shown; leaving it requires the PIN. */
    fun familyHidden(c: Context) = sBool(c, "family_hidden", false)
    fun setFamilyHidden(c: Context, on: Boolean) = sp(c).edit().putBoolean("family_hidden", on).apply()
    // ---- smart v7 ----
    fun profile(c: Context) = sStr(c, "profile", "home") ?: "home"
    fun setProfile(c: Context, id: String) = sp(c).edit().putString("profile", id).apply()
    fun quotaGb(c: Context) = sLong(c, "quota_gb", 0L)
    fun setQuotaGb(c: Context, gb: Long) = sp(c).edit().putLong("quota_gb", gb).apply()
    fun smartAlerts(c: Context) = sBool(c, "smart_alerts", true)
    fun setSmartAlerts(c: Context, on: Boolean) = sp(c).edit().putBoolean("smart_alerts", on).apply()
    fun remoteControl(c: Context) = sBool(c, "remote_control", false)
    fun setRemoteControl(c: Context, on: Boolean) = sp(c).edit().putBoolean("remote_control", on).apply()
    fun lastSmartAlertDay(c: Context) = sLong(c, "last_smart_alert_day", 0L)
    fun setLastSmartAlertDay(c: Context, day: Long) =
        sp(c).edit().putLong("last_smart_alert_day", day).apply()
    fun lastCommandTs(c: Context) = sLong(c, "last_command_ts", 0L)
    fun setLastCommandTs(c: Context, ts: Long) = sp(c).edit().putLong("last_command_ts", ts).commit()
    // ---- self-update v8 ----
    fun updateUrl(c: Context) = sStr(c, "update_url", "") ?: ""
    fun setUpdateUrl(c: Context, u: String) = sp(c).edit().putString("update_url", u.trim()).apply()
    fun lastUpdateCheck(c: Context) = sLong(c, "last_update_check", 0L)
    fun setLastUpdateCheck(c: Context, ts: Long) = sp(c).edit().putLong("last_update_check", ts).apply()
    /** Newest update seen (remote manifest or family phone): code|name|url|sha|from */
    fun saveUpdateOffer(c: Context, code: Int, name: String, url: String, sha: String, from: String) {
        if (code <= (updateOffer(c).firstOrNull()?.toIntOrNull() ?: 0)) return
        sp(c).edit().putString("update_offer",
            listOf(code, name.replace("|"," "), url, sha, from.replace("|"," ")).joinToString("|")).apply()
    }
    fun updateOffer(c: Context): List<String> =
        (sStr(c, "update_offer", "") ?: "").split("|").let {
            if (it.size == 5) it else listOf("0","","","","") }
    fun clearUpdateOffer(c: Context) = sp(c).edit().remove("update_offer").apply()
    // ---- cloud sync v9 (optional, encrypted) ----
    fun cloudEnabled(c: Context) = sBool(c, "cloud_enabled", false)
    fun setCloudEnabled(c: Context, on: Boolean) = sp(c).edit().putBoolean("cloud_enabled", on).apply()
    fun cloudUrl(c: Context) = sStr(c, "cloud_url", "") ?: ""
    fun setCloudUrl(c: Context, u: String) = sp(c).edit().putString("cloud_url", u.trim().trimEnd('/')).apply()
    // Per-phone budget defaults for a 200GB bundle shared by 3 phones/30 days:
    // ~66GB/month and ~2.2GB/day per phone.
    fun allowedStart(c: Context) = sInt(c, "allowed_start", -1).coerceIn(-1, 23)
    fun allowedEnd(c: Context) = sInt(c, "allowed_end", -1).coerceIn(-1, 23)
    fun setAllowedWindow(c: Context, start: Int, end: Int) =
        sp(c).edit().putInt("allowed_start", start).putInt("allowed_end", end).apply()
    fun deviceDailyMb(c: Context) = sLong(c, "device_daily_mb", 0L)
    fun setDeviceDailyMb(c: Context, mb: Long) = sp(c).edit().putLong("device_daily_mb", mb).apply()
    // ---- device sheet v23: hours budget, today-only bonuses, net time ----
    fun allowedHours(c: Context) = sInt(c, "allowed_hours", 0).coerceIn(0, 24)
    fun setAllowedHours(c: Context, h: Int) =
        sp(c).edit().putInt("allowed_hours", h.coerceIn(0, 24)).apply()
    private fun dayKey() = UsageRepo.startOfDay()
    fun bonusMbToday(c: Context) =
        if (sLong(c, "bonus_mb_day", 0L) == dayKey()) sLong(c, "bonus_mb", 0L) else 0L
    fun addBonusMbToday(c: Context, delta: Long) = sp(c).edit()
        .putLong("bonus_mb_day", dayKey())
        .putLong("bonus_mb", bonusMbToday(c) + delta).apply()
    fun bonusMinToday(c: Context) =
        if (sLong(c, "bonus_min_day", 0L) == dayKey()) sInt(c, "bonus_min", 0) else 0
    fun addBonusMinToday(c: Context, delta: Int) = sp(c).edit()
        .putLong("bonus_min_day", dayKey())
        .putInt("bonus_min", bonusMinToday(c) + delta).apply()
    /** Real net-active seconds today, counted by the VPN service. */
    fun netSecToday(c: Context) =
        if (sLong(c, "net_sec_day", 0L) == dayKey()) sLong(c, "net_sec", 0L) else 0L
    fun addNetSecToday(c: Context, sec: Long) = sp(c).edit()
        .putLong("net_sec_day", dayKey())
        .putLong("net_sec", netSecToday(c) + sec).apply()
    fun deviceSpeedKbps(c: Context) = sInt(c, "device_speed_kbps", 0).coerceIn(0, 1_000_000)
    fun setDeviceSpeedKbps(c: Context, k: Int) =
        sp(c).edit().putInt("device_speed_kbps", k.coerceIn(0, 1_000_000)).apply()
    fun deviceMonthlyGb(c: Context) = sLong(c, "device_monthly_gb", 0L)
    fun setDeviceMonthlyGb(c: Context, gb: Long) = sp(c).edit().putLong("device_monthly_gb", gb).apply()
    fun lastQuotaAlert(c: Context) = sStr(c, "last_quota_alert", "") ?: ""
    fun setLastQuotaAlert(c: Context, v: String) = sp(c).edit().putString("last_quota_alert", v).apply()
    fun controlWanted(c: Context) = sBool(c, "control_wanted", false)
    fun setControlWanted(c: Context, on: Boolean) = sp(c).edit().putBoolean("control_wanted", on).apply()
    // ---- control start diagnosis v13 (device-local, never exported) ----
    /** "code|detail" of the last failed start; empty after a good start. */
    fun lastControlError(c: Context) = sStr(c, "last_control_error", "") ?: ""
    fun setLastControlError(c: Context, code: String, detail: String) =
        sp(c).edit().putString("last_control_error",
            code + "|" + detail.replace("|", " ").take(200)).apply()
    fun clearLastControlError(c: Context) =
        sp(c).edit().remove("last_control_error").apply()
    fun lastControlAttempt(c: Context) = sLong(c, "last_control_attempt", 0L)
    fun setLastControlAttempt(c: Context, ts: Long) =
        sp(c).edit().putLong("last_control_attempt", ts).apply()
    fun lastControlOk(c: Context) = sLong(c, "last_control_ok", 0L)
    fun setLastControlOk(c: Context, ts: Long) =
        sp(c).edit().putLong("last_control_ok", ts).apply()
    fun isFamilyApp(c: Context) = Family.isFamilyPackage(c.packageName)
    // PIN (optional): stored only as salted SHA-256 hash
    fun controlled(c: Context): Set<String> {
        val out = HashSet(blocked(c))
        // Family app: owner limits/time/speed are device-wide, so every
        // user app on the phone is controlled by default (fresh family
        // phones have no hand-picked apps). System apps stay out.
        if (isFamilyApp(c)) try {
            val pm = c.packageManager
            for (ai in pm.getInstalledApplications(0)) {
                val isSystem = (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                if (!isSystem && ai.packageName != c.packageName) out.add(ai.packageName)
            }
        } catch (e: Exception) { }
        for ((k, v) in sp(c).all) {
            // Number, not Long/Int: a value restored from an older backup
            // must still count as controlled instead of silently vanishing.
            if (k.startsWith("limit_") && ((v as? Number)?.toLong() ?: 0L) > 0) out.add(k.removePrefix("limit_"))
            if (k.startsWith("speed_") && ((v as? Number)?.toInt() ?: 0) > 0) out.add(k.removePrefix("speed_"))
            if (k.startsWith("sched_s_") && ((v as? Number)?.toInt() ?: -1) >= 0) out.add(k.removePrefix("sched_s_"))
        }
        return out
    }
}
