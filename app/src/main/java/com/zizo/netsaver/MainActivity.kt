package com.zizo.netsaver

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlin.concurrent.thread

object Ui {
    // Exact tokens from the approved interactive mockup (pscreen).
    var light = false
    var bg = Color.rgb(11, 17, 32); var bgTop = Color.rgb(16, 27, 49)
    var card = Color.argb(14, 255, 255, 255); var card2 = Color.argb(20, 255, 255, 255)
    var solid = Color.rgb(22, 33, 58)
    var line = Color.argb(23, 255, 255, 255); var track = Color.argb(31, 255, 255, 255)
    val acc = Color.rgb(47, 124, 246); val acc2 = Color.rgb(18, 194, 184)
    var teal = acc2
    val amber = Color.rgb(245, 158, 11); var text = Color.rgb(238, 243, 251)
    var muted = Color.rgb(147, 165, 196); val danger = Color.rgb(248, 113, 113)
    val green = Color.rgb(34, 197, 94)
    var font: Typeface? = null; var fontBold: Typeface? = null
    fun applyTheme(lightMode: Boolean) {
        light = lightMode
        if (lightMode) {
            bg = Color.rgb(247, 250, 253); bgTop = Color.rgb(238, 244, 252)
            card = Color.WHITE; card2 = Color.rgb(238, 244, 252); solid = Color.WHITE
            line = Color.rgb(227, 234, 244); track = Color.rgb(230, 237, 247)
            text = Color.rgb(18, 32, 58); muted = Color.rgb(91, 107, 133)
        } else {
            bg = Color.rgb(11, 17, 32); bgTop = Color.rgb(16, 27, 49)
            card = Color.argb(14, 255, 255, 255); card2 = Color.argb(20, 255, 255, 255)
            solid = Color.rgb(22, 33, 58)
            line = Color.argb(23, 255, 255, 255); track = Color.argb(31, 255, 255, 255)
            text = Color.rgb(238, 243, 251); muted = Color.rgb(147, 165, 196)
        }
        teal = acc2
    }
    private fun den() = android.content.res.Resources.getSystem().displayMetrics.density
    fun rounded(color: Int, r: Float = 20f) = GradientDrawable().apply {
        setColor(color); cornerRadius = r * den()
        setStroke((1f * den()).toInt().coerceAtLeast(1), line)
    }
    fun grad(r: Float = 24f) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(acc, acc2)).apply {
        cornerRadius = r * den() }
    fun bgGrad() = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(bgTop, bg, bg))
}

class RingView(c: android.content.Context) : View(c) {
    var pct = 0f; var ringColor = Color.WHITE
    var trackColor = Color.argb(71, 255, 255, 255); var strokeDp = 9f
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val den = resources.displayMetrics.density
        val sw = strokeDp * den
        val r = (minOf(width, height) - sw) / 2f
        val cx = width / 2f; val cy = height / 2f
        val base = Paint().apply { color = trackColor; style = Paint.Style.STROKE
            strokeWidth = sw; isAntiAlias = true }
        canvas.drawCircle(cx, cy, r, base)
        val arc = Paint().apply { color = ringColor; style = Paint.Style.STROKE
            strokeWidth = sw; strokeCap = Paint.Cap.ROUND; isAntiAlias = true }
        canvas.drawArc(cx - r, cy - r, cx + r, cy + r, -90f,
            360f * pct.coerceIn(0f, 1f), false, arc)
    }
}

class BarChart(c: android.content.Context) : View(c) {
    private val den = c.resources.displayMetrics.density
    private val fs = c.resources.configuration.fontScale.coerceAtMost(1.3f)
    var values: List<Long> = emptyList(); var labels: List<String> = emptyList()
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val chartH = height - 24f * den
        if (values.isEmpty() || values.all { it == 0L }) {
            val p = Paint().apply { color = Ui.muted; textSize = 15f * den * fs; textAlign = Paint.Align.CENTER }
            canvas.drawText("غير متاح — مفيش استهلاك في الفترة دي", width / 2f, height / 2f, p); return
        }
        val max = values.max().coerceAtLeast(1L); val peak = values.indexOf(max)
        val slot = width.toFloat() / values.size
        val tp = Paint().apply { color = Ui.muted; textSize = 11f * den * fs; typeface = Ui.font; textAlign = Paint.Align.CENTER }
        for ((i, v) in values.withIndex()) {
            val h = (chartH - 18f * den) * v / max
            val bw = minOf(slot * 0.72f, 30f * den)
            val x = i * slot + (slot - bw) / 2f
            val paint = Paint().apply { isAntiAlias = true
                shader = android.graphics.LinearGradient(0f, chartH - h, 0f, chartH,
                    if (i == peak) Color.rgb(251, 191, 36) else Ui.acc2,
                    if (i == peak) Color.rgb(249, 115, 22) else Ui.acc,
                    android.graphics.Shader.TileMode.CLAMP) }
            if (h > 4) canvas.drawRoundRect(x, chartH - h, x + bw, chartH, 8f * den, 8f * den, paint)
            if (values.size <= 8 && v > 0) canvas.drawText(UsageRepo.fmt(v),
                i * slot + slot * 0.5f, chartH - h - 5f * den, tp)
            if (labels.size <= 8 || i % 5 == 0 || i == values.lastIndex)
                canvas.drawText(labels.getOrElse(i) { "" }, i * slot + slot * 0.5f, height - 6f * den, tp)
        }
    }
}

/** Line icons drawn like the mockup (v24): each glyph matches its screen. */
class LineIconView(c: android.content.Context) : View(c) {
    var kind = 0; var tint = Ui.muted
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val den = resources.displayMetrics.density
        val w = width.toFloat(); val h = height.toFloat()
        val paint = Paint().apply { color = tint; style = Paint.Style.STROKE
            strokeWidth = 1.9f * den; strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND; isAntiAlias = true }
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            canvas.drawLine(x1 * w, y1 * h, x2 * w, y2 * h, paint)
        fun rect(x1: Float, y1: Float, x2: Float, y2: Float, r: Float = 0.12f) =
            canvas.drawRoundRect(x1 * w, y1 * h, x2 * w, y2 * h, r * w, r * w, paint)
        fun dot(x: Float, y: Float) = canvas.drawCircle(x * w, y * h, 0.055f * w,
            Paint().apply { color = tint; isAntiAlias = true })
        when (kind) {
            0 -> { // home: roof + walls + door
                line(0.14f, 0.46f, 0.5f, 0.16f); line(0.5f, 0.16f, 0.86f, 0.46f)
                line(0.24f, 0.4f, 0.24f, 0.84f); line(0.76f, 0.4f, 0.76f, 0.84f)
                line(0.24f, 0.84f, 0.76f, 0.84f); rect(0.42f, 0.58f, 0.58f, 0.84f, 0.04f) }
            6 -> { // devices: two phones
                rect(0.14f, 0.2f, 0.52f, 0.86f, 0.08f); line(0.28f, 0.76f, 0.38f, 0.76f)
                rect(0.56f, 0.3f, 0.88f, 0.86f, 0.08f); line(0.67f, 0.76f, 0.77f, 0.76f) }
            5 -> { // router: box + antennas + signal arcs
                rect(0.12f, 0.58f, 0.88f, 0.82f, 0.08f)
                line(0.28f, 0.58f, 0.2f, 0.24f); line(0.72f, 0.58f, 0.8f, 0.24f)
                dot(0.28f, 0.7f); dot(0.44f, 0.7f)
                canvas.drawArc(0.38f * w, 0.16f * h, 0.62f * w, 0.44f * h, 210f, 120f, false, paint)
                dot(0.5f, 0.42f) }
            1 -> { // apps: 2x2 grid
                rect(0.16f, 0.16f, 0.46f, 0.46f, 0.08f); rect(0.54f, 0.16f, 0.84f, 0.46f, 0.08f)
                rect(0.16f, 0.54f, 0.46f, 0.84f, 0.08f); rect(0.54f, 0.54f, 0.84f, 0.84f, 0.08f) }
            else -> { // more: sliders
                line(0.16f, 0.3f, 0.84f, 0.3f); line(0.16f, 0.5f, 0.84f, 0.5f)
                line(0.16f, 0.7f, 0.84f, 0.7f)
                canvas.drawCircle(0.66f * w, 0.3f * h, 0.09f * w, paint)
                canvas.drawCircle(0.34f * w, 0.5f * h, 0.09f * w, paint)
                canvas.drawCircle(0.58f * w, 0.7f * h, 0.09f * w, paint) }
        }
    }
}

class MainActivity : Activity() {
    private var wifi = true
    private var period = 0 // 0 day 1 week 2 month
    private var tab = 0 // 0 dashboard 1 apps 2 protect 3 family 4 notifications
    private var notifFilter: String? = null
    private var familyPeriod = 0 // 0 day 1 week 2 month
    private var hiddenUnlocked = false
    private var expandedDevice: String? = null
    private var devicesRouterTried = false
    private var expandedRouterDev: String? = null
    private var expandedApp: String? = null
    private var expandedMore: String? = null
    private var routerShowLogin = false
    private lateinit var content: LinearLayout
    private lateinit var chipRow: LinearLayout
    private lateinit var navRow: LinearLayout
    private var generation = 0
    @Volatile private var refreshInFlight = false
    /** Dialogs/toasts from background threads must not fire after the
     *  activity is gone (BadTokenException crash on rotation/exit). */
    private fun uiAlive() = !isFinishing && !isDestroyed
    /** Separate family app: simple screen only, no owner controls ever. */
    private val familyApp get() = Prefs.isFamilyApp(this)
    private var baseline: LongArray? = null
    private var baselineAt: String = ""
    // Responsive metrics: Huawei EMUI often runs large display/font scaling,
    // so every fixed size below is in dp (never raw px) and heights wrap text.
    private val density get() = resources.displayMetrics.density
    private val fontScale get() = resources.configuration.fontScale
    private val widthDp get() = resources.configuration.screenWidthDp
    private val compact get() = widthDp in 1..380
    private val largeFont get() = fontScale > 1.15f
    private fun d(v: Int) = (v * density).toInt()
    private fun d(v: Float) = v * density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(getSharedPreferences("ui", 0).getBoolean("light", false))
        Prefs.migrateFamilyActivation(this)
        try {
            Ui.font = Typeface.createFromAsset(assets, "plex_400.ttf")
            Ui.fontBold = Typeface.createFromAsset(assets, "plex_700.ttf")
        } catch (e: Exception) { }
        window.statusBarColor = Ui.bgTop; window.navigationBarColor = Ui.solid
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = Ui.bgGrad()
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        // appbar: 42dp gradient mark + name 19 + sub 12 with live dot,
        // spacer, fam-chip, mode + bell iconbtns (mockup exact)
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(d(18), d(10), d(18), d(8)) }
        head.addView(FrameLayout(this).apply {
            background = Ui.grad(13f)
            addView(ImageView(this@MainActivity).apply {
                try { setImageResource(resources.getIdentifier("ic_launcher", "mipmap", packageName)) } catch (e: Exception) {}
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(d(42), d(42)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(d(10), 0, 0, 0) }
        titles.addView(tv(if (familyApp) "شبكتي العائلة" else "شبكتي", 19f, Ui.text, true).apply { includeFontPadding = false })
        titles.addView(tv("● شبكة البيت متصلة", 12f, Ui.muted).apply { includeFontPadding = false })
        head.addView(titles)
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        if (familyApp || (Prefs.familyHidden(this) && !hiddenUnlocked))
            head.addView(tv("وضع العائلة", 12f, Ui.acc, true).apply {
                background = Ui.rounded(Ui.card, 999f); setPadding(d(11), d(5), d(11), d(5)) },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = d(8) })
        head.addView(iconBtn(if (Ui.light) "☾" else "☀") {
            getSharedPreferences("ui", 0).edit().putBoolean("light", !Ui.light).apply(); recreate()
        }, LinearLayout.LayoutParams(d(40), d(40)).apply { marginEnd = d(8) })
        head.addView(FrameLayout(this).apply {
            addView(iconBtn("◔") { tab = 4; buildNav(); refresh() },
                FrameLayout.LayoutParams(d(40), d(40)))
            val unread = NotifCenter.unread(this@MainActivity)
            if (unread > 0) addView(tv("$unread", 11f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = Ui.rounded(Color.rgb(239, 68, 68), 999f)
                setPadding(d(5), 0, d(5), 0) },
                FrameLayout.LayoutParams(-2, d(19), Gravity.TOP or Gravity.END))
        }, LinearLayout.LayoutParams(d(40), d(40)))
        root.addView(head)
        chipRow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            setPadding(d(16), d(6), d(16), d(18)) }
        root.addView(ScrollView(this).apply { addView(content); isVerticalScrollBarEnabled = false },
            LinearLayout.LayoutParams(-1, d(8), 1f))
        navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Ui.solid)
            setPadding(d(6), d(8), d(6), d(10)) }
        root.addView(navRow)
        setContentView(root)
        // Without POST_NOTIFICATIONS the control notification and limit
        // alerts are invisible on Android 13+, so ask once up front.
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED)
            try { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 11) }
            catch (e: Exception) { }
        intent?.getIntExtra("open_tab", -1)?.takeIf { it in 0..4 }?.let { tab = it }
        buildChips(); buildNav(); checkRemoteUpdate(false)
    }

    override fun onResume() { super.onResume()
        // Forced sync: if family sync was left on but died, restart it.
        if (!FamilySyncService.running && Prefs.familyCode(this).isNotEmpty() &&
            (Prefs.familyEnabled(this) || Prefs.cloudEnabled(this)))
            try { startFamilySync() } catch (e: Exception) { }
        buildNav(); refresh(); WidgetProvider.updateAll(this) }
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent); setIntent(intent)
        intent?.getIntExtra("open_tab", -1)?.takeIf { it in 0..4 }?.let { tab = it; buildNav(); refresh() }
    }

    private fun btn(): Button = Button(this).apply {
        typeface = Ui.font; isAllCaps = false; includeFontPadding = false
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        stateListAnimator = null; elevation = 0f }
    private fun et(): EditText = EditText(this).apply { typeface = Ui.font }
    private fun iconBtn(glyph: String, action: () -> Unit) = btn().apply {
        text = glyph; textSize = 17f; setTextColor(Ui.text)
        background = Ui.rounded(Ui.card, 13f); setPadding(0, 0, 0, 0)
        setOnClickListener { action() } }
    private fun tv(s: String, size: Float, color: Int = Ui.text, bold: Boolean = false) =
        TextView(this).apply {
            text = s
            textSize = size
            setTextColor(color); includeFontPadding = false
            typeface = if (bold) (Ui.fontBold ?: Typeface.DEFAULT_BOLD) else Ui.font
        }
    /** seg control (mockup): card track, gradient selected pill. */
    private fun segRow(items: List<Pair<String, Boolean>>, onPick: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(Ui.card, 14f); setPadding(d(4), d(4), d(4), d(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(13) } }
        items.forEachIndexed { i, (label, on) ->
            row.addView(btn().apply {
                text = label; textSize = 13.5f
                setPadding(d(4), d(8), d(4), d(8))
                setTextColor(if (on) Color.WHITE else Ui.muted)
                background = if (on) Ui.grad(10f) else null
                typeface = Ui.fontBold
                setOnClickListener { onPick(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        return row
    }

    private fun chip(label: String, selected: Boolean, action: () -> Unit) = btn().apply {
        text = label; textSize = 13.5f; setSingleLine(false); maxLines = 2; minHeight = d(40)
        setPadding(d(6), d(6), d(6), d(6)); includeFontPadding = true
        setTextColor(if (selected) Color.WHITE else Ui.muted)
        background = if (selected) Ui.grad(12f) else Ui.rounded(Ui.card, 12f)
        typeface = Ui.fontBold
        setOnClickListener { action() }
    }

    private fun buildChips() { chipRow.removeAllViews() }

    private fun buildNav() {
        navRow.removeAllViews()
        val hidden = familyApp || (Prefs.familyHidden(this) && !hiddenUnlocked)
        val items = if (familyApp) listOf("استهلاكي" to 0, "إشعاراتي" to 4)
            else if (hidden) listOf("استهلاكي" to 0)
            else listOf("الرئيسية" to 0, "الأجهزة" to 6, "الراوتر" to 5,
                "البرامج" to 1, "المزيد" to 7)
        items.forEach { (label, t) ->
            val on = tab == t || (hidden && !familyApp && t == 0)
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(d(2), d(4), d(2), d(2)); isClickable = true
                setOnClickListener { tab = t; buildNav(); refresh() }
                addView(LineIconView(this@MainActivity).apply {
                    kind = t; tint = if (on) Ui.acc else Ui.muted
                }, LinearLayout.LayoutParams(d(24), d(24)))
                addView(tv(label, 11f, if (on) Ui.acc else Ui.muted, true).apply {
                    gravity = Gravity.CENTER; includeFontPadding = false
                    setPadding(0, d(3), 0, 0) })
            }
            navRow.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun periodLabel() = when (period) { 0 -> "النهارده"; 1 -> "آخر 7 أيام"; else -> "آخر 30 يوم" }
    private fun netLabel() = if (wifi) "واي فاي" else "داتا"
    private fun start() = when (period) {
        0 -> UsageRepo.startOfDay()
        1 -> System.currentTimeMillis() - 6 * 86_400_000L
        else -> System.currentTimeMillis() - 29 * 86_400_000L
    }

    private fun refresh() {
        val gen = ++generation
        content.removeAllViews()
        if (familyApp) {
            if (tab == 4) { showNotifications(); return }
            if (Prefs.familyCode(this).isEmpty()) { showFamilyJoin(); return }
            showHiddenFamily(); return
        }
        if (Prefs.familyHidden(this) && !hiddenUnlocked) { showHiddenFamily(); return }
        if (tab == 4) { showNotifications(); return }
        if (!UsageRepo.hasPermission(this)) { showPermission(); return }
        // loading state
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(0, d(48), 0, d(48))
            addView(ProgressBar(this@MainActivity))
            addView(tv("جاري تحميل استهلاك ${periodLabel()} على ${netLabel()}…", 15f, Ui.muted).apply {
                gravity = Gravity.CENTER; setPadding(0, d(10), 0, 0)
            })
        })
        if (refreshInFlight) return
        refreshInFlight = true
        thread {
          try {
            val list = UsageRepo.usage(this, wifi, start())
            val series = UsageRepo.series(this, wifi, period)
            val monthWifi = (UsageRepo.usage(this, true, UsageRepo.startOfMonth())
                ?: emptyList()).sumOf { it.bytes }
            val last7 = UsageRepo.series(this, true, 1) ?: emptyList()
            val avgDaily = if (last7.isEmpty()) 0L else last7.sum() / last7.size
            val (thisStart, lastStart) = UsageRepo.monthWindows()
            val elapsed = System.currentTimeMillis() - thisStart
            val thisMonthNet = (UsageRepo.usageRange(this, wifi, thisStart,
                System.currentTimeMillis()) ?: emptyList()).sumOf { it.bytes }
            val lastMonthNet = (UsageRepo.usageRange(this, wifi, lastStart,
                minOf(thisStart, lastStart + elapsed)) ?: emptyList()).sumOf { it.bytes }
            var todayAll = 0L
            for (w in listOf(true, false))
                todayAll += (UsageRepo.usage(this, w, UsageRepo.startOfDay())
                    ?: emptyList()).sumOf { it.bytes }
            runOnUiThread { if (gen == generation && uiAlive())
                show(list, series, monthWifi, avgDaily, thisMonthNet, lastMonthNet, todayAll) }
          } catch (e: Exception) {
          } finally { refreshInFlight = false }
        }
    }

    private fun showPermission() {
        val box = cardBox()
        box.addView(tv("محتاج إذن بيانات الاستخدام", 15f, Ui.text, true))
        box.addView(tv("عشان أعرض استهلاك كل برنامج بدقة. فعّل «ترشيد النت» من القائمة.\n\nلو التليفون رفض: معلومات التطبيق ← الثلاث نقط ← «السماح بالإعدادات المقيدة» وبعدين ارجع فعّل الإذن.",
            16f, Ui.muted).apply { setPadding(0, d(6), 0, d(10)) })
        box.addView(primaryBtn("فتح إعدادات الإذن") {
            try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            catch (e: Exception) {
                Toast.makeText(this, "مش قادر أفتح الإعدادات على التليفون ده", Toast.LENGTH_LONG).show() }
        })
        content.addView(box)
    }

    private fun cardBox() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = Ui.rounded(Ui.card, 20f)
        setPadding(d(15), d(15), d(15), d(15))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(13) }
    }

    private fun primaryBtn(label: String, action: () -> Unit) = btn().apply {
        text = label; textSize = 14.5f; isAllCaps = false
        setSingleLine(false); maxLines = 2; setPadding(d(12), d(13), d(12), d(13))
        setTextColor(Color.WHITE); background = Ui.grad(15f); typeface = Ui.fontBold
        layoutParams = LinearLayout.LayoutParams(-1, -2)
        setOnClickListener { action() }
    }

    private fun show(list: List<AppUsage>?, series: List<Long>?,
                     monthWifi: Long = 0, avgDailyWifi: Long = 0,
                     thisMonthNet: Long = 0, lastMonthNet: Long = 0, todayAll: Long = 0) {
        content.removeAllViews()
        when (tab) {
            0 -> showDashboard(list, series, monthWifi, avgDailyWifi, thisMonthNet, lastMonthNet, todayAll)
            1 -> showApps(list)
            3 -> showFamily()
            5 -> showRouter()
            6 -> showDevices()
            7 -> showMore(list, monthWifi, avgDailyWifi, thisMonthNet, lastMonthNet, todayAll)
            4 -> showNotifications()
            else -> showProtect()
        }
    }

    private fun showDashboard(list: List<AppUsage>?, series: List<Long>?,
                              monthWifi: Long = 0, avgDailyWifi: Long = 0,
                              thisMonthNet: Long = 0, lastMonthNet: Long = 0, todayAll: Long = 0) {
        if (list == null) { content.addView(emptyCard("غير متاح", "مش قادر أقرأ الاستهلاك دلوقتي")); return }
        val total = list.sumOf { it.bytes }
        // hero-card: gradient, quota left, ring, bar, meta (mockup exact)
        val quota = Prefs.quotaGb(this)
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = Ui.grad(24f)
            setPadding(d(18), d(18), d(18), d(18))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(13) } }
        val heroTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val heroTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val white = Color.WHITE; val whiteDim = Color.argb(224, 255, 255, 255)
        if (quota > 0) {
            val quotaBytes = quota * 1_000_000_000L
            val left = (quotaBytes - monthWifi).coerceAtLeast(0)
            val pct = (monthWifi * 100 / quotaBytes.coerceAtLeast(1)).toInt()
            heroTxt.addView(tv("الباقة الشهرية", 13f, whiteDim, true))
            heroTxt.addView(tv("${UsageRepo.fmt(left)} فاضلة", 31f, white, true)
                .apply { includeFontPadding = false })
            heroTxt.addView(tv("اتستخدم ${UsageRepo.fmt(monthWifi)} من $quota جيجا", 13f, whiteDim))
            heroTop.addView(heroTxt, LinearLayout.LayoutParams(0, -2, 1f))
            heroTop.addView(FrameLayout(this).apply {
                addView(RingView(this@MainActivity).apply { this.pct = pct / 100f },
                    FrameLayout.LayoutParams(d(88), d(88)))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    addView(tv("$pct%", 17f, white, true).apply { gravity = Gravity.CENTER; includeFontPadding = false })
                    addView(tv("من الباقة", 10f, whiteDim, true).apply { gravity = Gravity.CENTER; includeFontPadding = false })
                }, FrameLayout.LayoutParams(d(88), d(88)))
            }, LinearLayout.LayoutParams(d(88), d(88)))
            hero.addView(heroTop)
            hero.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
                background = Ui.rounded(Color.argb(71, 255, 255, 255), 99f)
                val f = pct.coerceIn(0, 100) / 100f
                addView(View(this@MainActivity).apply { background = Ui.rounded(white, 99f) },
                    LinearLayout.LayoutParams(0, -1, f.coerceAtLeast(0.01f)))
                addView(View(this@MainActivity), LinearLayout.LayoutParams(0, -1, 1f - f))
            }, LinearLayout.LayoutParams(-1, d(8)).apply { topMargin = d(14) })
            val cal = java.util.Calendar.getInstance()
            val daysLeft = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH) -
                cal.get(java.util.Calendar.DAY_OF_MONTH)
            val f = Smart.forecast(quota, monthWifi, avgDailyWifi, daysLeft)
            val rate = when (f?.level) { 0 -> "المعدل آمن"; 1 -> "المعدل محتاج حذر"
                2 -> "المعدل عالي"; 3 -> "الباقة خلصت حسابيًا"; else -> "غير متاح" }
            hero.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
                setPadding(0, d(8), 0, 0)
                addView(tv("فاضل $daysLeft يوم على التجديد", 12.5f, white, true),
                    LinearLayout.LayoutParams(0, -2, 1f))
                addView(tv(rate, 12.5f, white, true)) })
        } else {
            heroTxt.addView(tv("إجمالي ${periodLabel()} • ${netLabel()}", 13f, whiteDim, true))
            heroTxt.addView(tv(UsageRepo.fmt(total), 31f, white, true).apply { includeFontPadding = false })
            heroTxt.addView(tv("الباقة الشهرية لسه مش مضبوطة", 13f, whiteDim))
            heroTop.addView(heroTxt, LinearLayout.LayoutParams(0, -2, 1f))
            hero.addView(heroTop)
            hero.addView(btn().apply {
                text = "اضبط الباقة (200 جيجا مقترحة)"; textSize = 13.5f; minHeight = d(42)
                setTextColor(white); typeface = Ui.fontBold
                background = Ui.rounded(Color.argb(51, 255, 255, 255), 12f)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12) }
                setOnClickListener { guard { quotaDialog() } } })
        }
        content.addView(hero)
        // seg: اليوم / الأسبوع / الشهر (mockup place, under hero)
        content.addView(segRow(listOf("اليوم" to (period == 0), "الأسبوع" to (period == 1),
            "الشهر" to (period == 2))) { period = it; refresh() })
        // chart card
        val chartBox = cardBox()
        chartBox.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(tv(when (period) { 0 -> "استهلاك البيت النهاردة"
                1 -> "استهلاك البيت الأسبوع ده"; else -> "استهلاك البيت الشهر ده" },
                13f, Ui.muted, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(tv("${UsageRepo.fmt(total)}", 19f, Ui.text, true)) })
        val labels = when (period) {
            0 -> (0..23).map { "$it" }
            1 -> { val n = arrayOf("الأحد","الاثنين","الثلاثاء","الأربعاء","الخميس","الجمعة","السبت")
                (6 downTo 0).map { i -> val c = java.util.Calendar.getInstance()
                    .apply { add(java.util.Calendar.DAY_OF_YEAR, -i) }
                    n[c.get(java.util.Calendar.DAY_OF_WEEK) - 1].take(4) } }
            else -> (29 downTo 0).map { i -> val c = java.util.Calendar.getInstance()
                .apply { add(java.util.Calendar.DAY_OF_YEAR, -i) }; "${c.get(java.util.Calendar.DAY_OF_MONTH)}" }
        }
        chartBox.addView(BarChart(this).apply { values = series ?: emptyList(); this.labels = labels },
            LinearLayout.LayoutParams(-1, d(128)).apply { topMargin = d(8) })
        content.addView(chartBox)
        // devices summary card
        val devBox = cardBox()
        devBox.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(tv("كل جهاز استخدم قد إيه", 15f, Ui.text, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(btn().apply { text = "التحكم في الكل"; textSize = 12.5f
                setTextColor(Ui.acc); background = null; typeface = Ui.fontBold
                setPadding(d(4), d(6), d(4), d(6))
                setOnClickListener { tab = 6; buildNav(); refresh() } }) })
        val peers = try { Prefs.peers(this) } catch (e: Exception) { emptyList() }
        devBox.addView(devRow("تليفونك", "التحكم ${if (SaverVpnService.running) "شغال" else "واقف"}",
            total, total.coerceAtLeast(1)))
        peers.take(4).forEach { peer ->
            val bytes = Family.periodBytes(peer, period).coerceAtLeast(0)
            devBox.addView(devRow(peer.name,
                if (peer.running) "التحكم شغال" else "التحكم واقف ⚠️",
                bytes, maxOf(total, bytes).coerceAtLeast(1))) }
        if (peers.isEmpty()) devBox.addView(tv(
            "لسه مفيش تليفونات عائلة مربوطة — من الأجهزة اربطهم بكود العائلة",
            12.5f, Ui.muted).apply { setPadding(0, d(8), 0, 0) })
        content.addView(devBox)
        // suggestions (each own card, removed once applied)
        showSuggestions(list)
    }

    private fun devRow(name: String, sub: String, bytes: Long, maxBytes: Long): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, d(11), 0, d(11)) }
        row.addView(tv("▦", 20f, Ui.acc, true).apply { gravity = Gravity.CENTER
            background = Ui.rounded(Ui.track, 13f) }, LinearLayout.LayoutParams(d(42), d(42)))
        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            setPadding(d(11), 0, d(11), 0) }
        mid.addView(tv(name, 14.5f, Ui.text, true))
        mid.addView(tv(sub, 12f, Ui.muted))
        mid.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(Ui.track, 99f)
            val f = (bytes.toFloat() / maxBytes).coerceIn(0.02f, 1f)
            addView(View(this@MainActivity).apply { background = Ui.grad(99f) },
                LinearLayout.LayoutParams(0, -1, f))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, -1, 1f - f))
        }, LinearLayout.LayoutParams(-1, d(6)).apply { topMargin = d(7) })
        row.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(tv(UsageRepo.fmt(bytes), 14f, Ui.text, true))
        return row
    }

    private fun appRow(app: AppUsage, total: Long): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, d(11), 0, d(11)) }
        try { row.addView(ImageView(this).apply {
            setImageDrawable(packageManager.getApplicationIcon(app.pkg)) },
            LinearLayout.LayoutParams(d(42), d(42))) } catch (e: Exception) { }
        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            setPadding(d(11), 0, d(11), 0) }
        mid.addView(tv(app.label, 13.5f, Ui.text, true).apply { maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END })
        mid.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(Ui.track, 99f)
            val f = (app.bytes.toFloat() / total).coerceIn(0.02f, 1f)
            addView(View(this@MainActivity).apply { background = Ui.grad(99f) },
                LinearLayout.LayoutParams(0, -1, f))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, -1, 1f - f))
        }, LinearLayout.LayoutParams(-1, d(6)).apply { topMargin = d(6) })
        row.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(tv(UsageRepo.fmt(app.bytes), 13.5f, Ui.text, true))
        return row
    }

    private fun showSuggestions(list: List<AppUsage>) {
        val days = when (period) { 0 -> 1; 1 -> 7; else -> 30 }
        val sugg = Smart.suggestions(list, days, Prefs.quotaGb(this)).filter { sg ->
            val sch = if (sg.pkg.isEmpty()) intArrayOf(-1, -1) else Prefs.schedule(this, sg.pkg)
            !Smart.isApplied(sg,
                if (sg.pkg.isEmpty()) 0 else Prefs.speedKbps(this, sg.pkg),
                if (sg.pkg.isEmpty()) 0 else Prefs.dailyLimitMb(this, sg.pkg),
                sch.getOrElse(0) { -1 }, sch.getOrElse(1) { -1 }, Prefs.autoSaver(this)) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(11) } }
        head.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(tv("اقتراحات توفير", 15f, Ui.text, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(tv(if (sugg.isEmpty()) "كله مطبق ✅" else "${sugg.size} جديدة",
                11f, Ui.amber, true).apply {
                background = Ui.rounded(Color.argb(41, 245, 158, 11), 999f)
                setPadding(d(8), d(2), d(8), d(2)) }) })
        content.addView(head)
        sugg.forEach { sg ->
            val card = cardBox().apply { background = Ui.rounded(Ui.card, 18f)
                setPadding(d(14), d(14), d(14), d(14))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(11) } }
            card.addView(tv(sg.title, 14.5f, Ui.text, true))
            card.addView(tv(sg.detail, 13f, Ui.muted).apply { setPadding(0, d(6), 0, d(11)) })
            card.addView(btn().apply {
                text = "تطبيق الاقتراح"; textSize = 13.5f; minHeight = d(40)
                setPadding(d(18), d(9), d(18), d(9)); setTextColor(Color.WHITE)
                background = Ui.grad(12f); typeface = Ui.fontBold
                layoutParams = LinearLayout.LayoutParams(-2, -2)
                setOnClickListener { guard { applySuggestion(sg) } } })
            content.addView(card)
        }
    }

    // ---------- devices (mockup pics: router list + device sheet) ----------
    private data class DevItem(val key: String, val name: String, val mine: Boolean,
        val online: Boolean, val today: Long, val week: Long, val month: Long,
        val limitMb: Long, val hours: Int, val netMin: Int, val speedKbps: Int,
        val topApps: List<Pair<String, Long>>, val peer: Family.Peer?,
        val lan: LanDevice?, val icon: String)

    private fun showDevices() {
        // Auto-read router devices if credentials are saved (mockup list
        // is "الأجهزة المتصلة بالراوتر": phones + TV + laptop).
        if (routerDevices == null && CredentialStore(this).load() != null &&
            !devicesRouterTried) {
            devicesRouterTried = true
            thread {
                try {
                    val c = CredentialStore(this).load()!!
                    routerDevices = RouterSession.acquire(c.host, c.username, c.password)
                        .readLanHosts()
                } catch (e: Exception) { }
                runOnUiThread { if (uiAlive() && tab == 6) refresh() }
            }
        }
        thread {
            fun totalSince(start: Long) = listOf(true, false).sumOf { w ->
                (UsageRepo.usage(this, w, start) ?: emptyList()).sumOf { it.bytes } }
            val todayApps = (UsageRepo.usage(this, true, UsageRepo.startOfDay())
                ?: emptyList()).take(4).map { it.label to it.bytes }
            val items = mutableListOf<DevItem>()
            items.add(DevItem("mine", "هاتف ${Prefs.deviceName(this)}", true,
                SaverVpnService.running, totalSince(UsageRepo.startOfDay()),
                totalSince(UsageRepo.startOfWeek()), totalSince(UsageRepo.startOfMonth()),
                Family.effectiveLimitMb(Prefs.deviceDailyMb(this), Prefs.bonusMbToday(this)),
                Prefs.allowedHours(this), (Prefs.netSecToday(this) / 60).toInt(),
                Prefs.deviceSpeedKbps(this), todayApps, null, null, "▯"))
            val peers = if (Prefs.familyCode(this).isEmpty()) emptyList()
                else Prefs.peers(this)
            peers.forEach { p ->
                val ageMin = (System.currentTimeMillis() - p.seenAt) / 60_000
                items.add(DevItem(p.id, p.name, false, p.running && ageMin < 10,
                    p.todayWifi + p.todayData, p.weekTotal, p.monthTotal,
                    p.deviceDailyMb, p.allowedHours, p.netMinToday,
                    p.deviceSpeedKbps, Family.parseTopApps(p.topApps), p, null, "▯"))
            }
            // Router-only devices (TV, laptop…): no app, block from router.
            val mine = localIps()
            val knownNames = items.map { it.name }.toSet()
            routerDevices?.filter { it.active == true }?.forEach { dev ->
                val nm = dev.name ?: dev.hostName ?: dev.deviceName ?: return@forEach
                if (dev.ip != null && dev.ip in mine) return@forEach
                if (knownNames.any { nm.contains(it, true) || it.contains(nm, true) })
                    return@forEach
                val icon = when {
                    nm.contains("tv", true) || nm.contains("تلفز") -> "▭"
                    nm.contains("lap", true) || nm.contains("pc", true) ||
                        nm.contains("desk", true) -> "▱"
                    else -> "▯" }
                items.add(DevItem("lan:" + (dev.mac ?: nm), nm, false, true,
                    -1, -1, -1, -1, -1, -1, -1, emptyList(), null, dev, icon))
            }
            runOnUiThread { if (!uiAlive()) return@runOnUiThread
                val card = cardBox()
                card.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(tv("الأجهزة المتصلة بالراوتر", 15f, Ui.text, true),
                        LinearLayout.LayoutParams(0, -2, 1f))
                    addView(tv("${items.count { it.online }} شغالين دلوقتي", 12f,
                        Ui.green, true).apply {
                        background = Ui.rounded(Color.argb(36, 34, 197, 94), 999f)
                        setPadding(d(10), d(4), d(10), d(4)) })
                })
                items.forEachIndexed { i, dev ->
                    if (i > 0) card.addView(divider())
                    card.addView(deviceListRow(dev))
                }
                content.addView(card)
                if (peers.isEmpty() && Prefs.familyCode(this).isEmpty())
                    content.addView(primaryBtn("ربط تليفونات البيت بكود العائلة") {
                        tab = 3; buildNav(); refresh() })
                else if (routerDevices == null)
                    content.addView(btn().apply {
                        text = "اتصال بالراوتر عشان تظهر كل أجهزة البيت"
                        textSize = 13.5f; minHeight = d(46); setTextColor(Ui.teal)
                        background = Ui.rounded(Ui.card, 15f); typeface = Ui.fontBold
                        layoutParams = LinearLayout.LayoutParams(-1, -2)
                        setOnClickListener { tab = 5; buildNav(); refresh() } })
            }
        }
    }

    private fun devSubtitle(dev: DevItem): String {
        if (dev.lan != null) return "متصل دلوقتي • الاستهلاك غير متاح من الراوتر"
        val used = "استخدم ${UsageRepo.fmt(dev.today)} النهارده"
        if (dev.mine && dev.limitMb <= 0 && dev.hours <= 0)
            return "تليفونك — من غير حدود • $used"
        val parts = mutableListOf<String>()
        if (dev.limitMb > 0) parts.add("حد النت ${dev.limitMb / 1000.0} جيجا")
        if (dev.hours > 0) parts.add("وقت النت " +
            (if (dev.netMin >= 0) "${Family.fmtDuration(dev.netMin)} من " else "") +
            "${dev.hours} ساعة")
        if (dev.limitMb < 0 && dev.hours < 0)
            parts.add("حدّث التطبيق عنده عشان الحدود تظهر")
        parts.add(used)
        return parts.joinToString(" • ")
    }

    private fun deviceListRow(dev: DevItem): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, d(4), 0, d(4)); isClickable = true
            setOnClickListener { guard { deviceSheet(dev) } }
            addView(tv(dev.icon, 20f, Ui.acc, true).apply {
                gravity = Gravity.CENTER; background = Ui.rounded(Ui.track, 14f)
            }, LinearLayout.LayoutParams(d(46), d(46)))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(d(11), 0, d(8), 0)
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(tv(dev.name, 15f, Ui.text, true))
                    if (dev.mine) addView(tv("انت", 11.5f, Ui.green, true).apply {
                        background = Ui.rounded(Color.argb(36, 34, 197, 94), 999f)
                        setPadding(d(9), d(2), d(9), d(2))
                        layoutParams = LinearLayout.LayoutParams(-2, -2)
                            .apply { marginStart = d(8) } })
                    if (dev.lan?.internetBlocked == true)
                        addView(tv("محجوب", 11.5f, Ui.danger, true).apply {
                            background = Ui.rounded(Color.argb(36, 248, 113, 113), 999f)
                            setPadding(d(9), d(2), d(9), d(2))
                            layoutParams = LinearLayout.LayoutParams(-2, -2)
                                .apply { marginStart = d(8) } })
                })
                addView(tv(devSubtitle(dev), 12.5f, Ui.muted)
                    .apply { setPadding(0, d(3), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (!dev.mine) addView(btn().apply {
                val blocked = dev.lan?.internetBlocked == true
                text = if (blocked) "فك الحظر" else "احظر"
                textSize = 13f; minHeight = d(40); setPadding(d(16), d(8), d(16), d(8))
                setTextColor(Ui.danger); typeface = Ui.fontBold
                background = Ui.rounded(Color.argb(38, 248, 113, 113), 12f)
                setOnClickListener { guard { blockFromDevices(dev) } }
            })
        }

    private fun blockFromDevices(dev: DevItem) {
        val lan = dev.lan ?: routerDevices?.firstOrNull {
            val nm = it.name ?: it.hostName ?: ""
            nm.isNotEmpty() && (dev.name.contains(nm, true) || nm.contains(dev.name, true)) }
        if (lan?.mac == null) {
            Toast.makeText(this,
                "الحظر من الراوتر محتاج اتصال بالراوتر الأول من شاشة الراوتر",
                Toast.LENGTH_LONG).show()
            tab = 5; buildNav(); refresh(); return
        }
        blockRouterDevice(lan)
    }

    private fun blockRouterDevice(dev: LanDevice) {
        val store = CredentialStore(this)
        val creds = store.load()
        if (creds == null || dev.mac == null) {
            Toast.makeText(this, "اتصل بالراوتر الأول", Toast.LENGTH_LONG).show(); return
        }
        val blocked = dev.internetBlocked == true
        if (!blocked && BlockingLogic.selfCheck(dev, emptyList(), localIps())
                == BlockingLogic.SelfCheck.SELF) {
            Toast.makeText(this, "ده تليفونك نفسه، الحظر مرفوض عشان ما تفقدش الوصول للراوتر",
                Toast.LENGTH_LONG).show(); return
        }
        routerStatus = "جاري ${if (blocked) "فك الحظر" else "الحظر"}…"; refresh()
        thread {
            try {
                val client = RouterSession.acquire(creds.host, creds.username, creds.password)
                val out = client.executeAutoBlock(dev.mac!!, dev.ip, !blocked)
                routerDevices = client.readLanHosts()
                routerStatus = out.reportAr
                NotifCenter.post(this, NotifCenter.CAT_CONTROL,
                    if (blocked) "✅ اتفك حظر جهاز من الراوتر"
                    else "🚫 اتحظر جهاز من الراوتر",
                    "${dev.name ?: dev.mac}: ${out.reportAr}")
            } catch (e: Exception) {
                routerStatus = "❌ فشل: ${e.message ?: "غير متاح"}"
            }
            runOnUiThread { if (uiAlive()) refresh() }
        }
    }

    /** Device sheet exactly like mockup pics 2–3 (bottom sheet). */
    private fun deviceSheet(dev0: DevItem) {
        var dev = dev0
        val dlg = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Ui.solid, 26f)
            setPadding(d(18), d(10), d(18), d(18)) }
        val scroll = ScrollView(this).apply { addView(root) }
        fun stepperRow(label: String, value: String, hint: String,
                       onMinus: () -> Unit, onPlus: () -> Unit): LinearLayout {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
                setPadding(0, d(14), 0, 0) }
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(tv(label, 14.5f, Ui.text, true),
                    LinearLayout.LayoutParams(0, -2, 1f))
                addView(tv(value, 14f, Ui.acc, true))
            })
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, d(9), 0, 0)
                fun stepBtn(t: String, act: () -> Unit) = btn().apply {
                    text = t; textSize = 19f; setTextColor(Ui.text); typeface = Ui.fontBold
                    background = Ui.rounded(Ui.card2, 13f)
                    layoutParams = LinearLayout.LayoutParams(d(48), d(46))
                    setOnClickListener { guard { act() } } }
                addView(stepBtn("−", onMinus))
                addView(tv(value, 19f, Ui.text, true).apply { gravity = Gravity.CENTER },
                    LinearLayout.LayoutParams(0, -2, 1f))
                addView(stepBtn("+", onPlus))
                addView(tv(hint, 11.5f, Ui.muted).apply {
                    setPadding(d(10), 0, 0, 0) },
                    LinearLayout.LayoutParams(0, -2, 1f))
            })
            return box
        }
        fun rebuild() {
            root.removeAllViews()
            root.addView(View(this).apply {
                background = Ui.rounded(Ui.track, 999f)
                layoutParams = LinearLayout.LayoutParams(d(44), d(5))
                    .apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = d(12) } })
            root.addView(tv(dev.name, 19f, Ui.text, true))
            root.addView(tv(devSubtitle(dev) +
                (if (dev.week >= 0) " • الأسبوع ده ${UsageRepo.fmt(dev.week)}" else "") +
                (if (dev.month >= 0) " و${UsageRepo.fmt(dev.month)} الشهر ده" else ""),
                12.5f, Ui.muted).apply { setPadding(0, d(5), 0, d(10)) })
            if (dev.lan != null) {
                root.addView(tv("الجهاز ده ما عليهوش التطبيق، فالتحكم فيه من الراوتر بس: حظر أو فك حظر. الاستهلاك والحدود غير متاحة من الراوتر.",
                    13f, Ui.muted))
            } else {
                // orange usage bar vs daily limit
                root.addView(barRow(
                    if (dev.limitMb > 0) Family.gbBarFrac(dev.today, dev.limitMb) else 0f,
                    Ui.amber))
                root.addView(stepperRow("الحد اليومي",
                    if (dev.limitMb > 0) "${dev.limitMb / 1000.0} جيجا" else "من غير حد",
                    "لو عدّاه يتمنع باقي اليوم لوحده",
                    { val next = Family.stepLimitMb(
                        if (dev.mine) Prefs.deviceDailyMb(this) else dev.limitMb, -500)
                      if (dev.mine) Prefs.setDeviceDailyMb(this, next)
                      else sendRemote(dev.peer!!.id, dev.name, "limit_mb", next.toString())
                      dev = dev.copy(limitMb = next); rebuild() },
                    { val next = Family.stepLimitMb(
                        if (dev.mine) Prefs.deviceDailyMb(this) else dev.limitMb, 500)
                      if (dev.mine) Prefs.setDeviceDailyMb(this, next)
                      else sendRemote(dev.peer!!.id, dev.name, "limit_mb", next.toString())
                      dev = dev.copy(limitMb = next); rebuild() }))
                // net time today
                val effMin = Family.effectiveMinutes(dev.hours.coerceAtLeast(0), 0)
                root.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL; setPadding(0, d(16), 0, 0)
                    addView(tv("وقت النت النهارده", 14.5f, Ui.text, true),
                        LinearLayout.LayoutParams(0, -2, 1f))
                    addView(tv(when {
                        dev.hours < 0 -> "غير متاح"
                        dev.hours == 0 -> "من غير حد"
                        else -> "${Family.fmtDuration(dev.netMin)} من ${dev.hours} ساعة" },
                        13.5f, Ui.acc, true))
                })
                root.addView(barRow(Family.timeFrac(dev.netMin.coerceAtLeast(0), effMin),
                    Ui.acc2))
                root.addView(stepperRow("", if (dev.hours > 0) "${dev.hours} ساعة"
                    else "من غير حد",
                    "كل ضغطة نص ساعة. لو الوقت خلص يتمنع باقي اليوم",
                    { val next = (dev.hours.coerceAtLeast(0) - 1).coerceAtLeast(0)
                      if (dev.mine) Prefs.setAllowedHours(this, next)
                      else sendRemote(dev.peer!!.id, dev.name, "hours", next.toString())
                      dev = dev.copy(hours = next); rebuild() },
                    { val next = (dev.hours.coerceAtLeast(0) + 1).coerceAtMost(24)
                      if (dev.mine) Prefs.setAllowedHours(this, next)
                      else sendRemote(dev.peer!!.id, dev.name, "hours", next.toString())
                      dev = dev.copy(hours = next); rebuild() }))
                // quick today-only adjustments
                root.addView(tv("تعديل سريع لنهارده بس", 13.5f, Ui.muted, true)
                    .apply { setPadding(0, d(16), 0, d(9)) })
                fun quickRow(a: String, aAct: () -> Unit, b: String, bAct: () -> Unit) =
                    LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(-1, -2)
                            .apply { bottomMargin = d(9) }
                        fun q(t: String, green: Boolean, act: () -> Unit) = btn().apply {
                            text = t; textSize = 13f; minHeight = d(46)
                            setTextColor(if (green) Ui.green else Ui.danger)
                            background = Ui.rounded(Ui.card2, 13f); typeface = Ui.fontBold
                            setOnClickListener { guard { act() } } }
                        addView(q(a, true, aAct),
                            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = d(9) })
                        addView(q(b, false, bAct), LinearLayout.LayoutParams(0, -2, 1f))
                    }
                root.addView(quickRow("+ نص جيجا النهارده", {
                    if (dev.mine) { Prefs.addBonusMbToday(this, 500)
                        dev = dev.copy(limitMb = Family.effectiveLimitMb(
                            Prefs.deviceDailyMb(this), Prefs.bonusMbToday(this))) }
                    else { sendRemote(dev.peer!!.id, dev.name, "bonus_mb", "500")
                        dev = dev.copy(limitMb = dev.limitMb + 500) }
                    rebuild() },
                    "− نص جيجا النهارده", {
                    if (dev.mine) { Prefs.addBonusMbToday(this, -500)
                        dev = dev.copy(limitMb = Family.effectiveLimitMb(
                            Prefs.deviceDailyMb(this), Prefs.bonusMbToday(this))) }
                    else { sendRemote(dev.peer!!.id, dev.name, "bonus_mb", "-500")
                        dev = dev.copy(limitMb = (dev.limitMb - 500).coerceAtLeast(0)) }
                    rebuild() }))
                root.addView(quickRow("+ ساعة نت النهارده", {
                    if (dev.mine) Prefs.addBonusMinToday(this, 60)
                    else sendRemote(dev.peer!!.id, dev.name, "bonus_min", "60")
                    Toast.makeText(this, "اتضافت ساعة نت لنهارده بس",
                        Toast.LENGTH_SHORT).show() },
                    "− ساعة نت النهارده", {
                    if (dev.mine) Prefs.addBonusMinToday(this, -60)
                    else sendRemote(dev.peer!!.id, dev.name, "bonus_min", "-60")
                    Toast.makeText(this, "اتنقصت ساعة نت من نهارده بس",
                        Toast.LENGTH_SHORT).show() }))
                // speed cap slider (0 / 512 / 1000 / 1500 / 3000 / unlimited)
                val speeds = listOf(256, 512, 1000, 1500, 3000, 0)
                var speedIdx = speeds.indexOf(dev.speedKbps.coerceAtLeast(0))
                    .let { if (it < 0) speeds.lastIndex else it }
                root.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL; setPadding(0, d(10), 0, 0)
                    addView(tv("حد السرعة", 14.5f, Ui.text, true),
                        LinearLayout.LayoutParams(0, -2, 1f))
                    addView(tv(if (dev.speedKbps > 0) "${dev.speedKbps} kbps"
                        else "من غير حد", 13.5f, Ui.acc, true)
                        .apply { tag = "speedLabel" })
                })
                root.addView(SeekBar(this).apply {
                    max = speeds.lastIndex; progress = speedIdx
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                            if (!fromUser) return
                            speedIdx = p
                            val k = speeds[p]
                            (root.findViewWithTag<TextView>("speedLabel"))?.text =
                                if (k > 0) "$k kbps" else "من غير حد"
                        }
                        override fun onStartTrackingTouch(sb: SeekBar?) {}
                        override fun onStopTrackingTouch(sb: SeekBar?) {
                            val k = speeds[speedIdx]
                            guard {
                                if (dev.mine) Prefs.setDeviceSpeedKbps(this@MainActivity, k)
                                else sendRemote(dev.peer!!.id, dev.name,
                                    "device_speed", k.toString())
                                dev = dev.copy(speedKbps = k)
                            }
                        }
                    })
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) })
                // top apps
                root.addView(tv("أنهي برنامج معلّي الاستخدام عنده النهارده؟",
                    13.5f, Ui.muted, true).apply { setPadding(0, d(14), 0, d(4)) })
                if (dev.topApps.isEmpty())
                    root.addView(tv("غير متاح", 13f, Ui.muted))
                else {
                    val maxB = dev.topApps.maxOf { it.second }.coerceAtLeast(1)
                    dev.topApps.forEachIndexed { i, (label, bytes) ->
                        if (i > 0) root.addView(divider())
                        root.addView(LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            addView(tv(label.take(1).uppercase(), 15f, Color.WHITE, true)
                                .apply { gravity = Gravity.CENTER
                                    background = Ui.rounded(
                                        listOf(Color.rgb(20, 24, 34), Color.rgb(220, 38, 38),
                                            Color.rgb(37, 99, 235), Color.rgb(22, 163, 74))
                                            [i % 4], 12f) },
                                LinearLayout.LayoutParams(d(42), d(42)))
                            addView(LinearLayout(this@MainActivity).apply {
                                orientation = LinearLayout.VERTICAL
                                setPadding(d(10), 0, d(8), 0)
                                addView(LinearLayout(this@MainActivity).apply {
                                    orientation = LinearLayout.HORIZONTAL
                                    addView(tv(label, 14f, Ui.text, true))
                                    if (i == 0) addView(tv("الأعلى استهلاكًا", 11f,
                                        Ui.amber, true).apply {
                                        background = Ui.rounded(
                                            Color.argb(36, 245, 158, 11), 999f)
                                        setPadding(d(8), d(2), d(8), d(2))
                                        layoutParams = LinearLayout.LayoutParams(-2, -2)
                                            .apply { marginStart = d(8) } })
                                })
                                addView(barRow(bytes.toFloat() / maxB,
                                    if (i == 0) Ui.amber else Ui.acc))
                            }, LinearLayout.LayoutParams(0, -2, 1f))
                            addView(tv(UsageRepo.fmt(bytes), 13f, Ui.text, true))
                        })
                    }
                }
                if (!dev.mine) root.addView(tv(
                    "التطبيق شغال عنده في الخلفية ومحمي من الحذف برقمك السري.",
                    12.5f, Ui.green).apply {
                    background = Ui.rounded(Color.argb(28, 34, 197, 94), 14f)
                    setPadding(d(13), d(11), d(13), d(11))
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                        .apply { topMargin = d(14) } })
            }
            root.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, d(16), 0, 0)
                if (!dev.mine) addView(btn().apply {
                    text = if (dev.lan?.internetBlocked == true) "فك الحظر من الراوتر"
                        else "احظر من الراوتر"
                    textSize = 13.5f; minHeight = d(50); setTextColor(Ui.text)
                    background = Ui.rounded(Ui.card2, 14f); typeface = Ui.fontBold
                    setOnClickListener { guard { dlg.dismiss(); blockFromDevices(dev) } }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = d(10) })
                addView(btn().apply {
                    text = "تمام"; textSize = 14.5f; minHeight = d(50)
                    setTextColor(Color.WHITE); background = Ui.grad(14f)
                    typeface = Ui.fontBold
                    setOnClickListener { dlg.dismiss(); refresh() }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }
        rebuild()
        dlg.setContentView(scroll)
        dlg.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(-1, (resources.displayMetrics.heightPixels * 0.92).toInt())
            setGravity(Gravity.BOTTOM)
        }
        dlg.show()
    }

    private fun showMore(list: List<AppUsage>?, monthWifi: Long, avgDailyWifi: Long,
                         thisMonthNet: Long, lastMonthNet: Long, todayAll: Long) {
        fun row(iconKind: Int, title: String, sub: String, key: String,
                action: (() -> Unit)?): LinearLayout {
            val open = expandedMore == key
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, d(13), 0, d(13)); isClickable = true
                setOnClickListener {
                    if (action != null) action()
                    else { expandedMore = if (open) null else key; refresh() }
                }
                addView(FrameLayout(this@MainActivity).apply {
                    background = Ui.rounded(Ui.track, 13f)
                    addView(LineIconView(this@MainActivity).apply {
                        kind = iconKind; tint = Ui.acc2
                    }, FrameLayout.LayoutParams(d(22), d(22), Gravity.CENTER))
                }, LinearLayout.LayoutParams(d(40), d(40)))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(d(11), 0, 0, 0)
                    addView(tv(title, 14f, Ui.text, true))
                    addView(tv(sub, 12f, Ui.muted))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(tv(if (action != null) "‹" else if (open) "⌃" else "⌄",
                    18f, Ui.muted, true))
            }
        }
        val box = cardBox()
        box.addView(tv("المزيد", 15f, Ui.text, true).apply { setPadding(0, 0, 0, d(2)) })
        box.addView(row(1, "البرامج والتحكم فيها",
            "منع وحد يومي وسرعة وجدولة لكل برنامج", "apps") {
            tab = 1; buildNav(); refresh() })
        box.addView(divider())
        box.addView(row(6, "العائلة وتفعيل الأجهزة",
            "كود العائلة، تفعيل جهاز أو أكتر، والتحكم عن بعد", "family") {
            tab = 3; buildNav(); refresh() })
        box.addView(divider())
        box.addView(row(7, "الحماية والتحديث",
            "PIN وحماية الحذف وإثبات التحكم والتحديث", "protect") {
            tab = 2; buildNav(); refresh() })
        box.addView(divider())
        box.addView(row(0, "مساعد التوفير الذكي",
            "توقع الباقة واقتراحات التوفير والبروفايلات", "smart", null))
        box.addView(divider())
        box.addView(row(5, "نسخة احتياطية للإعدادات",
            "حدود كل جهاز وإعدادات الراوتر ترجع بضغطة", "backup", null))
        content.addView(box)
        when (expandedMore) {
            "smart" -> if (list != null)
                showSmartCard(list, monthWifi, avgDailyWifi, thisMonthNet, lastMonthNet, todayAll)
                else content.addView(emptyCard("غير متاح",
                    "فعّل إذن استخدام البرامج عشان المساعد يشتغل على أرقام حقيقية"))
            "backup" -> content.addView(cardBox().apply {
                addView(tv("احفظ إعداداتك أو استرجعها لو غيرت تليفونك. " +
                    "كود العائلة والـPIN ما بيتنسخوش.", 13f, Ui.muted)
                    .apply { setPadding(0, 0, 0, d(10)) })
                addView(primaryBtn("حفظ / استرجاع الإعدادات") { settingsDialog() })
            })
        }
    }

    // ---------- smart v7: forecast, suggestions, profiles ----------
    private fun showSmartCard(list: List<AppUsage>, monthWifi: Long, avgDailyWifi: Long,
                              thisMonthNet: Long = 0, lastMonthNet: Long = 0, todayAll: Long = 0) {
        val box = cardBox().apply { (layoutParams as LinearLayout.LayoutParams).topMargin = d(10) }
        box.addView(tv("مساعد التوفير الذكي", 15f, Ui.text, true))
        // quota forecast
        val quota = Prefs.quotaGb(this)
        if (quota <= 0) {
            box.addView(tv("باقتك المقترحة: 200 GB على 3 تليفونات لمدة 30 يوم — يعني حوالي 66 GB شهريًا و2.2 GB يوميًا لكل تليفون. فعّلها وأنا أتوقع هتخلص امتى وأحذرك قبلها.",
                15f, Ui.muted).apply { setPadding(0, d(5), 0, d(8)) })
            box.addView(primaryBtn("استخدم باقة 200 GB وحصة التليفون (66GB/شهر • 2.2GB/يوم)") {
                guard {
                    Prefs.setQuotaGb(this, Smart.SUGGESTED_QUOTA_GB)
                    Prefs.setDeviceMonthlyGb(this, Smart.DEVICE_MONTHLY_GB)
                    Prefs.setDeviceDailyMb(this, Smart.DEVICE_DAILY_MB)
                    Toast.makeText(this, "اتضبطت: باقة 200GB وحصة التليفون 66GB شهريًا و2.2GB يوميًا مع تنبيهات 80% و100%",
                        Toast.LENGTH_LONG).show(); refresh()
                }
            })
            box.addView(btn().apply {
                text = "اختيار حجم باقة تاني (من 10 GB)"; textSize = 15f; isAllCaps = false
                setSingleLine(false); maxLines = 2; minHeight = d(50)
                setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 28f)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
                setOnClickListener { guard { quotaDialog() } }
            })
        } else {
            val cal = java.util.Calendar.getInstance()
            val daysLeft = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH) -
                cal.get(java.util.Calendar.DAY_OF_MONTH)
            val f = Smart.forecast(quota, monthWifi, avgDailyWifi, daysLeft)
            if (f == null) box.addView(tv("غير متاح", 15f, Ui.muted))
            else {
                val icon = when (f.level) { 0 -> "✅"; 1 -> "⚠️"; 2 -> "🔴"; else -> "⛔" }
                val eta = when {
                    f.level == 3 -> "الباقة خلصت حسابيًا"
                    f.daysUntilEmpty == Int.MAX_VALUE -> "بمعدلك الحالي مش هتخلص الشهر ده"
                    f.daysUntilEmpty > daysLeft -> "هتكفي لآخر الشهر بمعدلك الحالي"
                    else -> "هتخلص بعد حوالي ${f.daysUntilEmpty} يوم بمعدلك الحالي"
                }
                box.addView(tv("$icon  الباقة: ${UsageRepo.fmt(f.usedBytes)} من $quota GB الشهر ده\n" +
                    "متوسط اليوم (واي فاي): ${UsageRepo.fmt(f.avgDailyBytes)}  •  " +
                    "المتوقع آخر الشهر: ${UsageRepo.fmt(f.projectedBytes)}\n$eta " +
                    "(فاضل $daysLeft يوم في الشهر)",
                    15f, if (f.level >= 2) Ui.danger else Ui.muted)
                    .apply { setPadding(0, d(5), 0, d(6)) })
                box.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 1000
                    progress = (f.usedBytes * 1000 / f.quotaBytes.coerceAtLeast(1))
                        .coerceAtMost(1000).toInt()
                    progressDrawable?.setTint(if (f.level >= 2) Ui.danger else Ui.teal)
                }, LinearLayout.LayoutParams(-1, d(11)).apply { bottomMargin = d(8) })
                box.addView(btn().apply {
                    text = "تغيير حجم الباقة"; textSize = 14f; isAllCaps = false
                    setSingleLine(false); maxLines = 2; minHeight = d(48)
                    setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 24f)
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                    setOnClickListener { guard { quotaDialog() } }
                })
            }
        }
        // per-phone budget (200GB / 3 phones / 30 days defaults)
        val dailyMb = Prefs.deviceDailyMb(this); val monthlyGb = Prefs.deviceMonthlyGb(this)
        box.addView(tv("حصة التليفون ده", 15f, Ui.teal, true).apply { setPadding(0, d(12), 0, d(4)) })
        if (dailyMb <= 0 && monthlyGb <= 0) {
            box.addView(tv("الهدف: 200GB على 3 تليفونات تكفي 30 يوم = حوالي 66GB شهريًا و2.2GB يوميًا لكل تليفون، مع تنبيه فوري عند 80% و100%.",
                15f, Ui.muted))
            box.addView(btn().apply {
                text = "تفعيل حصة 66GB شهريًا و2.2GB يوميًا"; textSize = 15f; isAllCaps = false
                setSingleLine(false); maxLines = 2; minHeight = d(50)
                setTextColor(Ui.bg); background = Ui.rounded(Ui.amber, 28f); typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
                setOnClickListener { guard {
                    Prefs.setDeviceMonthlyGb(this@MainActivity, Smart.DEVICE_MONTHLY_GB)
                    Prefs.setDeviceDailyMb(this@MainActivity, Smart.DEVICE_DAILY_MB); refresh() } }
            })
        } else {
            box.addView(tv("النهارده: ${UsageRepo.fmt(todayAll)} من ${dailyMb} MB" +
                (if (dailyMb > 0) " (${todayAll * 100 / (dailyMb * 1_000_000L)}%)" else "") +
                "\nالشهر ده (واي فاي): ${UsageRepo.fmt(monthWifi)} من $monthlyGb GB" +
                (if (monthlyGb > 0) " (${monthWifi * 100 / (monthlyGb * 1_000_000_000L)}%)" else "") +
                "\nتنبيه فوري عند 80% و100% والتحكم شغال.",
                15f, Ui.muted))
            if (dailyMb > 0) box.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000; progress = (todayAll * 1000 / (dailyMb * 1_000_000L)).coerceAtMost(1000).toInt()
                progressDrawable?.setTint(if (todayAll >= dailyMb * 800_000L) Ui.danger else Ui.teal)
            }, LinearLayout.LayoutParams(-1, d(11)).apply { topMargin = d(6) })
        }
        // month vs last month (same elapsed period, selected network)
        val cmp = Smart.monthCompare(thisMonthNet, lastMonthNet)
        box.addView(tv("مقارنة الشهر بالشهر اللي فات (${netLabel()})", 15f, Ui.teal, true)
            .apply { setPadding(0, d(12), 0, d(4)) })
        box.addView(tv("الشهر ده لحد دلوقتي: ${UsageRepo.fmt(cmp.thisBytes)}\n" +
            "نفس الفترة الشهر اللي فات: " +
            (if (cmp.lastBytes > 0) UsageRepo.fmt(cmp.lastBytes) else "غير متاح") +
            (cmp.diffPct?.let { pct ->
                "\n" + if (pct > 0) "🔺 زايد $pct% (${UsageRepo.fmt(cmp.diffBytes)} أكتر)"
                else if (pct < 0) "🔻 ناقص ${-pct}% (${UsageRepo.fmt(-cmp.diffBytes)} أقل) — أحسنت"
                else "نفس الاستهلاك تقريبًا" } ?: ""),
            15f, Ui.muted))
        // kids preset
        box.addView(btn().apply {
            text = "🧒 وضع أطفال بحدود جاهزة لأعلى 5 برامج"; textSize = 15f; isAllCaps = false
            setSingleLine(false); maxLines = 2; minHeight = d(52)
            setTextColor(Ui.bg); background = Ui.rounded(Ui.amber, 28f); typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(10) }
            setOnClickListener { guard { applyKidsPreset(list) } }
        })
        box.addView(tv("بيحط حد يومي ${Smart.kidsLimitMb(Prefs.quotaGb(this))} MB وسرعة 512 kbps وقفل 21–7 لأعلى 5 برامج، وبروفايل أطفال. تقدر تعدّل أي برنامج بعدها.",
            14f, Ui.muted).apply { setPadding(0, d(4), 0, 0) })
        // suggestions
        val days = when (period) { 0 -> 1; 1 -> 7; else -> 30 }
        val sugg = Smart.suggestions(list, days, Prefs.quotaGb(this)).filter { s ->
            val sch = if (s.pkg.isEmpty()) intArrayOf(-1, -1) else Prefs.schedule(this, s.pkg)
            !Smart.isApplied(s,
                if (s.pkg.isEmpty()) 0 else Prefs.speedKbps(this, s.pkg),
                if (s.pkg.isEmpty()) 0 else Prefs.dailyLimitMb(this, s.pkg),
                sch.getOrElse(0) { -1 }, sch.getOrElse(1) { -1 },
                Prefs.autoSaver(this))
        }
        if (sugg.isNotEmpty()) {
            box.addView(tv("اقتراحات توفير بناء على استهلاكك", 15f, Ui.amber, true)
                .apply { setPadding(0, d(12), 0, d(4)) })
            sugg.forEach { s ->
                box.addView(tv("💡 ${s.title}", 15f, Ui.text, true).apply { setPadding(0, d(6), 0, 0) })
                box.addView(tv(s.detail, 14f, Ui.muted))
                box.addView(btn().apply {
                    text = "تطبيق الاقتراح"; textSize = 14f; isAllCaps = false
                    setSingleLine(false); maxLines = 2; minHeight = d(48)
                    setTextColor(Ui.bg); background = Ui.rounded(Ui.amber, 24f)
                    typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(4) }
                    setOnClickListener { guard { applySuggestion(s) } }
                })
            }
        }
        // profiles
        box.addView(tv("البروفايل الحالي: ${Smart.profile(Prefs.profile(this)).name}",
            17f, Ui.teal, true).apply { setPadding(0, d(12), 0, d(4)) })
        val prow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        Smart.profiles.chunked(2).forEach { chunk ->
          val prowRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, d(3), 0, d(3)) }
          chunk.forEach { p ->
            prowRow.addView(chip(p.name, Prefs.profile(this) == p.id) {
                guard {
                    Prefs.setProfile(this, p.id)
                    Toast.makeText(this, "${p.name}: ${p.desc}", Toast.LENGTH_LONG).show()
                    WidgetProvider.updateAll(this); refresh()
                }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = d(5) })
          }
          prow.addView(prowRow)
        }
        box.addView(prow)
        box.addView(tv(Smart.profile(Prefs.profile(this)).desc +
            " — البروفايل بيتنفذ على البرامج المتحكم فيها والتحكم شغال.",
            14f, Ui.muted).apply { setPadding(0, d(5), 0, 0) })
        content.addView(box)
    }

    private fun applySuggestion(s: Smart.Suggestion) {
        when (s.action) {
            "speed" -> Prefs.setSpeedKbps(this, s.pkg, s.value.toInt())
            "limit" -> Prefs.setDailyLimitMb(this, s.pkg, s.value)
            "schedule" -> Prefs.setSchedule(this, s.pkg, 22, 7)
            "auto" -> Prefs.setAutoSaver(this, true)
        }
        val note = if (SaverVpnService.running) "الاقتراح اتشال من القائمة لأنه بقى مطبق."
            else "الاقتراح اتشال من القائمة — شغّل التحكم عشان يتنفذ فعليًا."
        Toast.makeText(this, "✅ اتطبق: ${s.title}", Toast.LENGTH_LONG).show()
        NotifCenter.post(this, NotifCenter.CAT_CONTROL, "✅ اتطبق اقتراح توفير",
            "${s.title}. $note")
        restartIfRunning(); refresh()
    }

    private fun applyKidsPreset(list: List<AppUsage>) {
        val lim = Smart.kidsLimitMb(Prefs.quotaGb(this))
        list.take(5).forEach { app ->
            Prefs.setDailyLimitMb(this, app.pkg, lim)
            Prefs.setSpeedKbps(this, app.pkg, 512)
            Prefs.setSchedule(this, app.pkg, 21, 7)
        }
        Prefs.setProfile(this, "kids")
        Toast.makeText(this, "وضع الأطفال اتطبق على أعلى ${minOf(5, list.size)} برامج: حد $lim MB يوميًا وسرعة 512 وقفل 21–7" +
            if (SaverVpnService.running) "" else " — شغّل التحكم عشان يتنفذ", Toast.LENGTH_LONG).show()
        WidgetProvider.updateAll(this); restartIfRunning(); refresh()
    }

    private fun quotaDialog() {
        val values = longArrayOf(0, 10, 15, 20, 25, 30, 40, 50, 60, 70, 80, 90, 100,
            120, 140, 160, 180, 200, 225, 250, 300, 400, 500, 600, 1000)
        val options = values.map { v -> when (v) {
            0L -> "بدون باقة (إيقاف التوقع)"
            200L -> "200 GB ⭐ باقتك المقترحة (3 تليفونات × 66GB)"
            1000L -> "1 TB"
            else -> "$v GB" } }.toTypedArray()
        AlertDialog.Builder(this).setTitle("حجم باقة الواي فاي الشهرية")
            .setItems(options) { _, i ->
                Prefs.setQuotaGb(this, values[i]); refresh()
            }.show()
    }

    private fun statCard(title: String, value: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = Ui.rounded(Ui.card)
        setPadding(d(11), d(10), d(11), d(10)); gravity = Gravity.CENTER
        addView(tv(value, 24f, Ui.text, true).apply { gravity = Gravity.CENTER })
        addView(tv(title, 12f, Ui.muted).apply { gravity = Gravity.CENTER; maxLines = 2 })
    }

    private fun emptyCard(title: String, sub: String) = cardBox().apply {
        gravity = Gravity.CENTER
        addView(tv("📭", 44f).apply { gravity = Gravity.CENTER })
        addView(tv(title, 20f, Ui.text, true).apply { gravity = Gravity.CENTER; setPadding(0, d(5), 0, d(2)) })
        addView(tv(sub, 15f, Ui.muted).apply { gravity = Gravity.CENTER })
    }

    private fun showApps(list: List<AppUsage>?) {
        content.addView(tv("البرامج والتحكم فيها", 15f, Ui.text, true)
            .apply { setPadding(d(2), d(2), d(2), d(10)) })
        content.addView(segRow(listOf("اليوم" to (period == 0), "الأسبوع" to (period == 1),
            "الشهر" to (period == 2))) { period = it; refresh() })
        content.addView(segRow(listOf("واي فاي" to wifi, "داتا" to !wifi)) {
            wifi = it == 0; refresh() })
        if (list.isNullOrEmpty()) { content.addView(emptyCard("غير متاح", "مفيش استهلاك مسجل في الفترة دي على ${netLabel()}")); return }
        val total = list.sumOf { it.bytes }.coerceAtLeast(1)
        list.take(80).forEach { content.addView(appCard(it, total, full = true)) }
    }

    private fun appCard(app: AppUsage, total: Long, full: Boolean = false): LinearLayout {
        val box = cardBox()
        val blocked = Prefs.blocked(this).contains(app.pkg)
        val limit = Prefs.dailyLimitMb(this, app.pkg)
        val speed = Prefs.speedKbps(this, app.pkg)
        val sch = Prefs.schedule(this, app.pkg)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        try {
            head.addView(ImageView(this).apply { setImageDrawable(packageManager.getApplicationIcon(app.pkg)) },
                LinearLayout.LayoutParams(d(44), d(44)))
        } catch (e: Exception) {}
        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(d(10), 0, 0, 0) }
        mid.addView(tv(app.label, 17f, Ui.text, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        val pct = app.bytes * 100 / total
        mid.addView(tv("${UsageRepo.fmt(app.bytes)}  •  $pct% من الإجمالي" +
            if (app.backgroundBytes > 0) "  •  خلفية ${UsageRepo.fmt(app.backgroundBytes)}" else "",
            14f, Ui.muted))
        val badges = buildString {
            if (blocked) append("🚫 ممنوع   ")
            if (limit > 0) append("⏱ حد $limit MB   ")
            if (speed > 0) append("🐢 $speed kbps   ")
            if (sch[0] >= 0) append("🌙 ${sch[0]}:00–${sch[1]}:00")
        }
        if (badges.isNotEmpty()) mid.addView(tv(badges, 14f, Ui.amber))
        head.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(tv(if (expandedApp == app.pkg) "⌃" else "⌄", 18f, Ui.muted, true))
        head.isClickable = true
        head.setOnClickListener { expandedApp = if (expandedApp == app.pkg) null else app.pkg; refresh() }
        box.addView(head)
        if (expandedApp != app.pkg) return box
        box.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progress = (app.bytes * 1000 / total).toInt()
            progressDrawable?.setTint(Ui.teal)
        }, LinearLayout.LayoutParams(-1, d(11)).apply { topMargin = d(8) })
        if (full) {
            fun small(label: String, danger: Boolean = false, action: () -> Unit) = btn().apply {
                text = label; textSize = 14f; isAllCaps = false
                setSingleLine(false); maxLines = 2; minHeight = d(48)
                setPadding(d(4), d(6), d(4), d(6)); includeFontPadding = true
                setTextColor(if (danger) Ui.danger else Ui.teal)
                background = Ui.rounded(Ui.card2, 24f)
                setOnClickListener { guard(action) }
            }
            val actions = listOf(
                small(if (blocked) "سماح" else "منع", !blocked) {
                    Prefs.setBlocked(this, app.pkg, !blocked); restartIfRunning(); refresh()
                },
                small("حد يومي") { limitDialog(app) },
                small("سرعة") { speedDialog(app) },
                small("جدولة") { scheduleDialog(app) })
            // 4 squeezed buttons clip Arabic labels on Huawei/large fonts:
            // use a 2x2 grid when narrow or font is enlarged.
            val perRow = if (compact || largeFont || widthDp < 430) 2 else 4
            actions.chunked(perRow).forEach { chunk ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; setPadding(0, d(8), 0, 0)
                }
                chunk.forEachIndexed { i, b ->
                    row.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (i < chunk.lastIndex) marginEnd = d(6)
                    })
                }
                box.addView(row)
            }
        }
        return box
    }


    // ---------- notifications center v14 ----------
    private fun showNotifications() {
        val all = NotifCenter.all(this)
        val unread = NotifCenter.unreadCount(all)
        val head = cardBox()
        val hrow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        hrow.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(tv("إشعارات الشبكة", 15f, Ui.text, true))
            addView(tv(if (unread > 0) "عندك $unread جديد من ${all.size}"
                else if (all.isEmpty()) "لسه مفيش إشعارات" else "كلها اتقرت ✅",
                12.5f, Ui.muted))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (all.isNotEmpty()) {
            hrow.addView(chip("✔ الكل مقروء", false) {
                NotifCenter.markAllRead(this); buildNav(); refresh()
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = d(5) })
            hrow.addView(chip("مسح الكل", false) {
                AlertDialog.Builder(this).setTitle("مسح كل الإشعارات؟")
                    .setMessage("هيتمسح سجل الإشعارات من التطبيق بس.")
                    .setPositiveButton("امسح") { _, _ ->
                        NotifCenter.clear(this); buildNav(); refresh() }
                    .setNegativeButton("إلغاء", null).show()
            }, LinearLayout.LayoutParams(-2, -2))
        }
        head.addView(hrow)
        content.addView(head)
        val cats = listOf<Pair<String, String?>>("الكل" to null,
            "حدود" to NotifCenter.CAT_LIMIT, "تحديث" to NotifCenter.CAT_UPDATE,
            "تحكم" to NotifCenter.CAT_CONTROL, "عائلة" to NotifCenter.CAT_FAMILY)
        val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        cats.forEach { (label, cat) ->
            val n = if (cat == null) all.size else all.count { it.cat == cat }
            filters.addView(chip("$label $n", notifFilter == cat) {
                notifFilter = cat; refresh() },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = d(4) })
        }
        content.addView(filters.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(12) } })
        val list = NotifCenter.filterCat(all, notifFilter)
        if (list.isEmpty()) {
            content.addView(emptyCard("🔔  مفيش إشعارات هنا",
                if (notifFilter == null)
                    "تنبيهات الحدود والتحديث والتحكم والعائلة هتظهر هنا أول ما تحصل"
                else "مفيش إشعارات في القسم ده لسه"))
            return
        }
        val now = System.currentTimeMillis()
        val dayStart = UsageRepo.startOfDay()
        val groups = listOf("النهارده" to list.filter { it.ts >= dayStart },
            "امبارح" to list.filter { it.ts in (dayStart - 86_400_000L) until dayStart },
            "أقدم" to list.filter { it.ts < dayStart - 86_400_000L })
        val catColor = mapOf(NotifCenter.CAT_LIMIT to Ui.amber,
            NotifCenter.CAT_UPDATE to Ui.acc, NotifCenter.CAT_CONTROL to Ui.green,
            NotifCenter.CAT_FAMILY to Ui.acc2)
        for ((gLabel, items) in groups) {
            if (items.isEmpty()) continue
            content.addView(tv(gLabel, 13f, Ui.muted, true)
                .apply { setPadding(d(2), d(4), 0, d(8)) })
            val box = cardBox()
            items.forEachIndexed { i, e ->
                if (i > 0) box.addView(divider())
                val rowL = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, d(11), 0, d(11)); isClickable = true
                    setOnClickListener {
                        if (!e.read) { NotifCenter.markRead(this@MainActivity, e.id)
                            buildNav(); refresh() }
                    }
                }
                rowL.addView(tv(NotifCenter.catIcon(e.cat), 16f).apply {
                    gravity = Gravity.CENTER
                    background = Ui.rounded(Ui.track, 999f)
                }, LinearLayout.LayoutParams(d(38), d(38)))
                rowL.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(d(10), 0, d(6), 0)
                    addView(tv(e.title, 14f, if (e.read) Ui.muted else Ui.text, !e.read))
                    if (e.body.isNotEmpty())
                        addView(tv(e.body, 12.5f, Ui.muted).apply { maxLines = 2 })
                    addView(tv("${NotifCenter.catLabel(e.cat)} • " +
                        NotifCenter.timeLabel(e.ts, now) +
                        if (e.read) "" else " • جديد", 11.5f,
                        catColor[e.cat] ?: Ui.muted))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (!e.read) rowL.addView(View(this).apply {
                    background = Ui.rounded(Ui.acc, 999f)
                }, LinearLayout.LayoutParams(d(8), d(8)).apply { marginEnd = d(6) })
                rowL.addView(btn().apply {
                    text = "✕"; textSize = 14f; setTextColor(Ui.muted); background = null
                    setOnClickListener {
                        NotifCenter.remove(this@MainActivity, e.id); buildNav(); refresh() }
                }, LinearLayout.LayoutParams(d(36), d(36)))
                box.addView(rowL)
            }
            content.addView(box)
        }
    }

    private fun showProtect() {
        showUpdateCard()
        val box = cardBox()
        box.addView(tv("الحماية والتحكم", 15f, Ui.text, true))
        box.addView(tv("التحكم: " + (if (SaverVpnService.running) "شغال ✅" else "واقف") +
            "  •  برامج متحكم فيها: ${Prefs.controlled(this).size}\n" +
            "PIN: " + (if (Prefs.hasPin(this)) "مفعّل 🔒" else "مش مفعّل") +
            "  •  التوفير التلقائي: " + (if (Prefs.autoSaver(this)) "شغال" else "واقف"),
            16f, Ui.muted).apply { setPadding(0, d(6), 0, d(10)) })
        box.addView(primaryBtn(if (SaverVpnService.running) "إيقاف التحكم" else "تشغيل التحكم") { toggleVpn() })
        // Last start failure, named, with the next step — never silent.
        val lastErr = Prefs.lastControlError(this)
        if (!SaverVpnService.running && lastErr.isNotEmpty()) {
            val code = lastErr.substringBefore("|")
            val detail = lastErr.substringAfter("|", "")
            box.addView(tv("❌ ${ControlDiag.describe(code, detail)}\n👉 ${ControlDiag.advice(code)}",
                15f, Ui.danger).apply { setPadding(0, d(10), 0, 0) })
        }
        box.addView(tv("⏱ الحد اليومي: ${ControlDiag.LIMIT_EXPLANATION}",
            14f, Ui.muted).apply { setPadding(0, d(10), 0, 0) })
        content.addView(box)
        listOf(
            "📊  تقرير الاستهلاك" to { reportDialog() },
            "⚙️  إعدادات الحماية وPIN" to { settingsDialog() },
            (if (adminActive()) "🛡  حماية حذف التطبيق مفعّلة ✅" else "🛡  تفعيل حماية حذف التطبيق") to {
                if (adminActive()) Toast.makeText(this,
                    "الحماية مفعّلة: الحذف محتاج إلغاء مسؤول الجهاز من الإعدادات الأول",
                    Toast.LENGTH_LONG).show()
                else try {
                    startActivity(Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                        putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                            android.content.ComponentName(this@MainActivity, AdminReceiver::class.java))
                        putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "حماية تطبيق ترشيد النت من الحذف بالغلط أو من غير إذن صاحب التليفون")
                    })
                } catch (e: Exception) {
                    Toast.makeText(this, "مش قادر أفتح إعدادات مسؤول الجهاز على التليفون ده", Toast.LENGTH_LONG).show()
                }
            },
            "🔁  إعداد VPN دائمًا (Always-on)" to {
                AlertDialog.Builder(this).setTitle("VPN دائمًا")
                    .setMessage("من إعدادات VPN اختر «ترشيد النت» وفعّل «VPN دائمًا» و«حظر الاتصالات بدون VPN» لو موجودة، عشان التحكم يرجع لوحده وما يتقفلش بالغلط. أندرويد ما يسمحش للتطبيق يفعّلها بنفسه.")
                    .setPositiveButton("فتح إعدادات VPN") { _, _ ->
                        try { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) } catch (e: Exception) { }
                    }.setNegativeButton("إلغاء", null).show()
            }
        ).forEach { (label, action) ->
            content.addView(btn().apply {
                text = label; textSize = 16f; isAllCaps = false; gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setSingleLine(false); maxLines = 2; minHeight = d(56)
                setTextColor(Ui.text); background = Ui.rounded(Ui.card, 18f); setPadding(d(14), 0, d(14), 0)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(8) }
                setOnClickListener { action() }
            })
        }
        showProof()
    }


    /** Family app first run: name + family code, then wait for the
     *  owner's activation. Remote control + encrypted cloud sync are
     *  on by joining (that is what this app is for). */
    private fun showFamilyJoin() {
        buildChips(); buildNav()
        val box = cardBox()
        box.addView(tv("أهلاً بيك في شبكتي العائلة", 19f, Ui.text, true))
        box.addView(tv("اكتب اسم التليفون وكود العائلة اللي مع صاحب البيت، وبعدها استنى تفعيله من تليفونه. هتشوف استهلاكك والمتبقي ليك بس.",
            14f, Ui.muted).apply { setPadding(0, d(6), 0, d(10)) })
        val nameIn = et().apply { hint = "اسم التليفون (مثال: تليفون ماما)"
            setText(Prefs.deviceName(this@MainActivity)); setTextColor(Ui.text) }
        val codeIn = et().apply { hint = "كود العائلة (مثال: ABCD-EFGH-JKLM)"; setTextColor(Ui.text) }
        box.addView(nameIn); box.addView(codeIn)
        box.addView(primaryBtn("انضمام للعائلة") {
            val code = codeIn.text.toString().trim().uppercase()
            if (!Family.validCode(code)) {
                Toast.makeText(this, "الكود قصير أو غلط", Toast.LENGTH_LONG).show(); return@primaryBtn
            }
            val n = nameIn.text.toString().trim()
            if (n.isNotEmpty()) Prefs.setDeviceName(this, n)
            Prefs.setFamilyCode(this, code); Prefs.setFamilyEnabled(this, true)
            Prefs.setCloudEnabled(this, true); Prefs.setRemoteControl(this, true)
            Prefs.setFamilyOwner(this, false); Prefs.setSelfActivated(this, false)
            Prefs.setFamilyHidden(this, true)
            startFamilySync()
            Toast.makeText(this, "انضميت ✅ استنى تفعيل صاحب العائلة من تليفونه",
                Toast.LENGTH_LONG).show()
            refresh()
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(10) } })
        content.addView(box)
        familySetupCard()
    }

    /** One-time setup on a family phone: usage permission, VPN consent,
     *  delete protection. Honest about Android limits. */
    private fun familySetupCard() {
        val box = cardBox()
        box.addView(tv("إعداد التليفون مرة واحدة", 15f, Ui.text, true))
        box.addView(tv("الحماية: ${if (SaverVpnService.running) "شغالة ✅" else "واقفة"} • " +
            "إذن الاستهلاك: ${if (UsageRepo.hasPermission(this)) "مفعّل ✅" else "مش مفعّل"} • " +
            "حماية الحذف: ${if (adminActive()) "مفعّلة ✅" else "مش مفعّلة"}",
            13.5f, Ui.muted).apply { setPadding(0, d(5), 0, d(8)) })
        if (!UsageRepo.hasPermission(this)) box.addView(primaryBtn("تفعيل إذن بيانات الاستخدام") {
            try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            catch (e: Exception) { Toast.makeText(this,
                "مش قادر أفتح الإعدادات على التليفون ده", Toast.LENGTH_LONG).show() }
        })
        if (!SaverVpnService.running) box.addView(btn().apply {
            text = "تشغيل الحماية (موافقة VPN مرة واحدة)"; textSize = 14f; minHeight = d(48)
            setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 14f); typeface = Ui.fontBold
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(8) }
            setOnClickListener { toggleVpn() } })
        if (!adminActive()) box.addView(btn().apply {
            text = "تفعيل حماية حذف التطبيق"; textSize = 14f; minHeight = d(48)
            setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 14f); typeface = Ui.fontBold
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(8) }
            setOnClickListener { guard {
                try {
                    startActivity(Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                        putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                            android.content.ComponentName(this@MainActivity, AdminReceiver::class.java))
                        putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "حماية شبكتي العائلة من الحذف بالغلط")
                    })
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity,
                        "مش قادر أفتح إعدادات مسؤول الجهاز على التليفون ده", Toast.LENGTH_LONG).show()
                } } } })
        box.addView(tv("حماية الحذف بتمنع الحذف لحد ما مسؤول الجهاز يتلغي من إعدادات التليفون، وأندرويد ما يسمحش بمنع مطلق من غير إعداد خاص. رقم PIN بيحمي إعدادات التطبيق من جوه.",
            12.5f, Ui.muted).apply { setPadding(0, d(8), 0, 0) })
        content.addView(box)
    }

    /** Hidden/simplified mode for parents' phones: no dashboard, no
     *  controls — just today's usage and protection state. Exit = PIN. */
    private fun showHiddenFamily() {
        buildChips(); buildNav()
        content.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER; setPadding(d(6), d(10), d(6), d(2))
            addView(tv("أهلاً بيك", 21f, Ui.text, true).apply { gravity = Gravity.CENTER })
            addView(tv("ده استهلاكك النهاردة من نت البيت", 13.5f, Ui.muted)
                .apply { gravity = Gravity.CENTER; setPadding(0, d(4), 0, 0) }) })
        val ringCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(13) } }
        val ringBox = FrameLayout(this)
        val ring = RingView(this).apply { strokeDp = 15f
            ringColor = Ui.acc; trackColor = Ui.track }
        ringBox.addView(ring, FrameLayout.LayoutParams(d(196), d(196)))
        val ringTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER }
        val bigTv = tv("…", 37f, Ui.text, true).apply { gravity = Gravity.CENTER; includeFontPadding = false }
        val lblTv = tv("جاري القراءة", 12.5f, Ui.muted, true).apply { gravity = Gravity.CENTER }
        val remTv = tv("", 13f, Ui.acc, true).apply { gravity = Gravity.CENTER }
        ringTxt.addView(bigTv); ringTxt.addView(lblTv); ringTxt.addView(remTv)
        ringBox.addView(ringTxt, FrameLayout.LayoutParams(d(196), d(196)))
        ringCard.addView(ringBox)
        content.addView(ringCard)
        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(13) } }
        fun statBox(v: String, l: String) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = Ui.rounded(Ui.card, 18f); setPadding(d(14), d(14), d(14), d(14))
            addView(tv(v, 20f, Ui.text, true).apply { gravity = Gravity.CENTER })
            addView(tv(l, 12f, Ui.muted, true).apply { gravity = Gravity.CENTER }) }
        if (familyApp && !Prefs.selfActivated(this)) {
            val wait = cardBox()
            wait.addView(tv("⏳ مستني التفعيل", 15f, Ui.amber, true))
            wait.addView(tv("التليفون انضم للعائلة، وصاحب العائلة لسه ما فعّلوش من تليفونه. أول ما يفعّله هتوصلك رسالة هنا والحماية هتشتغل بحدوده.",
                13.5f, Ui.muted).apply { setPadding(0, d(5), 0, 0) })
            content.addView(wait)
        }
        val ws = Prefs.allowedStart(this); val we = Prefs.allowedEnd(this)
        stats.addView(statBox(if (ws >= 0) "$ws:00–$we:00" else "طول اليوم", "وقت النت المسموح النهاردة"),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = d(11) })
        stats.addView(statBox(if (SaverVpnService.running) "شغالة" else "واقفة", "حالة الحماية"),
            LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(stats)
        if (familyApp) {
            val remMin = Family.remainingMinutes(Prefs.allowedHours(this),
                Prefs.bonusMinToday(this), (Prefs.netSecToday(this) / 60).toInt())
            val speed = Prefs.deviceSpeedKbps(this)
            val info = cardBox()
            info.addView(tv("المتبقي ليك النهارده", 15f, Ui.text, true))
            info.addView(tv("وقت النت: " + (if (remMin < 0) "من غير حد" else Family.fmtDuration(remMin)) +
                "\nالسرعة: " + (if (speed > 0) "$speed kbps" else "من غير حد") +
                "\nالتفعيل: " + (if (Prefs.selfActivated(this)) "مفعّل ✅" else "مستني تفعيل صاحب العائلة"),
                14f, Ui.muted).apply { setPadding(0, d(5), 0, 0) })
            content.addView(info)
            val offer = Prefs.updateOffer(this)
            val offerCode = offer[0].toIntOrNull() ?: 0
            if (offerCode > Updater.currentVersion(this).first) {
                val up = cardBox()
                up.addView(tv("فيه تحديث جديد: ${offer[1]}", 15f, Ui.amber, true))
                up.addView(primaryBtn("تنزيل وتحديث دلوقتي") { downloadAndInstall(offer) }
                    .apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(8) } })
                content.addView(up)
            }
            familySetupCard()
        }
        val appsBox = cardBox()
        appsBox.addView(tv("أنهي برنامج واكل النت عندي؟", 15f, Ui.text, true)
            .apply { setPadding(0, 0, 0, d(4)) })
        val appsHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        appsBox.addView(appsHolder)
        content.addView(appsBox)
        if (!familyApp) content.addView(btn().apply {
            text = "إعدادات (برقم PIN)"; textSize = 13f; minHeight = d(44)
            setTextColor(Ui.muted); background = Ui.rounded(Ui.card, 14f); typeface = Ui.fontBold
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            setOnClickListener { guard { hiddenUnlocked = true; buildChips(); buildNav(); refresh() } } })
        thread {
            val today = UsageRepo.startOfDay()
            val wifiList = UsageRepo.usage(this, true, today) ?: emptyList()
            val mine = wifiList.sumOf { it.bytes } +
                (UsageRepo.usage(this, false, today) ?: emptyList()).sumOf { it.bytes }
            val limMb = Prefs.deviceDailyMb(this)
            runOnUiThread { if (uiAlive()) {
                bigTv.text = UsageRepo.fmt(mine)
                if (limMb > 0) {
                    val lim = limMb * 1_000_000L
                    ring.pct = mine.toFloat() / lim; ring.invalidate()
                    lblTv.text = "من حدك اليومي ${UsageRepo.fmt(lim)}"
                    remTv.text = if (mine < lim) "فاضلك ${UsageRepo.fmt(lim - mine)} النهاردة"
                        else "عديت حدك اليومي"
                } else { ring.pct = 0f; ring.invalidate(); lblTv.text = "استهلاكك النهاردة" }
                val top = wifiList.take(5)
                val tot = wifiList.sumOf { it.bytes }.coerceAtLeast(1)
                if (top.isEmpty()) appsHolder.addView(tv("غير متاح", 13f, Ui.muted))
                else top.forEach { appsHolder.addView(appRow(it, tot)) }
            } }
        }
    }
    /** Horizontal comparison bar: filled fraction of the biggest device. */
    private fun barRow(frac: Float, color: Int): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, d(14)).apply { topMargin = d(4) }
        }
        val f = frac.coerceIn(0.02f, 1f)
        row.addView(android.view.View(this).apply { background = Ui.rounded(color, 8f) },
            LinearLayout.LayoutParams(0, -1, f))
        row.addView(android.view.View(this), LinearLayout.LayoutParams(0, -1, 1f - f))
        return row
    }
    // ---------- router (merged Zyxel control, v16) ----------
    private var routerDevices: List<LanDevice>? = null
    private var routerWifi: List<WifiNet>? = null
    private var routerWifiNote: String = ""
    private var routerStatus: String = ""
    private fun localIps(): Set<String> = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .mapNotNull { it.hostAddress }.toSet()
    } catch (e: Exception) { emptySet() }
    private fun showRouter() {
        val store = CredentialStore(this)
        val saved = store.load()
        val connected = routerDevices != null && !routerShowLogin
        val box = cardBox()
        box.addView(tv("راوتر البيت", 15f, Ui.text, true))
        if (connected) {
            // After login the credential fields disappear (Zizo).
            if (routerStatus.isNotEmpty())
                box.addView(tv(routerStatus, 13f, Ui.muted).apply { setPadding(0, d(6), 0, d(10)) })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(btn().apply {
                text = "🔄 تحديث القراءة"; textSize = 13f; minHeight = d(44)
                setTextColor(Color.WHITE); background = Ui.grad(13f); typeface = Ui.fontBold
                setOnClickListener { guard { reconnectRouter() } }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = d(6) })
            row.addView(btn().apply {
                text = "بيانات الدخول"; textSize = 13f; minHeight = d(44)
                setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 13f); typeface = Ui.fontBold
                setOnClickListener { routerShowLogin = true; refresh() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(row)
            content.addView(box)
            routerSections(store)
            return
        }
        box.addView(tv("سجّل دخول الراوتر مرة واحدة، وبياناتك محفوظة مشفرة على التليفون بس.",
            13f, Ui.muted).apply { setPadding(0, d(6), 0, d(8)) })
        val hostIn = et().apply { hint = "عنوان الراوتر (192.168.1.1)"
            setText(saved?.host ?: "192.168.1.1"); setTextColor(Ui.text) }
        val userIn = et().apply { hint = "اسم المستخدم"
            setText(saved?.username ?: "admin"); setTextColor(Ui.text) }
        val passIn = et().apply { hint = "كلمة سر الراوتر"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            if (saved != null) setText(saved.password); setTextColor(Ui.text) }
        box.addView(hostIn); box.addView(userIn); box.addView(passIn)
        if (routerStatus.isNotEmpty())
            box.addView(tv(routerStatus, 15f, Ui.amber).apply { setPadding(0, d(8), 0, 0) })
        box.addView(primaryBtn("اتصال وقراءة أجهزة الراوتر") {
            guard {
                val host = hostIn.text.toString().trim()
                val user = userIn.text.toString().trim()
                val pass = passIn.text.toString()
                routerStatus = "جاري الاتصال بالراوتر…"; refresh()
                thread {
                    try {
                        val client = RouterSession.acquire(host, user, pass)
                        val devices = client.readLanHosts()
                        val (wifiNets, wifiErrs) = try { client.readWifiNetworks() }
                            catch (e: Exception) { emptyList<WifiNet>() to
                                mapOf("wlan" to (e.message ?: "غير متاح")) }
                        routerWifi = wifiNets
                        routerWifiNote = if (wifiNets.isEmpty())
                            "شبكات الواي فاي: غير متاح — الراوتر ما رجّعش مدخل شبكة بحقل SSID " +
                            "(${wifiErrs.entries.joinToString { it.key + ": " + it.value }})"
                            else "" 
                        val card = try { client.readCardPageStatus() } catch (e: Exception) { null }
                        store.save(SavedCredentials(host, user, pass))
                        routerShowLogin = false
                        routerDevices = devices
                        routerStatus = "✅ اتصلت: ${devices.count { it.active == true }} جهاز متصل من ${devices.size}" +
                            (card?.let { "\nالخط: ${it.line.status ?: "غير متاح"} • مزامنة ${it.line.downstreamRate ?: "غير متاح"}↓ / ${it.line.upstreamRate ?: "غير متاح"}↑" } ?: "")
                    } catch (e: Exception) {
                        routerStatus = "❌ فشل الاتصال: ${e.message ?: "غير متاح"}"
                    }
                    runOnUiThread { if (uiAlive()) refresh() }
                }
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(8) } })
        content.addView(box)
        if (routerDevices != null || routerWifi != null) routerSections(store)
    }

    private fun reconnectRouter() {
        val creds = CredentialStore(this).load() ?: run { routerShowLogin = true; refresh(); return }
        routerStatus = "جاري الاتصال بالراوتر…"; refresh()
        thread {
            try {
                val client = RouterSession.acquire(creds.host, creds.username, creds.password)
                routerDevices = client.readLanHosts()
                val (nets, errs) = try { client.readWifiNetworks() }
                    catch (e: Exception) { emptyList<WifiNet>() to mapOf("wlan" to (e.message ?: "غير متاح")) }
                routerWifi = nets
                routerWifiNote = if (nets.isEmpty())
                    "شبكات الواي فاي: غير متاح — الراوتر ما رجّعش مدخل شبكة بحقل SSID " +
                    "(${errs.entries.joinToString { it.key + ": " + it.value }})" else ""
                val card = try { client.readCardPageStatus() } catch (e: Exception) { null }
                routerShowLogin = false
                routerStatus = "✅ متصل: ${routerDevices!!.count { it.active == true }} جهاز متصل من ${routerDevices!!.size}" +
                    (card?.let { "\nالخط: ${it.line.status ?: "غير متاح"} • مزامنة ${it.line.downstreamRate ?: "غير متاح"}↓ / ${it.line.upstreamRate ?: "غير متاح"}↑" } ?: "")
            } catch (e: Exception) { routerStatus = "❌ فشل الاتصال: ${e.message ?: "غير متاح"}" }
            runOnUiThread { if (uiAlive()) refresh() }
        }
    }

    /** Router sections exactly like the approved mockup (v21):
     *  one card, clean rows with dividers, small chips — no giant
     *  gradient button per network, no filler text. */
    private fun chipBtn(label: String, danger: Boolean = false,
                        action: () -> Unit) = btn().apply {
        text = label; textSize = 12.5f; minHeight = d(36)
        setPadding(d(13), d(8), d(13), d(8))
        setTextColor(if (danger) Ui.danger else Ui.teal)
        background = Ui.rounded(Ui.card2, 11f); typeface = Ui.fontBold
        setOnClickListener { guard { action() } }
    }
    private fun divider() = View(this).apply {
        setBackgroundColor(Ui.line)
        layoutParams = LinearLayout.LayoutParams(-1, d(1))
            .apply { topMargin = d(11); bottomMargin = d(11) }
    }
    private fun routerSections(store: CredentialStore) {
        // ---- Wi-Fi networks: one card, one row per network ----
        val wifiCard = cardBox()
        wifiCard.addView(tv("شبكات الواي فاي", 15f, Ui.text, true))
        if (routerWifi.isNullOrEmpty()) {
            wifiCard.addView(tv(routerWifiNote.ifEmpty { "غير متاح" },
                13f, Ui.muted).apply { setPadding(0, d(6), 0, 0) })
        } else {
            routerWifi!!.forEachIndexed { i, net ->
                if (i > 0) wifiCard.addView(divider())
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, d(4), 0, 0)
                }
                val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                titles.addView(tv(net.ssid, 15f, Ui.text, true))
                titles.addView(tv(
                    (if (net.guest) "شبكة ضيوف" else "الشبكة الرئيسية") +
                    when (net.enabled) { true -> " • شغالة"; false -> " • واقفة"; null -> "" },
                    12f, Ui.muted).apply { setPadding(0, d(2), 0, 0) })
                row.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
                if (net.enabled != null && net.enableField != null)
                    row.addView(chipBtn(if (net.enabled == true) "إيقاف" else "تشغيل") {
                        wifiToggle(net, net.enabled != true)
                    }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2)
                        .apply { marginEnd = d(6) } })
                if (net.passwordField != null)
                    row.addView(chipBtn("كلمة السر") { wifiPasswordDialog(net) })
                else
                    row.addView(tv("غير متاح", 12f, Ui.muted, true))
                wifiCard.addView(row)
            }
        }
        content.addView(wifiCard)
        // ---- Home devices: one card, name rows, tap to expand ----
        if (!routerDevices.isNullOrEmpty()) {
            val devCard = cardBox()
            devCard.addView(tv("أجهزة البيت", 15f, Ui.text, true))
            val mine = localIps()
            routerDevices!!.forEachIndexed { i, dev ->
                if (i > 0) devCard.addView(divider())
                val isMine = dev.ip != null && dev.ip in mine
                val key = dev.mac ?: dev.ip ?: dev.name ?: "?"
                val open = expandedRouterDev == key
                devCard.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    isClickable = true; setPadding(0, d(4), 0, 0)
                    setOnClickListener { expandedRouterDev = if (open) null else key; refresh() }
                    addView(tv(if (dev.active == true) "🟢" else "⚪", 12f))
                    addView(tv((dev.name ?: dev.hostName ?: "غير متاح") +
                        if (isMine) " (تليفونك)" else "", 15f, Ui.text, true)
                        .apply { setPadding(d(8), 0, 0, 0) },
                        LinearLayout.LayoutParams(0, -2, 1f))
                    if (dev.internetBlocked == true)
                        addView(tv("محجوب 🚫", 12f, Ui.danger, true)
                            .apply { setPadding(0, 0, d(8), 0) })
                    addView(tv(if (open) "⌃" else "⌄", 18f, Ui.muted, true))
                })
                if (open) {
                    devCard.addView(tv(
                        "IP: ${dev.ip ?: "غير متاح"} • ${dev.connectionType ?: "غير متاح"}" +
                        " • الإشارة: ${dev.signal ?: dev.rssi ?: "غير متاح"}",
                        12.5f, Ui.muted).apply { setPadding(0, d(8), 0, d(8)) })
                    if (!isMine && dev.mac != null) {
                        val blocked = dev.internetBlocked == true
                        devCard.addView(chipBtn(
                            if (blocked) "فك الحظر" else "حظر من الراوتر", !blocked) {
                            blockRouterDevice(dev)
                        })
                    }
                }
            }
            content.addView(devCard)
        }
    }
    private fun wifiPasswordDialog(net: WifiNet) {
        val input = et().apply {
            hint = "كلمة السر الجديدة (8 حروف على الأقل)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("كلمة سر ${net.ssid}")
            .setMessage("هتتغير على الراوتر نفسه ويتأكد بإعادة القراءة. " +
                "الأجهزة المتصلة هتحتاج تدخل الكلمة الجديدة.")
            .setView(input)
            .setPositiveButton("تغيير وتأكيد") { _, _ ->
                val pw = input.text.toString()
                if (pw.length < 8) Toast.makeText(this,
                    "كلمة السر لازم 8 حروف على الأقل", Toast.LENGTH_LONG).show()
                else wifiChange(net, pw, null)
            }.setNegativeButton("إلغاء", null).show()
    }
    private fun wifiToggle(net: WifiNet, on: Boolean) = wifiChange(net, null, on)
    private fun wifiChange(net: WifiNet, pw: String?, on: Boolean?) {
        val creds = CredentialStore(this).load()
        if (creds == null) {
            Toast.makeText(this, "اتصل بالراوتر الأول", Toast.LENGTH_LONG).show(); return
        }
        routerStatus = "جاري تنفيذ تغيير ${net.ssid} والتأكيد بإعادة القراءة…"; refresh()
        thread {
            try {
                val client = RouterSession.acquire(creds.host, creds.username, creds.password)
                routerStatus = client.executeWifiChange(net, pw, on)
                routerWifi = client.readWifiNetworks().first
                NotifCenter.post(this, NotifCenter.CAT_CONTROL,
                    "📶 شبكة ${net.ssid}", routerStatus)
            } catch (e: Exception) {
                routerStatus = "❌ فشل: ${e.message ?: "غير متاح"}"
            }
            runOnUiThread { if (uiAlive()) refresh() }
        }
    }
    // ---------- family ----------
    private fun showFamily() {
        val code = Prefs.familyCode(this)
        val box = cardBox()
        box.addView(tv("👨‍👩‍👧  لوحة العائلة", 15f, Ui.text, true))
        if (code.isEmpty()) {
            box.addView(tv("اربط تليفونات البيت بكود عائلة واحد: كل تليفون يشارك ملخص استهلاكه النهارده والأسبوع مع الباقيين على نفس الواي فاي بس، بتوقيع مشفر بالكود، من غير حساب، والمزامنة السحابية المشفرة اختيارية من بره البيت.",
                16f, Ui.muted).apply { setPadding(0, d(6), 0, d(10)) })
            box.addView(primaryBtn("إنشاء كود عائلة جديد") {
                guard {
                    val c = Family.newCode()
                    Prefs.setFamilyCode(this, c); Prefs.setFamilyEnabled(this, true)
                    Prefs.setFamilyOwner(this, true); Prefs.setSelfActivated(this, true)
                    startFamilySync(); refresh()
                }
            })
            box.addView(btn().apply {
                text = "عندي كود — الانضمام لعائلة"; textSize = 15f; isAllCaps = false
                setSingleLine(false); maxLines = 2; minHeight = d(52)
                setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 28f)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
                setOnClickListener { joinFamilyDialog() }
            })
            content.addView(box); return
        }
        box.addView(tv("كود العائلة: $code\nاسم التليفون: ${Prefs.deviceName(this)}\nالمزامنة: " +
            if (FamilySyncService.running) "شغالة ✅ (على نفس الواي فاي)" else "واقفة",
            16f, Ui.muted).apply { setPadding(0, d(6), 0, d(10)) })
        box.addView(primaryBtn("مشاركة الكود مع أهل البيت") {
          try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT,
                    "ثبّت تطبيق ترشيد النت وادخل تبويب العائلة واكتب كود العائلة: $code")
            }, "مشاركة كود العائلة"))
          } catch (e: Exception) { }
        })
        content.addView(box)
        // this device + peers
        thread {
            fun totalSince(start: Long) = listOf(true, false).sumOf { w ->
                (UsageRepo.usage(this, w, start) ?: emptyList()).sumOf { it.bytes } }
            val mineByPeriod = longArrayOf(totalSince(UsageRepo.startOfDay()),
                totalSince(UsageRepo.startOfWeek()), totalSince(UsageRepo.startOfMonth()))
            val peers = Prefs.peers(this)
            runOnUiThread {
                val activated = Prefs.activatedIds(this)
                val activePeers = peers.filter { Family.canControl(activated, it.id) }
                val pendingPeers = Family.pendingPeers(peers, activated)
                // ---- owner activation (v24): activate 1, 2, 3 or more ----
                val act = cardBox()
                act.addView(tv("تفعيل أجهزة العائلة", 15f, Ui.text, true))
                act.addView(tv(if (Prefs.familyOwner(this))
                    "أنت صاحب العائلة: فعّل جهاز أو اتنين أو تلاتة أو أكتر براحتك بكود العائلة. " +
                    "الجهاز غير المفعّل ما يدخلش التحكم ولا الداشبورد."
                    else if (Prefs.selfActivated(this))
                    "التليفون ده مفعّل من صاحب العائلة ✅"
                    else "التليفون ده لسه مستني تفعيل صاحب العائلة، والتحكم عن بعد واقف لحد ما يفعّله.",
                    13f, Ui.muted).apply { setPadding(0, d(5), 0, d(4)) })
                if (Prefs.familyOwner(this)) {
                    act.addView(tv("مفعّل: ${activePeers.size} • مستني تفعيل: ${pendingPeers.size}",
                        13f, Ui.teal, true))
                    pendingPeers.forEach { peer ->
                        val r = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL; setPadding(0, d(9), 0, d(9)) }
                        r.addView(tv("⏳ ${peer.name}", 14f, Ui.text, true),
                            LinearLayout.LayoutParams(0, -2, 1f))
                        r.addView(btn().apply {
                            text = "تفعيل"; textSize = 13.5f; minHeight = d(40)
                            setPadding(d(16), d(8), d(16), d(8)); setTextColor(Color.WHITE)
                            background = Ui.grad(12f); typeface = Ui.fontBold
                            setOnClickListener { guard {
                                Prefs.setActivatedId(this@MainActivity, peer.id, true)
                                sendRemote(peer.id, peer.name, "activate", "")
                                refresh()
                            } }
                        })
                        act.addView(r)
                    }
                    activePeers.forEach { peer ->
                        val r = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL; setPadding(0, d(9), 0, d(9)) }
                        r.addView(tv("✅ ${peer.name}", 14f, Ui.text, true),
                            LinearLayout.LayoutParams(0, -2, 1f))
                        r.addView(btn().apply {
                            text = "إلغاء التفعيل"; textSize = 13f; minHeight = d(40)
                            setPadding(d(12), d(8), d(12), d(8)); setTextColor(Ui.danger)
                            background = Ui.rounded(Ui.card2, 12f); typeface = Ui.fontBold
                            setOnClickListener { guard {
                                Prefs.setActivatedId(this@MainActivity, peer.id, false)
                                sendRemote(peer.id, peer.name, "deactivate", "")
                                refresh()
                            } }
                        })
                        act.addView(r)
                    }
                    if (peers.isEmpty()) act.addView(tv(
                        "لسه مفيش أجهزة ظهرت: ثبّت التطبيق عندهم وادخل كود العائلة، " +
                        "وهيظهروا هنا مستنيين تفعيلك.", 13f, Ui.muted)
                        .apply { setPadding(0, d(6), 0, 0) })
                }
                content.addView(act)
                val fresh = activePeers.filter { System.currentTimeMillis() - it.seenAt < 120_000 }
                // ---- real family dashboard: period filter changes every number ----
                val dash = cardBox()
                dash.addView(tv("📊 داشبورد العائلة — مين استخدم قد إيه", 15f, Ui.text, true))
                val prow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; setPadding(0, d(8), 0, d(4)) }
                listOf("اليوم" to 0, "الأسبوع" to 1, "الشهر" to 2).forEach { (label, fp) ->
                    prow.addView(chip(label, familyPeriod == fp) {
                        familyPeriod = fp; refresh()
                    }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = d(5) })
                }
                dash.addView(prow)
                val fpLabel = listOf("النهارده", "الأسبوع ده", "الشهر ده")[familyPeriod]
                val fpDays = listOf(1, 7, 30)[familyPeriod]
                data class Dev(val name: String, val bytes: Long, val note: String)
                val devs = (listOf(Dev("تليفونك (${Prefs.deviceName(this)})",
                        mineByPeriod[familyPeriod], "التحكم ${if (SaverVpnService.running) "شغال ✅" else "واقف ⚠️"}")) +
                    activePeers.map { peer ->
                        val ageMin = (System.currentTimeMillis() - peer.seenAt) / 60_000
                        Dev(peer.name, Family.periodBytes(peer, familyPeriod),
                            (if (peer.running) "التحكم شغال ✅" else "التحكم واقف ⚠️") +
                            " • آخر ظهور ${if (ageMin < 1) "دلوقتي" else "من $ageMin دقيقة"}" +
                            if (ageMin >= 10) " • مش بيبعت مزامنة ⚠️" else "")
                    }).sortedByDescending { it.bytes }
                val known = devs.filter { it.bytes >= 0 }
                val house = known.sumOf { it.bytes }
                val biggest = known.maxOfOrNull { it.bytes } ?: 0L
                dash.addView(tv("إجمالي البيت $fpLabel", 15f, Ui.muted)
                    .apply { setPadding(0, d(6), 0, 0) })
                dash.addView(tv(UsageRepo.fmt(house), 36f, Ui.teal, true)
                    .apply { setPadding(0, d(2), 0, d(2)) })
                dash.addView(tv("متوسط اليوم للبيت: ${UsageRepo.fmt(house / fpDays)}  •  " +
                    "أجهزة مفعّلة ظاهرة دلوقتي: ${fresh.size} من ${activePeers.size}  •  " +
                    "الأعلى: ${known.firstOrNull()?.name ?: "غير متاح"}", 15f, Ui.muted))
                val colors = listOf(Ui.teal, Ui.amber, Ui.danger, Ui.text, Ui.muted)
                devs.forEachIndexed { i, dev ->
                    val pct = Family.sharePct(dev.bytes, house)
                    dash.addView(tv("${i + 1}. ${dev.name} — " +
                        if (dev.bytes < 0) "غير متاح (نسخة قديمة، حدّث التطبيق)"
                        else "${UsageRepo.fmt(dev.bytes)} • $pct% من البيت • متوسط ${UsageRepo.fmt(dev.bytes / fpDays)}/يوم",
                        16f, Ui.text, true).apply { setPadding(0, d(10), 0, 0) })
                    if (dev.bytes >= 0 && biggest > 0)
                        dash.addView(barRow(dev.bytes.toFloat() / biggest, colors[i % colors.size]))
                    dash.addView(tv(dev.note, 14f, Ui.muted).apply { setPadding(0, d(3), 0, 0) })
                }
                content.addView(dash)
                if (activePeers.isEmpty()) content.addView(emptyCard("لسه مفيش أجهزة مفعّلة",
                    "ثبّت التطبيق على تليفونات البيت وادخل نفس الكود، ولازم تكونوا على نفس الواي فاي"))
                activePeers.forEach { peer ->
                    val ageMin = (System.currentTimeMillis() - peer.seenAt) / 60_000
                    val b = cardBox()
                    b.addView(tv("${if (ageMin < 2) "🟢" else "⚪"}  ${peer.name}", 19f, Ui.text, true))
                    b.addView(tv("النهارده: واي فاي ${UsageRepo.fmt(peer.todayWifi)} • داتا ${UsageRepo.fmt(peer.todayData)}\n" +
                        "الأسبوع: ${UsageRepo.fmt(peer.weekTotal)}  •  الأعلى: ${peer.top}\n" +
                        "التحكم: ${if (peer.running) "شغال ✅" else "واقف"}  •  متحكم في ${peer.controlled} برنامج، ممنوع ${peer.blocked}\n" +
                        "آخر ظهور: ${if (ageMin < 1) "دلوقتي" else "من $ageMin دقيقة"}",
                        15f, Ui.muted).apply { setPadding(0, d(5), 0, 0) })
                    // remote control (signed, receiver must opt in on its phone)
                    b.addView(tv("تحكم عن بعد (لازم التليفون التاني يفعّل «قبول التحكم عن بعد»):",
                        14f, Ui.amber).apply { setPadding(0, d(8), 0, d(4)) })
                    val cmds = listOf(
                        "🏠 بيت" to ("profile" to "home"),
                        "💼 شغل" to ("profile" to "work"),
                        "🌙 نوم" to ("profile" to "sleep"),
                        "▶ تشغيل التحكم" to ("control_on" to ""),
                        "⏹ إيقاف التحكم" to ("control_off" to ""))
                    cmds.chunked(3).forEach { chunk ->
                        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                        chunk.forEach { (label, cmd) ->
                            row.addView(btn().apply {
                                text = label; textSize = 13f; isAllCaps = false
                                setSingleLine(false); maxLines = 2; minHeight = d(48)
                                setPadding(d(3), d(5), d(3), d(5))
                                setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 24f)
                                setOnClickListener {
                                    guard { sendRemote(peer.id, peer.name, cmd.first, cmd.second) }
                                }
                            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = d(5) })
                        }
                        b.addView(row)
                    }
                    val curMb = peer.deviceDailyMb
                    b.addView(tv("حد نت التليفون ده يوميًا: " +
                        if (curMb < 0) "غير متاح (حدّث التطبيق عنده)"
                        else if (curMb == 0L) "من غير حد" else "$curMb MB",
                        15f, Ui.text, true).apply { setPadding(0, d(10), 0, d(4)) })
                    val lrow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    listOf("−500" to -500L, "−100" to -100L, "+100" to 100L, "+500" to 500L)
                        .forEach { (label, delta) ->
                        lrow.addView(btn().apply {
                            text = "$label MB"; textSize = 13f; isAllCaps = false
                            minHeight = d(48); setTextColor(Ui.teal)
                            background = Ui.rounded(Ui.card2, 24f)
                            setOnClickListener { guard {
                                val next = Family.stepLimitMb(curMb, delta)
                                sendRemote(peer.id, peer.name, "limit_mb", next.toString())
                            } }
                        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = d(5) })
                    }
                    b.addView(lrow)
                    val ws = peer.winStart; val we = peer.winEnd
                    b.addView(tv("وقت النت المسموح: " +
                        if (ws < 0 && peer.deviceDailyMb < 0) "غير متاح (حدّث التطبيق عنده)"
                        else if (ws < 0) "طول اليوم" else "$ws:00–$we:00",
                        15f, Ui.text, true).apply { setPadding(0, d(10), 0, d(4)) })
                    val wrow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    val baseS = if (ws < 0) 7 else ws; val baseE = if (we < 0) 23 else we
                    listOf("بداية −1س" to ((baseS + 23) % 24 to baseE),
                        "بداية +1س" to ((baseS + 1) % 24 to baseE),
                        "نهاية −1س" to (baseS to (baseE + 23) % 24),
                        "نهاية +1س" to (baseS to (baseE + 1) % 24),
                        "طول اليوم" to (-1 to -1)).forEach { (label, w) ->
                        wrow.addView(btn().apply {
                            text = label; textSize = 12f; isAllCaps = false
                            setSingleLine(false); maxLines = 2; minHeight = d(48)
                            setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 24f)
                            setOnClickListener { guard {
                                if (w.first != w.second)
                                    sendRemote(peer.id, peer.name, "time_window",
                                        if (w.first < 0) "off" else "${w.first}-${w.second}")
                            } }
                        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = d(5) })
                    }
                    b.addView(wrow)
                    content.addView(b)
                }
                val opts = cardBox()
                opts.addView(primaryBtn(if (Prefs.familyEnabled(this)) "إيقاف المزامنة" else "تشغيل المزامنة") {
                    guard {
                        val on = !Prefs.familyEnabled(this@MainActivity)
                        Prefs.setFamilyEnabled(this@MainActivity, on)
                        if (on) startFamilySync() else stopFamilySync()
                        content.postDelayed({ refresh() }, 500)
                    }
                })
                opts.addView(btn().apply {
                    text = if (Prefs.remoteControl(this@MainActivity))
                        "🎛 قبول التحكم عن بعد على التليفون ده: شغال ✅ (دوس للإيقاف)"
                    else "🎛 قبول التحكم عن بعد على التليفون ده: واقف (دوس للتشغيل)"
                    textSize = 15f; isAllCaps = false
                    setSingleLine(false); maxLines = 2; minHeight = d(52)
                    setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 28f)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
                    setOnClickListener {
                        guard {
                            val on = !Prefs.remoteControl(this@MainActivity)
                            Prefs.setRemoteControl(this@MainActivity, on)
                            Toast.makeText(this@MainActivity, if (on)
                                "التليفون ده هيقبل أوامر موقعة بكود العائلة على نفس الواي فاي"
                                else "التحكم عن بعد وقف على التليفون ده", Toast.LENGTH_LONG).show()
                            refresh()
                        }
                    }
                })
                opts.addView(tv("المزامنة والتحكم من بره البيت", 15f, Ui.teal, true)
                    .apply { setPadding(0, d(10), 0, d(4)) })
                opts.addView(tv(if (Prefs.cloudEnabled(this@MainActivity))
                    "السحابة شغالة ✅ — ملخصات وأوامر العائلة بتعدي مشفرة (AES) على رابط سحابي، فتقدر تشوف وتتحكم من بره البيت. الرابط ما يشوفش غير نص مشفر."
                    else "واقفة. شغّلها عشان تشوف استهلاك العائلة وتتحكم في تليفوناتهم من بره البيت، مش بس على نفس الواي فاي. كل حاجة بتتشفر بكود العائلة قبل ما تطلع من التليفون.",
                    15f, Ui.muted))
                opts.addView(btn().apply {
                    text = if (Prefs.cloudEnabled(this@MainActivity))
                        "إيقاف المزامنة السحابية" else "تشغيل المزامنة والتحكم السحابي"
                    textSize = 15f; isAllCaps = false
                    setSingleLine(false); maxLines = 2; minHeight = d(52)
                    setTextColor(Ui.bg); background = Ui.rounded(Ui.teal, 28f); typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
                    setOnClickListener {
                        guard {
                            val on = !Prefs.cloudEnabled(this@MainActivity)
                            Prefs.setCloudEnabled(this@MainActivity, on)
                            if (on) startFamilySync()
                            else if (!Prefs.familyEnabled(this@MainActivity)) stopFamilySync()
                            else { stopFamilySync(); content.postDelayed({ startFamilySync() }, 600) }
                            Toast.makeText(this@MainActivity, if (on)
                                "السحابة اشتغلت: فعّلها على كل تليفونات العائلة بنفس الكود"
                                else "السحابة وقفت", Toast.LENGTH_LONG).show()
                            content.postDelayed({ refresh() }, 700)
                        }
                    }
                })
                opts.addView(btn().apply {
                    text = if (Prefs.cloudUrl(this@MainActivity).isEmpty())
                        "رابط السحابة: الافتراضي الآمن (دوس لتغييره لسيرفرك)"
                    else "رابط السحابة: ${Prefs.cloudUrl(this@MainActivity)}"
                    textSize = 14f; isAllCaps = false
                    setSingleLine(false); maxLines = 2; minHeight = d(50)
                    setTextColor(Ui.muted); background = Ui.rounded(Ui.card2, 28f)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
                    setOnClickListener { guard { cloudUrlDialog() } }
                })
                opts.addView(btn().apply {
                    text = "تغيير اسم التليفون"; textSize = 15f; isAllCaps = false
                    setSingleLine(false); maxLines = 2; minHeight = d(52)
                    setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 28f)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
                    setOnClickListener { deviceNameDialog() }
                })
                opts.addView(btn().apply {
                    text = "🙈 وضع عائلة مخفي/مبسط على التليفون ده (للأهل — الخروج بـPIN)"
                    textSize = 15f; isAllCaps = false
                    setSingleLine(false); maxLines = 2; minHeight = d(52)
                    setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 28f)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
                    setOnClickListener {
                        guard {
                            if (!Prefs.hasPin(this@MainActivity))
                                Toast.makeText(this@MainActivity,
                                    "فعّل رقم PIN الأول من تبويب الحماية، عشان الخروج من الوضع المخفي يبقى بيه",
                                    Toast.LENGTH_LONG).show()
                            else {
                                Prefs.setFamilyHidden(this@MainActivity, true)
                                hiddenUnlocked = false
                                Toast.makeText(this@MainActivity,
                                    "الوضع المخفي اشتغل: مفيش لوحة تحكم ظاهرة، والخروج برقم PIN",
                                    Toast.LENGTH_LONG).show()
                                refresh()
                            }
                        }
                    }
                })
                if (Prefs.familyHidden(this)) opts.addView(btn().apply {
                    text = "إيقاف الوضع المخفي على التليفون ده"
                    textSize = 15f; isAllCaps = false
                    setSingleLine(false); maxLines = 2; minHeight = d(52)
                    setTextColor(Ui.amber); background = Ui.rounded(Ui.card2, 28f)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
                    setOnClickListener { guard {
                        Prefs.setFamilyHidden(this@MainActivity, false); refresh() } }
                })
                opts.addView(btn().apply {
                    text = "مغادرة العائلة"; textSize = 15f; isAllCaps = false
                    setSingleLine(false); maxLines = 2; minHeight = d(52)
                    setTextColor(Ui.danger); background = Ui.rounded(Ui.card2, 28f)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
                    setOnClickListener {
                        guard {
                            stopFamilySync(); Prefs.setFamilyEnabled(this@MainActivity, false)
                            Prefs.setFamilyCode(this@MainActivity, ""); Prefs.clearPeers(this@MainActivity); refresh()
                        }
                    }
                })
                content.addView(opts)
            }
        }
    }
    private fun cloudUrlDialog() {
        val input = et().apply {
            hint = "https://ntfy.sh (سيبه فاضي للافتراضي)"; setText(Prefs.cloudUrl(this@MainActivity)) }
        AlertDialog.Builder(this).setTitle("رابط المزامنة السحابية")
            .setMessage("الافتراضي رابط ntfy عام، وبياناتك بتوصله مشفرة بكود العائلة فما يقدرش يقراها. لو عندك سيرفر ntfy خاص حط رابطه هنا على كل التليفونات.")
            .setView(input)
            .setPositiveButton("حفظ") { _, _ ->
                Prefs.setCloudUrl(this, input.text.toString())
                if (Prefs.cloudEnabled(this)) { stopFamilySync(); content.postDelayed({ startFamilySync() }, 600) }
                refresh()
            }.setNegativeButton("إلغاء", null).show()
    }
    private fun sendRemote(targetId: String, targetName: String, action: String, arg: String) {
        val code = Prefs.familyCode(this)
        if (code.isEmpty()) return
        if (!Prefs.familyOwner(this)) {
            Toast.makeText(this, "التحكم في أجهزة العائلة من تليفون صاحب العائلة بس",
                Toast.LENGTH_LONG).show(); return
        }
        if (action != "activate" && action != "deactivate" &&
            !Family.canControl(Prefs.activatedIds(this), targetId)) {
            Toast.makeText(this, "الجهاز ده لسه مش مفعّل من عندك، فعّله الأول من العائلة",
                Toast.LENGTH_LONG).show(); return
        }
        val cmd = Family.Command(Prefs.deviceId(this), targetId, action, arg,
            System.currentTimeMillis())
        thread {
            try {
                val msg = Family.encodeCommand(code, cmd).toByteArray()
                java.net.DatagramSocket().use { s ->
                    s.broadcast = true
                    repeat(3) {
                        s.send(java.net.DatagramPacket(msg, msg.size,
                            java.net.InetAddress.getByName("255.255.255.255"), Family.PORT))
                        Thread.sleep(300)
                    }
                }
                val cloudOk = if (Prefs.cloudEnabled(this))
                    Cloud.publish(Prefs.cloudUrl(this), code, Family.encodeCommand(code, cmd))
                    else false
                runOnUiThread { Toast.makeText(this,
                    "اتبعت الأمر لـ$targetName" + if (cloudOk)
                        " (واي فاي + سحابة مشفرة، يوصل حتى من بره البيت)"
                        else " (لازم يكون على نفس الواي فاي ومفعّل قبول التحكم)",
                    Toast.LENGTH_LONG).show() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "مش قادر أبعت الأمر دلوقتي",
                    Toast.LENGTH_LONG).show() }
            }
        }
    }
    private fun startFamilySync() {
        try {
            startServiceCompat(Intent(this, FamilySyncService::class.java)
                .setAction(FamilySyncService.ACTION_START))
        } catch (e: Exception) { }
    }
    private fun stopFamilySync() {
        startService(Intent(this, FamilySyncService::class.java).setAction(FamilySyncService.ACTION_STOP))
    }
    private fun joinFamilyDialog() {
        val input = et().apply { hint = "كود العائلة (مثال: ABCD-EFGH-JKLM)" }
        AlertDialog.Builder(this).setTitle("الانضمام لعائلة").setView(input)
            .setPositiveButton("انضمام") { _, _ ->
                val code = input.text.toString().trim().uppercase()
                if (Family.validCode(code)) {
                    Prefs.clearFamilyState(this)
                    Prefs.setFamilyCode(this, code); Prefs.setFamilyEnabled(this, true)
                    Prefs.setFamilyOwner(this, false); Prefs.setSelfActivated(this, false)
                    startFamilySync(); refresh()
                } else Toast.makeText(this, "الكود قصير أو غلط", Toast.LENGTH_LONG).show()
            }.setNegativeButton("إلغاء", null).show()
    }
    private fun deviceNameDialog() {
        val input = et().apply { hint = "اسم التليفون (مثال: تليفون زيزو)"; setText(Prefs.deviceName(this@MainActivity)) }
        AlertDialog.Builder(this).setTitle("اسم التليفون في لوحة العائلة").setView(input)
            .setPositiveButton("حفظ") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isNotEmpty()) { Prefs.setDeviceName(this, n); refresh() }
            }.setNegativeButton("إلغاء", null).show()
    }
    private fun adminActive(): Boolean = try {
        val dpm = getSystemService(android.app.admin.DevicePolicyManager::class.java)
        dpm.isAdminActive(android.content.ComponentName(this, AdminReceiver::class.java))
    } catch (e: Exception) { false }

    private fun showProof() {
        val snap = SaverVpnService.snapshot()
        val box = cardBox()
        box.addView(tv("إثبات التحكم الفعلي", 15f, Ui.text, true))
        box.addView(tv(
            "حزم ممررة: ${snap[0]}  (${UsageRepo.fmt(snap[1])})\n" +
            "حزم محجوبة: ${snap[2]}  (${UsageRepo.fmt(snap[3])})\n" +
            "بيانات خاضعة لتحديد السرعة: ${UsageRepo.fmt(snap[4])}",
            16f, Ui.muted).apply { setPadding(0, d(6), 0, d(8)) })
        val base = baseline
        if (base != null) {
            box.addView(tv("منذ بدء القياس $baselineAt:\n" +
                "مرّت ${snap[0] - base[0]} حزمة (${UsageRepo.fmt(snap[1] - base[1])}) • " +
                "اتحجبت ${snap[2] - base[2]} حزمة (${UsageRepo.fmt(snap[3] - base[3])}) • " +
                "اتحددت سرعة ${UsageRepo.fmt(snap[4] - base[4])}",
                16f, Ui.teal).apply { setPadding(0, 0, 0, d(8)) })
        }
        box.addView(primaryBtn("ابدأ قياس قبل/بعد") {
            baseline = SaverVpnService.snapshot()
            baselineAt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            Toast.makeText(this, "القياس بدأ: افتح البرنامج الممنوع أو شغّل فيديو، وبعدين ارجع هنا", Toast.LENGTH_LONG).show()
            refresh()
        })
        content.addView(box)
        val testBox = cardBox()
        testBox.addView(tv("اختبار ذاتي", 15f, Ui.text, true))
        testBox.addView(tv("بيفحص الإذن والتحكم والبرامج المختارة والعدادات فعليًا", 15f, Ui.muted)
            .apply { setPadding(0, d(4), 0, d(8)) })
        testBox.addView(primaryBtn("تشغيل الاختبار الذاتي") { selfTest() })
        content.addView(testBox)
        val logBox = cardBox()
        logBox.addView(tv("سجل أحداث VPN", 15f, Ui.text, true))
        val ev = synchronized(SaverVpnService.events) { SaverVpnService.events.toList() }
        logBox.addView(tv(if (ev.isEmpty()) "غير متاح — مفيش أحداث لسه، شغّل التحكم وجرّب برنامج ممنوع"
            else ev.take(30).joinToString("\n"), 14f, Ui.muted).apply { setPadding(0, d(6), 0, 0) })
        content.addView(logBox)
    }

    private fun selfTest() {
        // If control is off but consent exists, actually try to start it:
        // a self-test that only reports "off" proves nothing.
        if (!SaverVpnService.running) {
            when {
                Prefs.controlled(this).isEmpty() -> {
                    AlertDialog.Builder(this).setTitle("الاختبار الذاتي")
                        .setMessage("❌ ${ControlDiag.describe("no_apps", "")}\n👉 ${ControlDiag.advice("no_apps")}")
                        .setPositiveButton("تمام", null).show(); return
                }
                VpnService.prepare(this) != null -> {
                    AlertDialog.Builder(this).setTitle("الاختبار الذاتي")
                        .setMessage("❌ ${ControlDiag.describe("consent_needed", "")}\n👉 ${ControlDiag.advice("consent_needed")}")
                        .setPositiveButton("تشغيل التحكم") { _, _ -> toggleVpn() }
                        .setNegativeButton("إلغاء", null).show(); return
                }
                else -> startVpn()
            }
        }
        val before = SaverVpnService.snapshot()
        Toast.makeText(this, "الاختبار شغال 5 ثواني… افتح برنامج متحكم فيه دلوقتي", Toast.LENGTH_LONG).show()
        thread {
            Thread.sleep(5000)
            val after = SaverVpnService.snapshot()
            val controlled = Prefs.controlled(this)
            val blocked = Prefs.blocked(this)
            val capped = controlled.filter { Prefs.speedKbps(this, it) > 0 }
            val limited = controlled.filter { Prefs.dailyLimitMb(this, it) > 0 }
            val missing = controlled.filter {
                try { packageManager.getApplicationInfo(it, 0); false }
                catch (e: Exception) { true } }
            val notifOk = try {
                getSystemService(android.app.NotificationManager::class.java)
                    .areNotificationsEnabled() } catch (e: Exception) { false }
            val lastErr = Prefs.lastControlError(this)
            val lines = ArrayList<String>()
            lines.add("📱 أندرويد ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            lines.add((if (UsageRepo.hasPermission(this)) "✅" else "❌") +
                " إذن بيانات الاستخدام" +
                if (UsageRepo.hasPermission(this)) "" else " — من غيره الحد اليومي مش هيتنفذ")
            lines.add((if (VpnService.prepare(this) == null) "✅" else "❌") + " موافقة VPN")
            lines.add((if (notifOk) "✅" else "⚠️") + " إشعارات التطبيق" +
                if (notifOk) "" else " — مقفولة، تنبيهات الحد مش هتظهر")
            lines.add((if (SaverVpnService.running) "✅" else "❌") +
                " خدمة التحكم (VPN المحلي) شغالة")
            if (!SaverVpnService.running && lastErr.isNotEmpty()) {
                val code = lastErr.substringBefore("|")
                lines.add("❌ ${ControlDiag.describe(code, lastErr.substringAfter("|", ""))}")
                lines.add("👉 ${ControlDiag.advice(code)}")
            }
            lines.add((if (controlled.isNotEmpty()) "✅" else "❌") +
                " برامج مختارة للتحكم: ${controlled.size}" +
                if (missing.isEmpty()) "" else " (منها ${missing.size} مش مثبتة: ${missing.joinToString()})")
            lines.add("ℹ️ ممنوعة: ${blocked.size} • محددة السرعة: ${capped.size} • عليها حد يومي: ${limited.size}")
            for (pkg in limited) {
                val used = UsageRepo.todayTotalBytes(this, pkg)
                val lim = Prefs.dailyLimitMb(this, pkg)
                val state = ControlDiag.limitState(used, lim,
                    SaverVpnService.running, UsageRepo.hasPermission(this))
                lines.add("⏱ $pkg: استهلك ${UsageRepo.fmt(used)} من $lim MB — " +
                    ControlDiag.limitStateText(state))
            }
            lines.add((if (after[0] > before[0] || after[2] > before[2]) "✅" else "⚠️") +
                " العدادات اتحركت أثناء الاختبار: مرّت ${after[0] - before[0]} واتحجبت ${after[2] - before[2]} حزمة" +
                if (after[0] == before[0] && after[2] == before[2])
                    " (مفيش ترافيك وصل أثناء الاختبار: افتح البرنامج المتحكم فيه وجرّب تاني)" else "")
            lines.add("إجمالي محجوب منذ التشغيل: ${after[2]} حزمة (${UsageRepo.fmt(after[3])})")
            lines.add("إجمالي ممرر: ${after[0]} حزمة (${UsageRepo.fmt(after[1])})")
            lines.add(if (SaverVpnService.running)
                "✅ الحكم: التحكم شغال فعليًا على ${controlled.size} برنامج"
                else "❌ الحكم: التحكم مش شغال، والسبب مكتوب فوق")
            runOnUiThread { if (!uiAlive()) return@runOnUiThread
                AlertDialog.Builder(this).setTitle("نتيجة الاختبار الذاتي")
                    .setMessage(lines.joinToString("\n")).setPositiveButton("تمام") { _, _ -> refresh() }.show()
            }
        }
    }

    private fun toggleVpn() {
        if (SaverVpnService.running) {
            guard {
                Prefs.setControlWanted(this, false)
                try {
                    startService(Intent(this, SaverVpnService::class.java)
                        .setAction(SaverVpnService.ACTION_STOP))
                } catch (e: Exception) { }
                content.postDelayed({ refresh() }, 500)
            }
            return
        }
        if (Prefs.controlled(this).isEmpty()) {
            Toast.makeText(this, "اختار برنامج الأول من تبويب البرامج: امنعه أو حط له حد أو سرعة", Toast.LENGTH_LONG).show()
            tab = 1; buildNav(); refresh(); return
        }
        val prep = VpnService.prepare(this)
        if (prep != null) startActivityForResult(prep, 7) else startVpn()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 7) return
        if (resultCode == RESULT_OK) startVpn()
        else {
            Prefs.setLastControlError(this, "consent_denied", "")
            SaverVpnService.logEvent("❌ ${ControlDiag.describe("consent_denied", "")}")
            AlertDialog.Builder(this).setTitle("التحكم ما اشتغلش")
                .setMessage("${ControlDiag.describe("consent_denied", "")}\n👉 ${ControlDiag.advice("consent_denied")}")
                .setPositiveButton("تمام") { _, _ -> refresh() }.show()
        }
    }

    /** Start via startForegroundService (the old plain startService could
     *  be refused/deferred by Android) and watch the result: success toast,
     *  or the named failure with its next step. Never silent. */
    private fun startVpn() {
        Prefs.setControlWanted(this, true)
        val attempt = System.currentTimeMillis()
        try {
            startServiceCompat(Intent(this, SaverVpnService::class.java)
                .setAction(SaverVpnService.ACTION_START))
        } catch (e: Exception) {
            val code = if (e.javaClass.simpleName.contains("ForegroundServiceStartNotAllowed"))
                "start_not_allowed" else "foreground"
            Prefs.setLastControlError(this, code, e.javaClass.simpleName)
            showStartFailure(code, e.javaClass.simpleName)
            return
        }
        watchStart(attempt)
    }

    private var watchingStart = false
    private fun watchStart(attempt: Long) {
        if (watchingStart) return
        watchingStart = true
        var waited = 0
        fun check() {
            if (!uiAlive()) { watchingStart = false; return }
            when {
                SaverVpnService.running -> {
                    watchingStart = false
                    Toast.makeText(this, "التحكم اشتغل ✅ على ${Prefs.controlled(this).size} برنامج",
                        Toast.LENGTH_LONG).show()
                    refresh()
                }
                Prefs.lastControlError(this).isNotEmpty() &&
                    Prefs.lastControlAttempt(this) >= attempt - 1000 -> {
                    watchingStart = false
                    val err = Prefs.lastControlError(this)
                    showStartFailure(err.substringBefore("|"),
                        err.substringAfter("|", ""))
                }
                waited >= 4000 -> {
                    watchingStart = false
                    AlertDialog.Builder(this).setTitle("التحكم ما ردش")
                        .setMessage("طلبت تشغيل التحكم وأندرويد ما أكدش التشغيل. " +
                            "اعمل الاختبار الذاتي من تبويب الحماية وهيقولك السبب، " +
                            "واتأكد إن مفيش VPN تاني شغال.")
                        .setPositiveButton("تمام") { _, _ -> refresh() }.show()
                }
                else -> { waited += 500; content.postDelayed({ check() }, 500) }
            }
        }
        content.postDelayed({ check() }, 500)
    }

    private fun showStartFailure(code: String, detail: String) {
        if (!uiAlive()) return
        AlertDialog.Builder(this).setTitle("التحكم ما اشتغلش")
            .setMessage("${ControlDiag.describe(code, detail)}\n👉 ${ControlDiag.advice(code)}")
            .setPositiveButton("فتح إعدادات VPN") { _, _ ->
                try { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) } catch (e: Exception) { }
            }
            .setNegativeButton("تمام") { _, _ -> refresh() }.show()
    }

    private fun restartIfRunning() {
        if (!SaverVpnService.running) return
        // In-instance restart; stop+delayed-start raced service teardown.
        try {
            startServiceCompat(Intent(this, SaverVpnService::class.java)
                .setAction(SaverVpnService.ACTION_RESTART))
        } catch (e: Exception) {
            Prefs.setLastControlError(this, "foreground", e.javaClass.simpleName)
        }
        content.postDelayed({ refresh() }, 800)
    }

    private fun limitDialog(app: AppUsage) {
        val values = longArrayOf(0, 10, 20, 30, 50, 75, 100, 150, 200, 300, 400, 500,
            750, 1000, 1500, 2000, 2200)
        val options = values.map { v -> when (v) {
            0L -> "بدون حد"; 2200L -> "2.2 GB (حصة التليفون اليومية كلها)"
            else -> if (v >= 1000) "${v / 1000.0} GB" else "$v MB" } }.toTypedArray()
        AlertDialog.Builder(this).setTitle("حد يومي لـ ${app.label} (واي فاي + داتا)")
            .setMessage(ControlDiag.LIMIT_EXPLANATION)
            .setItems(options) { _, i ->
                Prefs.setDailyLimitMb(this, app.pkg, values[i]); restartIfRunning()
                Toast.makeText(this, if (values[i] > 0)
                    "حد ${app.label} بقى ${values[i]} MB يوميًا: تنبيه عند 80% ومنع عند 100% لآخر اليوم" +
                    if (SaverVpnService.running) "" else " — شغّل التحكم عشان يتنفذ"
                    else "اتشال الحد اليومي عن ${app.label}", Toast.LENGTH_LONG).show()
                refresh() }.show()
    }

    private fun speedDialog(app: AppUsage) {
        val options = arrayOf("بدون تحديد", "512 kbps (هيقطّع في الفيديو)",
            "1000 kbps (حوالي 480p)", "1500 kbps ⭐ مقترح للفيديو: توفير من غير تقطيع",
            "2000 kbps (حوالي 720p)")
        val values = intArrayOf(0, 512, 1000, 1500, 2000)
        AlertDialog.Builder(this).setTitle("سرعة قصوى لـ ${app.label} — الجودة هتنزل تلقائيًا")
            .setItems(options) { _, i -> Prefs.setSpeedKbps(this, app.pkg, values[i]); restartIfRunning(); refresh() }.show()
    }

    private fun guard(action: () -> Unit) {
        if (!Prefs.hasPin(this)) { action(); return }
        val input = et().apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "رقم PIN"
        }
        AlertDialog.Builder(this).setTitle("التغيير محمي برقم PIN").setView(input)
            .setPositiveButton("تأكيد") { _, _ ->
                if (Prefs.checkPin(this, input.text.toString())) action()
                else Toast.makeText(this, "PIN غلط", Toast.LENGTH_SHORT).show()
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun scheduleDialog(app: AppUsage) {
        val options = arrayOf("بدون جدولة", "قفل 22:00 - 7:00 (وقت النوم)",
            "قفل 9:00 - 17:00 (وقت الشغل/المدرسة)", "قفل 0:00 - 6:00")
        val values = arrayOf(intArrayOf(-1, -1), intArrayOf(22, 7), intArrayOf(9, 17), intArrayOf(0, 6))
        AlertDialog.Builder(this).setTitle("جدولة قفل ${app.label}")
            .setItems(options) { _, i -> Prefs.setSchedule(this, app.pkg, values[i][0], values[i][1]); restartIfRunning(); refresh() }.show()
    }

    private fun reportDialog() {
        thread {
            fun total(start: Long): Pair<Long, List<AppUsage>> {
                var t = 0L; val all = HashMap<String, AppUsage>()
                for (w in listOf(true, false)) {
                    val l = UsageRepo.usage(this, w, start) ?: continue
                    t += l.sumOf { it.bytes }
                    for (a in l) { val old = all[a.pkg]
                        all[a.pkg] = if (old == null) a else old.copy(
                            bytes = old.bytes + a.bytes, backgroundBytes = old.backgroundBytes + a.backgroundBytes) }
                }
                return t to all.values.sortedByDescending { it.bytes }
            }
            val day = total(UsageRepo.startOfDay()); val week = total(UsageRepo.startOfWeek())
            val text = buildString {
                append("النهارده: ${UsageRepo.fmt(day.first)}\nالأسبوع ده: ${UsageRepo.fmt(week.first)}\n\nأعلى برامج الأسبوع:\n")
                for (a in week.second.take(5)) {
                    append("• ${a.label}: ${UsageRepo.fmt(a.bytes)}")
                    if (a.backgroundBytes > 0) append(" (خلفية ${UsageRepo.fmt(a.backgroundBytes)})")
                    append("\n")
                }
                if (week.second.isEmpty()) append("غير متاح")
            }
            runOnUiThread { if (!uiAlive()) return@runOnUiThread
                AlertDialog.Builder(this).setTitle("تقرير الاستهلاك").setMessage(text)
                    .setPositiveButton("تمام", null).show()
            }
        }
    }

    private fun settingsDialog() {
        val items = arrayOf(
            if (Prefs.hasPin(this)) "تغيير/إلغاء رقم PIN" else "تعيين رقم PIN لحماية التغييرات",
            if (Prefs.autoSaver(this)) "إيقاف التوفير التلقائي" else "تشغيل التوفير التلقائي (بعد 1 GB في اليوم)",
            if (Prefs.smartAlerts(this)) "إيقاف التنبيهات الذكية للباقة" else "تشغيل التنبيهات الذكية للباقة",
            "نسخ احتياطي للإعدادات (نسخ للحافظة)", "استعادة إعدادات من الحافظة", "شرح الأذونات")
        AlertDialog.Builder(this).setTitle("إعدادات الحماية").setItems(items) { _, i ->
            when (i) {
                0 -> guard { pinDialog() }
                1 -> guard { Prefs.setAutoSaver(this, !Prefs.autoSaver(this))
                    Toast.makeText(this, if (Prefs.autoSaver(this))
                        "التوفير التلقائي شغال: بعد 1 GB سرعة البرامج المتحكم فيها تنزل لـ512 kbps"
                        else "التوفير التلقائي وقف", Toast.LENGTH_LONG).show(); refresh() }
                2 -> guard { Prefs.setSmartAlerts(this, !Prefs.smartAlerts(this))
                    Toast.makeText(this, if (Prefs.smartAlerts(this))
                        "التنبيهات الذكية شغالة: هنبهك مرة في اليوم لو الباقة هتخلص قبل آخر الشهر"
                        else "التنبيهات الذكية وقفت", Toast.LENGTH_LONG).show(); refresh() }
                3 -> { val cm = getSystemService(android.content.ClipboardManager::class.java)
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("netsaver", Prefs.exportJson(this)))
                    Toast.makeText(this, "الإعدادات اتنسخت", Toast.LENGTH_LONG).show() }
                4 -> guard { val cm = getSystemService(android.content.ClipboardManager::class.java)
                    val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() ?: ""
                    val ok = Prefs.importJson(this, text)
                    Toast.makeText(this, if (ok) "الإعدادات رجعت" else "الحافظة مفيهاش إعدادات صالحة", Toast.LENGTH_LONG).show()
                    if (ok) { restartIfRunning(); refresh() } }
                5 -> AlertDialog.Builder(this).setTitle("شرح الأذونات").setMessage(
                    "1) بيانات الاستخدام: عشان نعرف كل برنامج استهلك قد إيه.\n" +
                    "2) VPN محلي: ترافيك البرامج اللي تختارها بس يعدي على التطبيق على نفس التليفون عشان المنع والسرعة، ومفيش سيرفر بره.\n" +
                    "3) الإشعارات: تنبيه قبل ما برنامج يوصل لحدّه.\n" +
                    "لو الإذن اترفض: معلومات التطبيق ← الثلاث نقط ← السماح بالإعدادات المقيدة.")
                    .setPositiveButton("تمام", null).show()
            }
        }.show()
    }

    private fun pinDialog() {
        val input = et().apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "PIN جديد (4 أرقام أو أكتر) — سيبه فاضي للإلغاء"
        }
        AlertDialog.Builder(this).setTitle("رقم PIN").setView(input)
            .setPositiveButton("حفظ") { _, _ ->
                val pin = input.text.toString()
                if (pin.isEmpty()) { Prefs.setPin(this, null); Toast.makeText(this, "PIN اتلغى", Toast.LENGTH_SHORT).show() }
                else if (pin.length >= 4) { Prefs.setPin(this, pin); Toast.makeText(this, "PIN اتحفظ", Toast.LENGTH_SHORT).show() }
                else Toast.makeText(this, "PIN لازم 4 أرقام أو أكتر", Toast.LENGTH_LONG).show()
                refresh()
            }.setNegativeButton("إلغاء", null).show()
    }

    // ---------- self-update v8 ----------
    private fun showUpdateCard() {
        val (code, name) = Updater.currentVersion(this)
        val offer = Prefs.updateOffer(this)
        val offerCode = offer[0].toIntOrNull() ?: 0
        val box = cardBox()
        box.addView(tv("تحديث التطبيق", 15f, Ui.text, true))
        if (offerCode > code) {
            box.addView(tv("فيه نسخة أحدث: ${offer[1]} (انت على $name)\nوصلت من: ${offer[4]}",
                16f, Ui.amber).apply { setPadding(0, d(6), 0, d(10)) })
            box.addView(primaryBtn("تنزيل وتحديث دلوقتي") { downloadAndInstall(offer) })
        } else {
            box.addView(tv("انت على أحدث نسخة معروفة: $name\n" +
                "التحديث يوصل لوحده: من رابط النشر الثابت، أو من أي تليفون في العائلة عليه نسخة أحدث على نفس الواي فاي.",
                15f, Ui.muted).apply { setPadding(0, d(6), 0, d(10)) })
        }
        box.addView(btn().apply {
            text = "فحص تحديث دلوقتي"; textSize = 15f; isAllCaps = false
            setSingleLine(false); maxLines = 2; minHeight = d(50)
            setTextColor(Ui.teal); background = Ui.rounded(Ui.card2, 28f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
            setOnClickListener { checkRemoteUpdate(true) }
        })
        box.addView(btn().apply {
            text = if (Prefs.updateUrl(this@MainActivity).isEmpty())
                "تعيين رابط نشر التحديثات" else "رابط النشر: ${Prefs.updateUrl(this@MainActivity)}"
            textSize = 14f; isAllCaps = false; setSingleLine(false); maxLines = 2; minHeight = d(50)
            setTextColor(Ui.muted); background = Ui.rounded(Ui.card2, 28f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) }
            setOnClickListener { updateUrlDialog() }
        })
        content.addView(box)
    }
    private fun updateUrlDialog() {
        val input = et().apply {
            hint = "https://…/update.json"; setText(Prefs.updateUrl(this@MainActivity))
        }
        AlertDialog.Builder(this).setTitle("رابط نشر التحديثات الثابت")
            .setMessage("حط رابط ملف update.json على أي استضافة HTTPS ثابتة (GitHub Releases مثلًا). التطبيق يفحصه لوحده وينبه كل تليفونات العائلة.")
            .setView(input)
            .setPositiveButton("حفظ وفحص") { _, _ ->
                Prefs.setUpdateUrl(this, input.text.toString()); checkRemoteUpdate(true)
            }.setNegativeButton("إلغاء", null).show()
    }
    private fun checkRemoteUpdate(manual: Boolean) {
        val url = Prefs.updateUrl(this).ifEmpty {
            if (familyApp) "https://abdelazizamr.github.io/net-saver/family-update.json" else ""
        }
        if (url.isEmpty()) {
            if (manual) Toast.makeText(this,
                "مفيش رابط نشر متعين لسه — التحديث العائلي على الواي فاي شغال من غيره",
                Toast.LENGTH_LONG).show()
            return
        }
        val now = System.currentTimeMillis()
        if (!manual && now - Prefs.lastUpdateCheck(this) < 6 * 3600_000L) return
        Prefs.setLastUpdateCheck(this, now)
        thread {
            val m = Updater.fetchManifest(url)
            val mine = Updater.currentVersion(this).first
            runOnUiThread {
                when {
                    m == null -> if (manual) Toast.makeText(this,
                        "مش قادر أوصل لرابط التحديث دلوقتي", Toast.LENGTH_LONG).show()
                    Family.saneUpdateCode(m.versionCode, mine) -> {
                        val before = Prefs.updateOffer(this)[0].toIntOrNull() ?: 0
                        Prefs.saveUpdateOffer(this, m.versionCode, m.versionName,
                            m.apkUrl, m.sha256, "رابط النشر")
                        if (m.versionCode > before)
                            Updater.notifyUpdate(this, m.versionName, "رابط النشر الثابت")
                        Toast.makeText(this, "فيه تحديث ${m.versionName}" + if (familyApp) " — من شاشة استهلاكي" else " — من تبويب الحماية",
                            Toast.LENGTH_LONG).show(); refresh()
                    }
                    manual -> Toast.makeText(this, "انت على أحدث نسخة ✅",
                        Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    private fun downloadAndInstall(offer: List<String>) {
        if (!Updater.canInstall(this)) {
            AlertDialog.Builder(this).setTitle("إذن تثبيت التحديثات")
                .setMessage("وافق مرة واحدة إن «ترشيد النت» يثبت تحديثاته بنفسه، وبعدها كل تحديث بضغطة واحدة.")
                .setPositiveButton("فتح الإعدادات") { _, _ ->
                    try { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        android.net.Uri.parse("package:$packageName"))) } catch (e: Exception) { }
                }.setNegativeButton("إلغاء", null).show()
            return
        }
        Toast.makeText(this, "بينزّل التحديث…", Toast.LENGTH_SHORT).show()
        thread {
            val apk = Updater.download(this, offer[2], offer[3])
            runOnUiThread {
                if (apk == null) Toast.makeText(this,
                    "التنزيل فشل أو الملف مش سليم — حاول تاني على نفس الواي فاي",
                    Toast.LENGTH_LONG).show()
                else if (!Updater.verifyApk(this, apk, offer[0].toIntOrNull() ?: 0))
                    Toast.makeText(this,
                        "الملف اللي نزل مش تحديث سليم للتطبيق ده، فاترفض قبل التثبيت",
                        Toast.LENGTH_LONG).show()
                else if (!Updater.install(this, apk)) Toast.makeText(this,
                    "مش قادر أبدأ التثبيت على التليفون ده", Toast.LENGTH_LONG).show()
            }
        }
    }
}
