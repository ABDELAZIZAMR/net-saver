package com.zizo.netsaver

/** Pure smart logic: suggestions, quota forecast and profiles. Unit-testable. */
object Smart {
    data class Suggestion(val pkg: String, val label: String, val title: String,
                          val detail: String, val action: String, val value: Long)
    data class Forecast(val quotaBytes: Long, val usedBytes: Long, val avgDailyBytes: Long,
                        val projectedBytes: Long, val daysUntilEmpty: Int,
                        val daysLeftInMonth: Int, val level: Int) // 0 ok 1 watch 2 danger 3 empty
    data class Profile(val id: String, val name: String, val desc: String,
                       val speedCapKbps: Int, val blockControlled: Boolean)

    fun fmt(bytesIn: Long): String {
        val bytes = bytesIn.coerceAtLeast(0)
        return when {
        bytes >= 1_000_000_000 -> String.format("%.2f GB", bytes / 1e9)
        bytes >= 1_000_000 -> String.format("%.1f MB", bytes / 1e6)
        bytes >= 1_000 -> String.format("%.0f KB", bytes / 1e3)
        else -> "$bytes B"
        }
    }
    const val VIDEO_KBPS = 1500
    val profiles = listOf(
        Profile("home", "🏠 بيت", "تحكم عادي من غير سقف سرعة إضافي", 0, false),
        Profile("work", "💼 شغل", "سقف سرعة 512 kbps للبرامج المتحكم فيها عشان الفيديو يهدى", 512, false),
        Profile("sleep", "🌙 نوم", "منع البرامج المتحكم فيها من النت لحد ما ترجع لبروفايل تاني", 0, true),
        Profile("kids", "🧒 أطفال", "سرعة قصوى 512 kbps وقفل ليلي 21–7 للبرامج المتحكم فيها، مع حدود يومية جاهزة من زر وضع الأطفال", 512, false),
        Profile("video", "🎬 فيديو موفّر ⭐", "سقف 1500 kbps مع اندفاعات قصيرة تملأ مخزن الفيديو ثم تهدأ: جودة أقل وتوفير من غير تقطيع", VIDEO_KBPS, false)
    )
    fun profile(id: String) = profiles.firstOrNull { it.id == id } ?: profiles[0]
    /** Kids night block window 21:00-07:00. */
    fun kidsNight(hour: Int) = hour >= 21 || hour < 7
    /** 200GB / 3 phones / 30 days defaults. */
    const val SUGGESTED_QUOTA_GB = 200L
    const val DEVICE_MONTHLY_GB = 66L
    const val DEVICE_DAILY_MB = 2200L
    /** Ready kids daily limit (MB) scaled to the bundle size. */
    fun kidsLimitMb(quotaGb: Long) = when {
        quotaGb in 1..30 -> 100L; quotaGb in 31..100 -> 200L
        quotaGb in 101..200 -> 300L; else -> 500L }
    data class MonthCompare(val thisBytes: Long, val lastBytes: Long,
                            val diffBytes: Long, val diffPct: Int?)
    /** Same-period month comparison; pct null when last month had no data. */
    fun monthCompare(thisBytes: Long, lastBytes: Long): MonthCompare {
        val diff = thisBytes.coerceAtLeast(0) - lastBytes.coerceAtLeast(0)
        val pct = if (lastBytes <= 0) null
            else (diff.coerceIn(-Long.MAX_VALUE / 100, Long.MAX_VALUE / 100) * 100 / lastBytes)
                .coerceIn(-100_000L, 100_000L).toInt()
        return MonthCompare(thisBytes.coerceAtLeast(0), lastBytes.coerceAtLeast(0), diff, pct)
    }

    fun forecast(quotaGb: Long, usedMonthBytes: Long, avgDailyBytes: Long,
                 daysLeftInMonth: Int): Forecast? {
        if (quotaGb <= 0) return null
        // Clamp inputs so a corrupted/imported value can never overflow Long.
        val quota = quotaGb.coerceAtMost(100_000L) * 1_000_000_000L
        val used = usedMonthBytes.coerceIn(0L, Long.MAX_VALUE / 4)
        val avg = avgDailyBytes.coerceIn(0L, Long.MAX_VALUE / 256)
        val projected = used + avg * daysLeftInMonth.coerceIn(0, 62)
        val remaining = quota - used
        val daysUntil = when {
            remaining <= 0 -> 0
            avg <= 0 -> Int.MAX_VALUE
            else -> (remaining / avg).toInt()
        }
        val level = when {
            remaining <= 0 -> 3
            projected > quota -> 2
            used >= quota * 4 / 5 || projected >= quota * 9 / 10 -> 1
            else -> 0
        }
        return Forecast(quota, used, avg, projected, daysUntil,
            daysLeftInMonth.coerceAtLeast(0), level)
    }

    /** Suggestions from real usage of the selected period. [periodDays] scales daily rate. */
    fun suggestions(apps: List<AppUsage>, periodDays: Int, quotaGb: Long = 0): List<Suggestion> {
        if (apps.isEmpty()) return emptyList()
        val total = apps.sumOf { it.bytes.coerceAtLeast(0) }
        if (total <= 0) return emptyList()
        val out = ArrayList<Suggestion>()
        val days = periodDays.coerceAtLeast(1)
        for (app in apps.take(6)) {
            val share = app.bytes.coerceAtLeast(0) * 100 / total
            val dailyMb = app.bytes / days / 1_000_000L
            when {
                share >= 25 && out.none { it.pkg == app.pkg } -> out.add(Suggestion(
                    app.pkg, app.label, "قلّل سرعة ${app.label} لـ1500 kbps ⭐",
                    "${app.label} واخد $share% من الاستهلاك. 1500 kbps مع الاندفاعات القصيرة بينزّل جودة الفيديو ويوفر من غير تقطيع، عكس 512 اللي بيقطّع.",
                    "speed", VIDEO_KBPS.toLong()))
                dailyMb >= 200 && out.none { it.pkg == app.pkg } -> {
                    val lim = kidsLimitMb(quotaGb)
                    out.add(Suggestion(app.pkg, app.label,
                        "حط حد يومي $lim MB لـ${app.label}",
                        "متوسطه حوالي $dailyMb MB في اليوم. حد يومي $lim MB هيوقفه قبل ما ياكل الباقة.",
                        "limit", lim)) }
            }
            if (app.backgroundBytes >= 100_000_000L &&
                app.backgroundBytes * 100 / app.bytes.coerceAtLeast(1) >= 30 &&
                out.none { it.pkg == app.pkg && it.action == "schedule" }) {
                out.add(Suggestion(app.pkg, app.label,
                    "اقفل ${app.label} وقت النوم (22–7)",
                    "بيستهلك ${fmt(app.backgroundBytes)} في الخلفية. جدولة النوم هتوقف الاستهلاك الصامت.",
                    "schedule", 22))
            }
            if (out.size >= 4) break
        }
        if (total / days >= 2_000_000_000L) out.add(Suggestion("", "",
            "شغّل التوفير التلقائي",
            "متوسط الاستهلاك اليومي عالي (${fmt(total / days)}). التوفير التلقائي بيقلل السرعة بعد 1 GB في اليوم.",
            "auto", 1))
        return out.take(5)
    }

    /** True when the suggestion's effect is already in place, so it must
     *  leave the list instead of staying as if nothing happened (v15). */
    fun isApplied(s: Suggestion, speedKbps: Int, dailyLimitMb: Long,
                  scheduleStart: Int, scheduleEnd: Int, autoSaverOn: Boolean): Boolean =
        when (s.action) {
            "speed" -> speedKbps in 1..s.value.toInt()
            "limit" -> dailyLimitMb in 1..s.value
            "schedule" -> scheduleStart == 22 && scheduleEnd == 7
            "auto" -> autoSaverOn
            else -> false
        }

    /**
     * Adaptive burst token bucket. Video players download in segments:
     * strict per-packet pacing at the cap starves the player buffer and
     * the video stutters. This bucket lets a short burst (about 3 seconds
     * of the cap) through instantly to fill the buffer, then refills at
     * exactly the cap rate, so the long-term average — and the saving —
     * is unchanged. Pure and unit-testable with a simulated clock.
     */
    class BurstPacer(private val kbps: Int) {
        private val rateBytesPerMs = kbps * 1000.0 / 8.0 / 1000.0
        val burstBytes: Long = (kbps * 125L * 3).coerceIn(64_000L, 640_000L)
        private var tokens: Double = burstBytes.toDouble()
        private var lastMs: Long = -1L
        /** Reserve [bytes] at [nowMs]; returns how long to wait before sending. */
        @Synchronized fun reserve(bytes: Int, nowMs: Long): Long {
            if (kbps <= 0 || bytes <= 0) return 0L
            if (lastMs < 0L) lastMs = nowMs
            val effective = maxOf(nowMs, lastMs)
            if (effective > lastMs) {
                tokens = minOf(burstBytes.toDouble(),
                    tokens + (effective - lastMs) * rateBytesPerMs)
                lastMs = effective
            }
            if (tokens >= bytes) { tokens -= bytes; return 0L }
            val deficit = bytes - tokens
            val wait = (effective - nowMs) +
                kotlin.math.ceil(deficit / rateBytesPerMs).toLong()
            tokens = 0.0
            lastMs = nowMs + wait
            return wait
        }
    }
}
