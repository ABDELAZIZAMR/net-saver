package com.zizo.netsaver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** In-app notification center (v14): every alert the app raises —
 *  daily-limit, update, control, family — is recorded here with its
 *  time and read state, so nothing is lost when the phone notification
 *  is swiped away. Stored on-device only, capped, never exported. */
object NotifCenter {
    const val CAT_LIMIT = "limit"
    const val CAT_UPDATE = "update"
    const val CAT_CONTROL = "control"
    const val CAT_FAMILY = "family"
    const val MAX = 200
    private const val KEY = "notif_center_v1"
    private val lock = Any()

    data class Entry(val id: Long, val ts: Long, val cat: String,
                     val title: String, val body: String, val read: Boolean)

    fun catLabel(cat: String) = when (cat) {
        CAT_LIMIT -> "⏱ حد"
        CAT_UPDATE -> "⬆️ تحديث"
        CAT_CONTROL -> "🛡 تحكم"
        CAT_FAMILY -> "👨‍👩‍👧 عائلة"
        else -> "🔔 تنبيه"
    }
    fun catIcon(cat: String) = when (cat) {
        CAT_LIMIT -> "⏱"; CAT_UPDATE -> "⬆️"
        CAT_CONTROL -> "🛡"; CAT_FAMILY -> "👨‍👩‍👧"; else -> "🔔"
    }

    // ---- pure logic (unit-tested) ----
    // Delimiter encoding (no org.json: keeps unit tests on plain JVM).
    private fun esc(t: String) = t.replace("\\", "\\\\")
        .replace("\u001f", " ").replace("\n", " ")
    fun encode(list: List<Entry>): String = list.take(MAX).joinToString("\n") { e ->
        listOf(e.id.toString(), e.ts.toString(), e.cat, esc(e.title.take(200)),
            esc(e.body.take(500)), if (e.read) "1" else "0").joinToString("\u001f")
    }
    fun decode(text: String?): List<Entry> = try {
        (text ?: "").lines().mapNotNull { line ->
            val f = line.split("\u001f"); if (f.size != 6) null else {
                val ts = f[1].toLongOrNull() ?: 0L
                if (ts <= 0) null else Entry(f[0].toLongOrNull() ?: ts, ts, f[2],
                    f[3].replace("\\\\", "\\"), f[4].replace("\\\\", "\\"), f[5] == "1")
            }
        }.sortedByDescending { it.ts }.take(MAX)
    } catch (e: Exception) { emptyList() }

    fun addTo(list: List<Entry>, e: Entry): List<Entry> =
        (listOf(e) + list).sortedByDescending { it.ts }.take(MAX)
    fun unreadCount(list: List<Entry>) = list.count { !it.read }
    fun markRead(list: List<Entry>, id: Long) =
        list.map { if (it.id == id) it.copy(read = true) else it }
    fun markAllRead(list: List<Entry>) = list.map { it.copy(read = true) }
    fun remove(list: List<Entry>, id: Long) = list.filter { it.id != id }
    fun filterCat(list: List<Entry>, cat: String?) =
        if (cat.isNullOrEmpty()) list else list.filter { it.cat == cat }

    /** Relative Arabic time: دلوقتي / من ٥ دقايق / من ساعتين / امبارح ١٤:٣٠ */
    fun timeLabel(ts: Long, now: Long): String {
        val diff = (now - ts).coerceAtLeast(0)
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        val dayFmt = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US)
        return when {
            diff < 60_000 -> "دلوقتي"
            diff < 3_600_000 -> "من ${diff / 60_000} دقيقة"
            diff < 86_400_000 -> "من ${diff / 3_600_000} ساعة"
            diff < 172_800_000 -> "امبارح ${fmt.format(java.util.Date(ts))}"
            else -> dayFmt.format(java.util.Date(ts))
        }
    }

    // ---- storage ----
    private fun sp(c: Context) = c.getSharedPreferences("saver", Context.MODE_PRIVATE)
    fun all(c: Context): List<Entry> = synchronized(lock) {
        decode(try { sp(c).getString(KEY, "") } catch (e: Exception) { "" })
    }
    private fun save(c: Context, list: List<Entry>) =
        sp(c).edit().putString(KEY, encode(list)).apply()
    fun unread(c: Context) = unreadCount(all(c))

    /** Records an entry (newest first). Returns it. */
    fun record(c: Context, cat: String, title: String, body: String): Entry =
        synchronized(lock) {
            val now = System.currentTimeMillis()
            // id unique even for bursts in the same millisecond
            val e = Entry(now * 1000 + (all(c).size % 1000), now, cat, title, body, false)
            save(c, addTo(all(c), e)); e
        }
    fun markRead(c: Context, id: Long) = synchronized(lock) { save(c, markRead(all(c), id)) }
    fun markAllRead(c: Context) = synchronized(lock) { save(c, markAllRead(all(c))) }
    fun remove(c: Context, id: Long) = synchronized(lock) { save(c, remove(all(c), id)) }
    fun clear(c: Context) = synchronized(lock) { sp(c).edit().remove(KEY).apply() }

    /** Records AND posts the phone notification; tapping it opens the
     *  notifications tab. One path for every alert in the app. */
    fun post(c: Context, cat: String, title: String, body: String,
             urgent: Boolean = false, notifId: Int = (title + body).hashCode()) {
        record(c, cat, title, body)
        try {
            val nm = c.getSystemService(NotificationManager::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("alerts",
                "تنبيهات الترشيد", NotificationManager.IMPORTANCE_DEFAULT))
            if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("alerts_high",
                "تنبيهات تجاوز الحد", NotificationManager.IMPORTANCE_HIGH))
            if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("updates",
                "تحديثات ترشيد النت", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(c, 44,
                Intent(c, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("open_tab", 4),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val channel = when { urgent -> "alerts_high"; cat == CAT_UPDATE -> "updates"; else -> "alerts" }
            nm.notify(notifId, (if (android.os.Build.VERSION.SDK_INT >= 26) Notification.Builder(c, channel) else @Suppress("DEPRECATION") Notification.Builder(c))
                .setContentTitle(title).setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setSmallIcon(when (cat) {
                    CAT_UPDATE -> android.R.drawable.stat_sys_download_done
                    CAT_LIMIT -> android.R.drawable.ic_dialog_alert
                    else -> android.R.drawable.ic_dialog_info })
                .setContentIntent(open).setAutoCancel(true)
                .setWhen(System.currentTimeMillis()).setShowWhen(true).build())
        } catch (e: Exception) { }
    }
}
