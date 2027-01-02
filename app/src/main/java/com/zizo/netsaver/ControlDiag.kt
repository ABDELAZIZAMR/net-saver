package com.zizo.netsaver

/** Pure, unit-testable diagnosis for control start + daily-limit state.
 *  v13: a failed start must always leave a named reason and a next step,
 *  never a silent stop (that is what made control look dead on Zizo's phone). */
object ControlDiag {
    // ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE (API 34). Passing the
    // type explicitly is required on Android 14+ targets; the 2-arg
    // startForeground() can throw and the old code swallowed it.
    const val FGS_TYPE_SPECIAL_USE = 1 shl 30
    fun fgsType(sdkInt: Int): Int = if (sdkInt >= 34) FGS_TYPE_SPECIAL_USE else 0

    /** What happens to one app under its daily limit right now. */
    fun limitState(usedBytes: Long, limitMb: Long, running: Boolean,
                   hasUsagePermission: Boolean): String {
        if (limitMb <= 0) return "none"
        if (!hasUsagePermission) return "no_permission"
        if (!running) return "control_off"
        val limit = limitMb * 1_000_000L
        return when {
            usedBytes >= limit -> "blocked"
            usedBytes >= limit * 4 / 5 -> "warn80"
            else -> "ok"
        }
    }

    fun limitStateText(state: String): String = when (state) {
        "none" -> "مفيش حد يومي على البرنامج ده"
        "no_permission" -> "إذن بيانات الاستخدام مش مفعّل، فالحد اليومي مش هيتنفذ"
        "control_off" -> "التحكم واقف، فالحد اليومي مش بيتنفذ دلوقتي"
        "blocked" -> "عدّى حدّه اليومي واتمنع من النت لآخر اليوم"
        "warn80" -> "قرب من حدّه اليومي (عدّى 80%)"
        else -> "لسه تحت حدّه اليومي"
    }

    const val LIMIT_EXPLANATION =
        "الحد اليومي بيشتغل كده: عند 80% يوصلك تنبيه، وعند 100% البرنامج " +
        "يتمنع من النت (واي فاي + داتا) لآخر اليوم ويرجع لوحده بعد نص الليل. " +
        "الفحص كل 15 ثانية، والمنع بيشتغل بس والتحكم شغال؛ لو التحكم واقف " +
        "البرنامج يكمل استهلاك، وأول ما تشغّل التحكم وهو فوق الحد هيتمنع فورًا. " +
        "حصة التليفون اليومية (2.2GB) تنبيه بس، مش منع للتليفون كله."

    /** Named start-failure codes -> what Zizo should do next. */
    fun advice(code: String): String = when (code) {
        "no_apps" -> "اختار برنامج واحد على الأقل من تبويب البرامج (منع أو حد أو سرعة) وبعدين شغّل التحكم"
        "apps_missing" -> "البرامج المختارة مش موجودة على التليفون ده. اختار برامج مثبتة من تبويب البرامج"
        "consent_denied" -> "موافقة VPN اترفضت. دوس تشغيل التحكم ووافق على طلب VPN"
        "consent_needed" -> "أندرويد محتاج موافقة VPN مرة واحدة. دوس تشغيل التحكم ووافق"
        "establish_null" -> "أندرويد رفض إنشاء نفق التحكم. غالبًا فيه VPN تاني شغال أو VPN دائمًا لبرنامج تاني: اقفل أي VPN تاني من الإعدادات ← الشبكة ← VPN وبعدين جرّب تاني"
        "foreground" -> "أندرويد منع تشغيل خدمة التحكم في الخلفية. افتح التطبيق ودوس تشغيل التحكم وانت جواه، واسمح بالإشعارات لو طلب"
        "start_not_allowed" -> "أندرويد منع البدء من الخلفية. افتح التطبيق بنفسك ودوس تشغيل التحكم"
        else -> "افتح تبويب الحماية واعمل الاختبار الذاتي، وهيقولك السبب بالاسم"
    }

    fun describe(code: String, detail: String): String {
        val head = when (code) {
            "no_apps" -> "التحكم ما اشتغلش: مفيش برامج مختارة"
            "apps_missing" -> "التحكم ما اشتغلش: البرامج المختارة مش مثبتة"
            "consent_denied" -> "التحكم ما اشتغلش: موافقة VPN اترفضت"
            "consent_needed" -> "التحكم ما اشتغلش: موافقة VPN لسه مطلوبة"
            "establish_null" -> "التحكم ما اشتغلش: أندرويد رفض نفق VPN"
            "foreground" -> "التحكم ما اشتغلش: خدمة المقدمة اترفضت"
            "start_not_allowed" -> "التحكم ما اشتغلش: البدء من الخلفية مرفوض"
            else -> "التحكم ما اشتغلش"
        }
        return if (detail.isBlank()) head else "$head ($detail)"
    }
}

/** API 24/25-safe foreground-service start. */
fun android.content.Context.startServiceCompat(intent: android.content.Intent) {
    if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent)
    else startService(intent)
}
