package com.zizo.netsaver

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlin.concurrent.thread

/** Home-screen widget: today's Wi-Fi usage, top app, profile and control state. */
class WidgetProvider : AppWidgetProvider() {
    override fun onUpdate(c: Context, mgr: AppWidgetManager, ids: IntArray) {
        thread {
            try {
                val views = build(c)
                for (id in ids) mgr.updateAppWidget(id, views)
            } catch (e: Exception) { }
        }
    }
    companion object {
        fun updateAll(c: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(c)
                val ids = mgr.getAppWidgetIds(ComponentName(c, WidgetProvider::class.java))
                if (ids.isNotEmpty()) thread {
                    try {
                        val views = build(c)
                        for (id in ids) mgr.updateAppWidget(id, views)
                    } catch (e: Exception) { }
                }
            } catch (e: Exception) { }
        }
        private fun build(c: Context): RemoteViews {
            val v = RemoteViews(c.packageName, c.resources.getIdentifier("widget_saver", "layout", c.packageName))
            val open = PendingIntent.getActivity(c, 0,
                Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            v.setOnClickPendingIntent(c.resources.getIdentifier("widget_root", "id", c.packageName), open)
            if (!UsageRepo.hasPermission(c)) {
                v.setTextViewText(c.resources.getIdentifier("widget_total", "id", c.packageName), "غير متاح")
                v.setTextViewText(c.resources.getIdentifier("widget_sub", "id", c.packageName), "افتح التطبيق وفعّل إذن بيانات الاستخدام")
                return v
            }
            val list = UsageRepo.usage(c, true, UsageRepo.startOfDay()) ?: emptyList()
            val total = list.sumOf { it.bytes }
            v.setTextViewText(c.resources.getIdentifier("widget_total", "id", c.packageName), UsageRepo.fmt(total))
            val top = list.firstOrNull()
            v.setTextViewText(c.resources.getIdentifier("widget_sub", "id", c.packageName),
                "واي فاي النهارده" +
                (top?.let { " • الأعلى: ${it.label} ${UsageRepo.fmt(it.bytes)}" } ?: "") +
                "\n${Smart.profile(Prefs.profile(c)).name} • التحكم " +
                if (SaverVpnService.running) "شغال ✅" else "واقف")
            return v
        }
    }
}
