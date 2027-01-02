package com.zizo.netsaver

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Family sync payload: signed with HMAC-SHA256 keyed by the family code.
 *  Plain delimited format (no JSON) so it is unit-testable and small. */
object Family {
    const val PORT = 47821
    private val alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    fun newCode(rnd: java.util.Random = java.security.SecureRandom()): String {
        val raw = (1..12).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
        return raw.chunked(4).joinToString("-")
    }
    fun normalize(code: String) = code.uppercase().filter { it.isLetterOrDigit() }
    fun validCode(code: String) = normalize(code).length >= 12

    fun hmac(code: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(normalize(code).toByteArray(), "HmacSHA256"))
        return mac.doFinal(data.toByteArray()).joinToString("") { "%02x".format(it) }
    }
    private fun b64(s: String) = Crypto.b64(s.toByteArray(Charsets.UTF_8))
    private fun unb64(s: String) = try { String(Crypto.unb64(s), Charsets.UTF_8) } catch (e: Exception) { "" }

    data class Peer(val id: String, val name: String, val todayWifi: Long, val todayData: Long,
                    val weekTotal: Long, val controlled: Int, val blocked: Int,
                    val running: Boolean, val ts: Long, val top: String, val seenAt: Long = 0,
                    val versionCode: Int = 0, val versionName: String = "", val monthTotal: Long = -1,
                    val deviceDailyMb: Long = -1, val winStart: Int = -1, val winEnd: Int = -1,
                    val allowedHours: Int = -1, val netMinToday: Int = -1,
                    val deviceSpeedKbps: Int = -1, val topApps: String = "")

    fun encode(code: String, p: Peer): String {
        val body = listOf("NS5", p.id, b64(p.name), p.todayWifi, p.todayData, p.weekTotal,
            p.controlled, p.blocked, if (p.running) 1 else 0, p.ts, b64(p.top),
            p.versionCode, b64(p.versionName), p.monthTotal,
            p.deviceDailyMb, p.winStart, p.winEnd,
            p.allowedHours, p.netMinToday, p.deviceSpeedKbps, b64(p.topApps)).joinToString("|")
        return body + "." + hmac(code, body)
    }
    /** Remote command, signed like summaries. Receiver must opt in locally. */
    data class Command(val fromId: String, val targetId: String, val action: String,
                       val arg: String, val ts: Long)
    val commandActions = setOf("profile", "control_on", "control_off", "limit_mb", "time_window",
        "hours", "bonus_mb", "bonus_min", "device_speed", "activate", "deactivate")
    fun encodeCommand(code: String, cmd: Command): String {
        val body = listOf("NSC1", cmd.fromId, cmd.targetId, cmd.action, b64(cmd.arg), cmd.ts)
            .joinToString("|")
        return body + "." + hmac(code, body)
    }
    fun decodeCommand(code: String, msg: String): Command? {
        val dot = msg.lastIndexOf('.'); if (dot < 0) return null
        val body = msg.substring(0, dot); val sig = msg.substring(dot + 1)
        if (!java.security.MessageDigest.isEqual(sig.toByteArray(), hmac(code, body).toByteArray())) return null
        val f = body.split("|"); if (f.size != 6 || f[0] != "NSC1") return null
        if (f[3] !in commandActions) return null
        return try { Command(f[1], f[2], f[3], unb64(f[4]), f[5].toLong()) }
        catch (e: Exception) { null }
    }
    fun decode(code: String, msg: String): Peer? {
        val dot = msg.lastIndexOf('.'); if (dot < 0) return null
        val body = msg.substring(0, dot); val sig = msg.substring(dot + 1)
        if (!java.security.MessageDigest.isEqual(sig.toByteArray(), hmac(code, body).toByteArray())) return null
        val f = body.split("|")
        if (!((f.size == 11 && f[0] == "NS1") || (f.size == 13 && f[0] == "NS2") || (f.size == 14 && f[0] == "NS3") || (f.size == 17 && f[0] == "NS4") || (f.size == 21 && f[0] == "NS5"))) return null
        return try {
            Peer(f[1], unb64(f[2]), f[3].toLong(), f[4].toLong(), f[5].toLong(),
                f[6].toInt(), f[7].toInt(), f[8] == "1", f[9].toLong(), unb64(f[10]),
                0, if (f.size >= 13) f[11].toInt() else 0,
                if (f.size >= 13) unb64(f[12]) else "",
                if (f.size >= 14) f[13].toLong() else -1L,
                if (f.size >= 17) f[14].toLong() else -1L,
                if (f.size >= 17) f[15].toInt() else -1,
                if (f.size >= 17) f[16].toInt() else -1,
                if (f.size == 21) f[17].toInt() else -1,
                if (f.size == 21) f[18].toInt() else -1,
                if (f.size == 21) f[19].toInt() else -1,
                if (f.size == 21) unb64(f[20]) else "")
        } catch (e: Exception) { null }
    }
    /** Bytes for dashboard period 0=day 1=week 2=month; -1 = غير متاح (old version). */
    fun periodBytes(p: Peer, period: Int): Long = when (period) {
        0 -> p.todayWifi.coerceAtLeast(0) + p.todayData.coerceAtLeast(0)
        1 -> p.weekTotal.coerceAtLeast(0)
        else -> p.monthTotal
    }
    fun sharePct(bytes: Long, houseTotal: Long): Int =
        if (houseTotal <= 0 || bytes < 0) 0 else (bytes * 100 / houseTotal).toInt().coerceIn(0, 100)
    /** Owner +/- steps for a phone's daily net budget (MB). 0 = no limit. */
    fun stepLimitMb(current: Long, delta: Long): Long =
        (current.coerceAtLeast(0) + delta).coerceIn(0L, 100_000L)
    /** GB bar fraction: today's bytes vs daily limit MB; 0 when no limit. */
    fun gbBarFrac(todayBytes: Long, limitMb: Long): Float =
        if (limitMb <= 0 || todayBytes <= 0) 0f
        else (todayBytes.toDouble() / (limitMb * 1_000_000.0)).toFloat().coerceIn(0f, 1f)
    /** Allowed-hours window "start-end" (0-23, may wrap midnight); "-1--1" = off. */
    fun parseWindow(arg: String): Pair<Int, Int>? {
        if (arg == "off") return -1 to -1
        val p = arg.split("-"); if (p.size != 2) return null
        val s = p[0].toIntOrNull() ?: return null
        val e = p[1].toIntOrNull() ?: return null
        return if (s in 0..23 && e in 0..23 && s != e) s to e else null
    }
    fun inWindow(start: Int, end: Int, hour: Int): Boolean {
        if (start < 0 || end < 0) return true
        return if (start < end) hour in start until end else hour >= start || hour < end
    }
    /** Effective daily limit incl. today's quick bonus; 0 = no limit. */
    fun effectiveLimitMb(baseMb: Long, bonusMb: Long): Long =
        if (baseMb <= 0) 0 else (baseMb + bonusMb).coerceAtLeast(0)
    /** Effective allowed net minutes incl. today's bonus; 0 = unlimited. */
    fun effectiveMinutes(hours: Int, bonusMin: Int): Int =
        if (hours <= 0) 0 else (hours * 60 + bonusMin).coerceAtLeast(0)
    fun timeFrac(usedMin: Int, effMin: Int): Float =
        if (effMin <= 0 || usedMin <= 0) 0f else (usedMin.toFloat() / effMin).coerceIn(0f, 1f)
    /** "3 ساعة و24 دقيقة" / "45 دقيقة" / "5 ساعة" */
    fun fmtDuration(min: Int): String {
        if (min < 0) return "غير متاح"
        val h = min / 60; val m = min % 60
        return when { h == 0 -> "$m دقيقة"; m == 0 -> "$h ساعة"; else -> "$h ساعة و$m دقيقة" }
    }
    /** topApps wire format "label=bytes;label=bytes" -> pairs, junk dropped. */
    fun parseTopApps(s: String): List<Pair<String, Long>> = s.split(";")
        .mapNotNull { val p = it.split("="); if (p.size == 2)
            p[1].toLongOrNull()?.let { b -> p[0] to b } else null }
    /** Owner activation (v24): only activated device ids enter control.
     *  Any count is allowed — one, two, three or more. */
    fun canControl(activated: Set<String>, deviceId: String) = deviceId in activated
    fun setActivated(activated: Set<String>, deviceId: String, on: Boolean): Set<String> =
        if (on) activated + deviceId else activated - deviceId
    fun pendingPeers(peers: List<Peer>, activated: Set<String>) =
        peers.filter { it.id !in activated }
    /** Daily-usage bar for the persistent notification: percent of limit,
     *  -1 when no limit is set (bar hidden, number still shown). */
    fun usageBarPct(todayBytes: Long, limitMb: Long): Int =
        if (limitMb <= 0) -1 else (todayBytes * 100 / (limitMb * 1_000_000L)).toInt().coerceIn(0, 100)
    /** Separate family app (com.zizo.netsaver.family) vs owner app. */
    fun isFamilyPackage(pkg: String) = pkg.endsWith(".family")
    /** LAN update offers only between the same app kind: the owner APK
     *  must never be offered to a family phone or vice versa. Family
     *  builds carry a "family-" versionName prefix on the wire. */
    fun sameAppKind(mineFamily: Boolean, peerVersionName: String) =
        mineFamily == peerVersionName.startsWith("family-")
    /** Minutes left today; -1 = unlimited. */
    fun remainingMinutes(hours: Int, bonusMin: Int, usedMin: Int): Int {
        val eff = effectiveMinutes(hours, bonusMin)
        return if (eff <= 0) -1 else (eff - usedMin.coerceAtLeast(0)).coerceAtLeast(0)
    }
    /** v25: a summary is trusted only while fresh; replays of captured
     *  LAN packets must not revive ghosts or poison update offers. */
    fun freshSummary(ts: Long, now: Long) = ts in (now - 10 * 60_000)..(now + 2 * 60_000)
    /** v25: update offers are capped so one forged huge versionCode
     *  cannot freeze legitimate updates forever. */
    fun saneUpdateCode(code: Int, current: Int) = code in (current + 1)..(current + 1000)

    /** LAN update token: only family phones can fetch the APK. */
    fun updateToken(code: String) = hmac(code, "net-saver-update").take(16)
}
