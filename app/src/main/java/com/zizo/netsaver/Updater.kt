package com.zizo.netsaver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Self-update: (1) fixed HTTPS manifest URL (configurable, see UPDATE.md),
 *  (2) family LAN: a phone already on a newer version serves its own APK
 *  to the rest of the house, so Zizo sends the APK once, not per phone.
 *  Download is SHA-256 verified when the manifest provides a hash; install
 *  always goes through Android's installer with the user's one tap. */
object Updater {
    const val LAN_PORT = 47822
    data class Manifest(val versionCode: Int, val versionName: String,
                        val apkUrl: String, val sha256: String, val notes: String)

    fun currentVersion(c: Context): Pair<Int, String> = try {
        val p = c.packageManager.getPackageInfo(c.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode.toInt()
                   else @Suppress("DEPRECATION") p.versionCode
        code to (p.versionName ?: "")
    } catch (e: Exception) { 0 to "" }

    fun isNewer(remoteCode: Int, currentCode: Int) = remoteCode > currentCode

    fun parseManifest(json: String): Manifest? {
        fun str(k: String) = Regex("\"" + k + "\"\\s*:\\s*\"([^\"]*)\"")
            .find(json)?.groupValues?.get(1) ?: ""
        val code = Regex("\"versionCode\"\\s*:\\s*(\\d+)")
            .find(json)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val m = Manifest(code, str("versionName"), str("apkUrl"),
            str("sha256").lowercase(), str("notes"))
        // Remote manifests must be HTTPS; plain HTTP is only for the
        // token-protected family LAN offer, never for a published URL.
        return if (m.versionCode > 0 && m.apkUrl.startsWith("https://") &&
            m.sha256.matches(Regex("[0-9a-f]{64}"))) m else null
    }

    fun fetchManifest(url: String): Manifest? = try {
        if (!url.startsWith("https://")) null else {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 8000; conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "NetSaver-Updater")
        if (conn.responseCode != 200) { conn.disconnect(); null }
        else conn.inputStream.use { parseManifest(String(it.readNBytesCompat(200_000))) }
            .also { conn.disconnect() } }
    } catch (e: Exception) { null }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Downloads to cache; returns file only if size sane and hash matches (when given). */
    fun download(c: Context, apkUrl: String, expectedSha: String,
                 onProgress: (Int) -> Unit = {}): File? = try {
        val dir = File(c.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "net-saver-update.apk")
        val conn = URL(apkUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000; conn.readTimeout = 30000; conn.instanceFollowRedirects = false
        conn.setRequestProperty("User-Agent", "NetSaver-Updater")
        if (conn.responseCode != 200) null else {
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                out.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024); var done = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        done += n
                        if (done > 200_000_000L) throw java.io.IOException("update too large")
                        os.write(buf, 0, n)
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
            when {
                out.length() < 100_000 -> { out.delete(); null }
                expectedSha.isNotEmpty() && sha256(out) != expectedSha -> { out.delete(); null }
                else -> out
            }
        }
    } catch (e: Exception) { null }

    fun canInstall(c: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || c.packageManager.canRequestPackageInstalls()

    /** v25: verify the downloaded file really is a newer build of THIS
     *  app signed with THIS app's certificate before handing it to the
     *  installer. Android would reject mismatches anyway; failing here
     *  gives a clear refusal instead of a confusing installer error and
     *  stops a forged LAN offer from even reaching the prompt. */
    fun verifyApk(c: Context, apk: File, expectedCode: Int): Boolean = try {
        val pm = c.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28)
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") android.content.pm.PackageManager.GET_SIGNATURES
        val arc = pm.getPackageArchiveInfo(apk.absolutePath, flags)
        val cur = pm.getPackageInfo(c.packageName, flags)
        fun certs(p: android.content.pm.PackageInfo): Set<String> {
            val sigs = if (Build.VERSION.SDK_INT >= 28)
                p.signingInfo?.apkContentsSigners else @Suppress("DEPRECATION") p.signatures
            return sigs?.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray())
                .joinToString("") { b -> "%02x".format(b) } }?.toSet() ?: emptySet()
        }
        val arcCode = if (arc == null) 0 else if (Build.VERSION.SDK_INT >= 28)
            arc.longVersionCode.toInt() else @Suppress("DEPRECATION") arc.versionCode
        arc != null && arc.packageName == c.packageName &&
            arcCode > currentVersion(c).first &&
            (expectedCode <= 0 || arcCode == expectedCode) &&
            certs(arc).isNotEmpty() && certs(arc) == certs(cur)
    } catch (e: Exception) { false }

    /** Hands the APK to Android's installer; user confirms once there. */
    fun install(c: Context, apk: File): Boolean {
        var session: PackageInstaller.Session? = null
        return try {
        val installer = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        session = installer.openSession(installer.createSession(params))
        apk.inputStream().use { input ->
            session!!.openWrite("net-saver.apk", 0, apk.length()).use { os ->
                input.copyTo(os); session!!.fsync(os)
            }
        }
        val intent = Intent(c, InstallReceiver::class.java)
            .setAction(c.packageName + ".INSTALL_RESULT")
        val pi = PendingIntent.getBroadcast(c, 42, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        session!!.commit(pi.intentSender); session!!.close(); session = null; true
    } catch (e: Exception) {
        try { session?.abandon() } catch (x: Exception) { }
        try { session?.close() } catch (x: Exception) { }
        false
    } }

    fun notifyUpdate(c: Context, versionName: String, from: String) {
        NotifCenter.post(c, NotifCenter.CAT_UPDATE,
            "فيه تحديث جديد لترشيد النت $versionName",
            "وصل من $from — افتح التطبيق وحدّث بضغطة واحدة", notifId = 88)
    }
}
