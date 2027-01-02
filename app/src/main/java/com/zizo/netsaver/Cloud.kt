package com.zizo.netsaver

import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Optional cloud sync/control outside the home.
 *
 *  Transport is an ntfy-compatible HTTPS relay (default https://ntfy.sh,
 *  or the family's own self-hosted server set in the app). The topic name
 *  is an unguessable HMAC of the family code, and every payload (usage
 *  summary or remote command, already HMAC-signed by [Family]) is
 *  AES-256-GCM encrypted with a key derived from the family code before
 *  it leaves the phone. The relay only ever sees ciphertext on an
 *  anonymous topic; without the family code nothing can be read, forged
 *  or replayed (commands are also freshness- and sequence-checked).
 *  Cloud sync is OFF unless the family turns it on. */
object Cloud {
    const val DEFAULT_BASE = "https://ntfy.sh"

    /** v25: HTTPS only. A plain-HTTP relay would leak the topic and
     *  timing and let a MITM replay or block; invalid input falls back
     *  to the default HTTPS relay instead of silently downgrading. */
    fun baseUrl(custom: String): String {
        val u = custom.trim().trimEnd('/')
        return if (u.startsWith("https://") && u.length > 8) u else DEFAULT_BASE
    }

    /** Anonymous, unguessable topic derived from the family code. */
    fun topic(code: String): String =
        "ns-" + Family.hmac(code, "net-saver-cloud-topic").take(32)

    private fun key(code: String): SecretKeySpec {
        val raw = MessageDigest.getInstance("SHA-256")
            .digest(("netsaver-cloud:" + Family.normalize(code)).toByteArray())
        return SecretKeySpec(raw, "AES")
    }

    /** Encrypt a signed family payload for the relay. */
    fun encrypt(code: String, plain: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(code), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plain.toByteArray())
        return "NSCLOUD1." + Crypto.b64(iv + ct)
    }

    /** Decrypt a relay payload; null on wrong code or tampering. */
    fun decrypt(code: String, msg: String): String? = try {
        if (!msg.startsWith("NSCLOUD1.")) null else {
            val raw = Crypto.unb64(msg.removePrefix("NSCLOUD1."))
            if (raw.size <= 12) null else {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(code),
                    GCMParameterSpec(128, raw.copyOfRange(0, 12)))
                String(cipher.doFinal(raw.copyOfRange(12, raw.size)))
            }
        }
    } catch (e: Exception) { null }

    /** Publish one encrypted payload. Returns true on HTTP 200. */
    fun publish(base: String, code: String, plain: String): Boolean = try {
        val conn = URL(baseUrl(base) + "/" + topic(code))
            .openConnection() as HttpURLConnection
        conn.requestMethod = "POST"; conn.instanceFollowRedirects = false
        conn.connectTimeout = 8000; conn.readTimeout = 8000
        conn.doOutput = true
        conn.setRequestProperty("User-Agent", "NetSaver-Cloud")
        conn.setRequestProperty("Cache", "yes")
        conn.outputStream.use { it.write(encrypt(code, plain).toByteArray()) }
        val ok = conn.responseCode == 200
        conn.disconnect(); ok
    } catch (e: Exception) { false }

    /** Extract "message" fields from ntfy JSON-lines poll output. */
    fun parsePoll(jsonLines: String): List<String> =
        Regex("\"message\"\\s*:\\s*\"([^\"]*)\"").findAll(jsonLines)
            .map { it.groupValues[1] }.toList()

    /** Poll cached messages since [sinceSec] (unix seconds), decrypted. */
    fun poll(base: String, code: String, sinceSec: Long): List<String> = try {
        val url = baseUrl(base) + "/" + topic(code) +
            "/json?poll=1&since=" + sinceSec.coerceAtLeast(0)
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000; conn.readTimeout = 15000; conn.instanceFollowRedirects = false
        conn.setRequestProperty("User-Agent", "NetSaver-Cloud")
        if (conn.responseCode != 200) { conn.disconnect(); emptyList() }
        else conn.inputStream.use { String(it.readNBytesCompat(1_000_000)) }
            .let { parsePoll(it).mapNotNull { m -> decrypt(code, m) } }
            .also { conn.disconnect() }
    } catch (e: Exception) { emptyList() }
}

/** Bounded read (API 24 safe): never let a relay OOM the phone. */
internal fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192)
    while (out.size() <= max) { val n = read(buf); if (n < 0) break; out.write(buf, 0, n) }
    return out.toByteArray()
}
