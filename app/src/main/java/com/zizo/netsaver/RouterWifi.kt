package com.zizo.netsaver

import org.json.JSONObject

/**
 * Wi-Fi password + guest network control, discovery-first like blocking:
 * candidate DAL objects are READ from Zizo's own router, and a write is
 * built ONLY from fields the router actually returned (an SSID field, a
 * password-like string field, an enable-like boolean, Index identity).
 * No field name is invented. If the router returns no such entry, the
 * feature stays locked and says غير متاح with the reason. Success is
 * claimed only after a re-read shows the new state (or, when the router
 * masks the password on read-back, that limit is stated plainly).
 */
data class WifiNet(
    val oid: String,
    val ssid: String,
    val ssidField: String,
    val passwordField: String?,
    val enableField: String?,
    val enabled: Boolean?,
    val guest: Boolean,
    val identity: List<Pair<String, Any>>
)

object RouterWifiLogic {
    val CANDIDATE_OIDS = listOf(
        "wlan", "wlan_guest", "guest_wlan", "wlan_ssid", "wifi", "wlan_basic")

    private fun isSsidField(k: String) =
        k.equals("SSID", true) || k.endsWith("_SSID", true) ||
            k.equals("SsidName", true) || k.equals("NetworkName", true)
    private fun isPasswordField(k: String): Boolean {
        val l = k.lowercase()
        return ("pass" in l || "psk" in l || "preshared" in l || l.endsWith("key")) &&
            "keyindex" !in l && "key_index" !in l
    }
    private fun isEnableField(k: String): Boolean {
        val l = k.lowercase()
        return l == "enable" || l.endsWith("_enable") || l == "enabled" ||
            l == "active" || l.endsWith("_active")
    }

    /** Networks the router itself returned; empty = غير متاح on this firmware. */
    fun discover(objects: Map<String, JSONObject>): List<WifiNet> {
        val out = mutableListOf<WifiNet>()
        for ((oid, root) in objects) {
            for (entry in AutoDiscoveryLogic.entriesIn(root)) {
                val ssidField = entry.keys().asSequence()
                    .firstOrNull { isSsidField(it) && entry.opt(it) is String }
                    ?: continue
                val ssid = entry.optString(ssidField).trim()
                if (ssid.isEmpty()) continue
                val passField = entry.keys().asSequence()
                    .firstOrNull { isPasswordField(it) && entry.opt(it) is String }
                val enableField = entry.keys().asSequence()
                    .firstOrNull { isEnableField(it) && entry.opt(it) is Boolean }
                val identity = entry.keys().asSequence()
                    .filter { it.startsWith("Index", true) }
                    .map { it to entry.opt(it) }.toList()
                val guest = "guest" in oid.lowercase() ||
                    "guest" in ssid.lowercase() || "ضيف" in ssid ||
                    entry.keys().asSequence().any {
                        "guest" in it.lowercase() && entry.opt(it) == true
                    }
                val net = WifiNet(oid, ssid, ssidField, passField, enableField,
                    enableField?.let { entry.optBoolean(it) }, guest, identity)
                if (out.none { it.oid == oid && it.ssid == ssid }) out.add(net)
            }
        }
        return out.sortedWith(compareBy({ it.guest }, { it.ssid }))
    }

    /** Minimal PUT body: identity + only the changed returned fields. */
    fun changeBody(net: WifiNet, newPassword: String?, enabled: Boolean?): String? {
        if (newPassword != null && net.passwordField == null) return null
        if (enabled != null && net.enableField == null) return null
        if (newPassword == null && enabled == null) return null
        val body = JSONObject()
        for ((k, v) in net.identity) body.put(k, v)
        body.put(net.ssidField, net.ssid)
        if (newPassword != null) body.put(net.passwordField, newPassword)
        if (enabled != null) body.put(net.enableField, enabled)
        return body.toString()
    }

    sealed class Verify {
        object Confirmed : Verify()
        object MaskedPassword : Verify()
        data class Failed(val reasonAr: String) : Verify()
    }

    /** Re-read verification against the router's own returned state. */
    fun verify(after: List<WifiNet>, net: WifiNet,
               newPassword: String?, enabled: Boolean?,
               passwordReadBack: String?): Verify {
        val now = after.firstOrNull { it.oid == net.oid && it.ssid == net.ssid }
            ?: return Verify.Failed("الشبكة ${net.ssid} مش ظاهرة في إعادة القراءة")
        if (enabled != null && now.enabled != enabled)
            return Verify.Failed("حالة التشغيل في إعادة القراءة: ${now.enabled}، مش $enabled")
        if (newPassword != null) {
            val rb = passwordReadBack?.trim().orEmpty()
            if (rb == newPassword) return Verify.Confirmed
            if (rb.isEmpty() || rb.all { it == '*' || it == '•' })
                return Verify.MaskedPassword
            return Verify.Failed("كلمة السر في إعادة القراءة مختلفة عن اللي اتبعتت")
        }
        return Verify.Confirmed
    }

    /** Password value as returned for [net] in a fresh read (may be masked). */
    fun passwordValue(objects: Map<String, JSONObject>, net: WifiNet): String? {
        val root = objects[net.oid] ?: return null
        val field = net.passwordField ?: return null
        for (entry in AutoDiscoveryLogic.entriesIn(root)) {
            if (entry.optString(net.ssidField).trim() == net.ssid &&
                entry.opt(field) is String)
                return entry.optString(field)
        }
        return null
    }
}
