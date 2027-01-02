package com.zizo.netsaver

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Process
import java.util.Calendar

data class AppUsage(val pkg: String, val label: String, val uid: Int, val bytes: Long, val backgroundBytes: Long = 0L)

object UsageRepo {
    fun hasPermission(c: Context): Boolean { return try {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false
        val mode = ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) { false } }

    fun startOfDay(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun startOfMonth(): Long = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun usage(c: Context, wifi: Boolean, start: Long): List<AppUsage>? =
        usageRange(c, wifi, start, System.currentTimeMillis())
    /** [start, end) window. wifi=true for Wi-Fi, false for mobile data. */
    fun usageRange(c: Context, wifi: Boolean, start: Long, end: Long): List<AppUsage>? {
        if (!hasPermission(c) || end <= start) return null
        return try {
            val nsm = c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val type = if (wifi) ConnectivityManager.TYPE_WIFI else ConnectivityManager.TYPE_MOBILE
            val stats = nsm.querySummary(type, null, start, end)
            val perUid = HashMap<Int, Long>(); val perUidBg = HashMap<Int, Long>()
            val bucket = NetworkStats.Bucket()
            try {
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val total = bucket.rxBytes + bucket.txBytes
                    if (total > 0) {
                        perUid[bucket.uid] = (perUid[bucket.uid] ?: 0L) + total
                        if (bucket.state != NetworkStats.Bucket.STATE_FOREGROUND)
                            perUidBg[bucket.uid] = (perUidBg[bucket.uid] ?: 0L) + total
                    }
                }
            } finally { stats.close() }
            val pm = c.packageManager
            val out = ArrayList<AppUsage>()
            for ((uid, bytes) in perUid) {
                val pkgs = pm.getPackagesForUid(uid)
                if (pkgs.isNullOrEmpty()) continue
                val pkg = pkgs[0]
                val label = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (e: PackageManager.NameNotFoundException) { pkg }
                out.add(AppUsage(pkg, label, uid, bytes, perUidBg[uid] ?: 0L))
            }
            out.sortByDescending { it.bytes }
            out
        } catch (e: Exception) { null }
    }

    fun todayTotalBytes(c: Context, pkg: String): Long {
        var total = 0L
        for (wifi in listOf(true, false)) {
            val list = usage(c, wifi, startOfDay()) ?: continue
            total += list.filter { it.pkg == pkg }.sumOf { it.bytes }
        }
        return total
    }

    fun startOfWeek(): Long = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_WEEK, firstDayOfWeek); set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (timeInMillis > System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, -7)
    }.timeInMillis
    /** Merged wifi+mobile usage since [start]. Null if unavailable. */
    fun merged(c: Context, start: Long): List<AppUsage>? {
        if (!hasPermission(c)) return null
        val all = HashMap<String, AppUsage>()
        var any = false
        for (w in listOf(true, false)) {
            val l = usage(c, w, start) ?: continue
            any = true
            for (a in l) {
                val old = all[a.pkg]
                all[a.pkg] = if (old == null) a else old.copy(
                    bytes = old.bytes + a.bytes,
                    backgroundBytes = old.backgroundBytes + a.backgroundBytes)
            }
        }
        return if (any) all.values.sortedByDescending { it.bytes } else null
    }

    /** Total bytes (wifi+mobile) for each of the last 7 days, oldest first. */
    fun last7Days(c: Context): List<Long>? {
        if (!hasPermission(c)) return null
        val out = ArrayList<Long>()
        for (i in 6 downTo 0) {
            val start = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, -i)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val end = start + 86_400_000L
            var total = 0L
            for (w in listOf(true, false)) {
                try {
                    val nsm = c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
                    val type = if (w) ConnectivityManager.TYPE_WIFI else ConnectivityManager.TYPE_MOBILE
                    val stats = nsm.querySummary(type, null, start, minOf(end, System.currentTimeMillis()))
                    val bucket = NetworkStats.Bucket()
                    try {
                        while (stats.hasNextBucket()) {
                            stats.getNextBucket(bucket)
                            total += bucket.rxBytes + bucket.txBytes
                        }
                    } finally { stats.close() }
                } catch (e: Exception) { }
            }
            out.add(total)
        }
        return out
    }

    fun series(c: Context, wifi: Boolean, period: Int): List<Long>? {
        if (!hasPermission(c)) return null
        val buckets = when(period){0->24;1->7;else->30}
        val span = when(period){0->3_600_000L;else->86_400_000L}
        val start0 = when(period){0->startOfDay();1->System.currentTimeMillis()-6*86_400_000L;else->System.currentTimeMillis()-29*86_400_000L}
        val out=ArrayList<Long>()
        for(i in 0 until buckets){
            val st=start0+i*span; val en=minOf(st+span,System.currentTimeMillis())
            var total=0L
            if(en>st) try{
                val nsm=c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
                val type=if(wifi) ConnectivityManager.TYPE_WIFI else ConnectivityManager.TYPE_MOBILE
                val stats=nsm.querySummary(type,null,st,en); val b=NetworkStats.Bucket()
                try{while(stats.hasNextBucket()){stats.getNextBucket(b); total+=b.rxBytes+b.txBytes}}
                finally{stats.close()}
            }catch(e:Exception){}
            out.add(total)
        }
        return out
    }
    /** This month so far vs the same elapsed period last month. */
    fun monthWindows(now: Long = System.currentTimeMillis()): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val thisStart = (cal.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        // Callers must clamp the last-month window end to thisStart:
        // on Mar 31 the elapsed window is longer than February and
        // would otherwise overlap this month.
        val lastStart = (cal.clone() as Calendar).apply {
            add(Calendar.MONTH, -1); set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return thisStart to lastStart
    }
    fun fmt(bytesIn: Long): String {
        val bytes = bytesIn.coerceAtLeast(0)
        return when {
        bytes >= 1_000_000_000 -> String.format("%.2f GB", bytes / 1e9)
        bytes >= 1_000_000 -> String.format("%.1f MB", bytes / 1e6)
        bytes >= 1_000 -> String.format("%.0f KB", bytes / 1e3)
        else -> "$bytes B"
        }
    }
}
