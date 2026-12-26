package com.example.flashlight

import android.animation.LayoutTransition
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    companion object { const val ACTION_TOGGLE = "com.example.flashlight.TOGGLE" }

    private val BG = Color.parseColor("#13131A")
    private val BG_ON = Color.parseColor("#2B2312")
    private val SHEET = Color.parseColor("#1E1E28")
    private val FIELD = Color.parseColor("#2A2A36")
    private val ACCENT = Color.parseColor("#FFC107")
    private val MUTED = Color.parseColor("#9A9AAB")

    private lateinit var cm: CameraManager
    private var camId: String? = null
    private var maxStrength = 1
    private var level = 1
    private var mode = 0            // 0 ثابت، 1 وميض، 2 SOS، 3 مورس
    private var speedProgress = 6
    private var timerIdx = 0
    private val timerOptions = intArrayOf(0, 5, 10, 30, 60)
    private val modeNames = listOf("ثابت", "وميض", "SOS", "مورس")
    private var running = false
    private var loopActive = false
    private var lit = false
    private var endAt = 0L
    private var pendingToggle = false
    private var colorIdx = 0
    private var curBg = BG
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("flash", MODE_PRIVATE) }

    private lateinit var root: FrameLayout
    private lateinit var powerBtn: TextView
    private lateinit var ring1: View
    private lateinit var ring2: View
    private lateinit var statusTv: TextView
    private lateinit var modeBtns: List<TextView>
    private lateinit var brightnessRow: LinearLayout
    private lateinit var brightValue: TextView
    private lateinit var speedRow: LinearLayout
    private lateinit var speedValue: TextView
    private lateinit var morseInput: EditText
    private lateinit var timerChip: TextView
    private lateinit var autoChip: TextView
    private lateinit var overlay: FrameLayout
    private lateinit var colorView: View
    private var pulse: ValueAnimator? = null
    private var morse: List<Pair<Boolean, Long>> = emptyList()
    private val screenColors = intArrayOf(Color.WHITE, Color.parseColor("#FFE9A8"), Color.parseColor("#FF1A1A"),
        Color.parseColor("#1AFF4D"), Color.parseColor("#2E7DFF"))

    private val sos: List<Pair<Boolean, Long>> by lazy {
        val l = ArrayList<Pair<Boolean, Long>>()
        fun letter(ms: Long) { repeat(3) { l.add(true to ms); l.add(false to 200L) } }
        letter(200); letter(600); letter(200); l.add(false to 1200L)
        l
    }
    private var step = 0
    private var phase = false

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            if (mode == 1) {
                phase = !phase
                setTorch(phase)
                handler.postDelayed(this, speedMs())
            } else {
                val pat = if (mode == 2) sos else morse
                val s = pat[step % pat.size]; step++
                setTorch(s.first)
                handler.postDelayed(this, s.second)
            }
        }
    }
    private val autoOff = Runnable { stopTorch() }
    private val tick = object : Runnable {
        override fun run() {
            if (running && endAt > 0) { updateStatus(); handler.postDelayed(this, 1000) }
        }
    }

    private val torchCb = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId != camId) return
            if (pendingToggle) {
                pendingToggle = false
                handler.post { running = enabled; toggle() }
                return
            }
            if (loopActive) return
            if (enabled != running) {
                handler.post { running = enabled; lit = enabled; endAt = 0; updateUi() }
            }
        }
    }

    private val morseTable = mapOf(
        'A' to ".-", 'B' to "-...", 'C' to "-.-.", 'D' to "-..", 'E' to ".", 'F' to "..-.", 'G' to "--.",
        'H' to "....", 'I' to "..", 'J' to ".---", 'K' to "-.-", 'L' to ".-..", 'M' to "--", 'N' to "-.",
        'O' to "---", 'P' to ".--.", 'Q' to "--.-", 'R' to ".-.", 'S' to "...", 'T' to "-", 'U' to "..-",
        'V' to "...-", 'W' to ".--", 'X' to "-..-", 'Y' to "-.--", 'Z' to "--..",
        '0' to "-----", '1' to ".----", '2' to "..---", '3' to "...--", '4' to "....-",
        '5' to ".....", '6' to "-....", '7' to "--...", '8' to "---..", '9' to "----.")

    private fun buildMorse(text: String): List<Pair<Boolean, Long>> {
        val u = 200L
        val out = ArrayList<Pair<Boolean, Long>>()
        for (word in text.uppercase().trim().split(Regex("\\s+"))) {
            var any = false
            for (ch in word) {
                val code = morseTable[ch] ?: continue
                any = true
                for (sym in code) {
                    out.add(true to if (sym == '.') u else 3 * u)
                    out.add(false to u)
                }
                out.add(false to 2 * u)
            }
            if (any) out.add(false to 4 * u)
        }
        if (out.isNotEmpty()) out.add(false to 3 * u)
        return out
    }

    private fun speedMs(): Long = (1000 - speedProgress * 100).toLong()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = BG
        window.navigationBarColor = SHEET
        cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        camId = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        if (Build.VERSION.SDK_INT >= 33 && camId != null) {
            maxStrength = cm.getCameraCharacteristics(camId!!)
                .get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
            level = maxStrength
        }
        mode = prefs.getInt("mode", 0)
        speedProgress = prefs.getInt("speed", 6)
        timerIdx = prefs.getInt("timer", 0)
        buildUi()
        if (intent?.action == ACTION_TOGGLE) pendingToggle = true
        cm.registerTorchCallback(torchCb, handler)
        updateUi()
        if (intent?.action != ACTION_TOGGLE && prefs.getBoolean("auto", false)) startTorch()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.action == ACTION_TOGGLE) {
            pendingToggle = true
            try { cm.unregisterTorchCallback(torchCb) } catch (_: Exception) {}
            cm.registerTorchCallback(torchCb, handler)
        }
    }

    // ---------- أدوات الواجهة ----------

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }

    private fun text(t: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun styleSeek(s: SeekBar) {
        s.progressTintList = ColorStateList.valueOf(ACCENT)
        s.thumbTintList = ColorStateList.valueOf(ACCENT)
        s.progressBackgroundTintList = ColorStateList.valueOf(FIELD)
    }

    private fun styleChip(v: TextView, active: Boolean) {
        v.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            if (active) { setColor(Color.parseColor("#33FFC107")); setStroke(dp(1), ACCENT) }
            else { setColor(FIELD); setStroke(dp(1), Color.TRANSPARENT) }
        }
        v.setTextColor(if (active) ACCENT else Color.WHITE)
    }

    private fun chip(t: String, onClick: (TextView) -> Unit) = text(t, 14f).apply {
        setPadding(dp(6), dp(13), dp(6), dp(13)); maxLines = 1
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); onClick(this as TextView) }
    }

    private fun sliderRow(title: String, valueView: TextView, seek: SeekBar) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val head = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(text(title, 14f, MUTED).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(valueView)
        addView(head)
        addView(seek)
    }

    private fun buildUi() {
        root = FrameLayout(this).apply {
            setBackgroundColor(BG); layoutDirection = View.LAYOUT_DIRECTION_RTL; fitsSystemWindows = true
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // العنوان
        col.addView(text("الفلاشة", 20f, Color.WHITE, true).apply { setPadding(0, dp(14), 0, 0) },
            LinearLayout.LayoutParams(-1, -2))

        // منطقة الزر الرئيسي
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; minimumHeight = dp(330)
        }
        val stack = FrameLayout(this)
        fun ring(color: Int, size: Int) = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            alpha = 0f
        }.also { stack.addView(it, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER)) }
        ring2 = ring(Color.parseColor("#1AFFC107"), 270)
        ring1 = ring(Color.parseColor("#33FFC107"), 230)
        powerBtn = text("⏻", 76f).apply {
            setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); toggle() }
            setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.93f).scaleY(0.93f).setDuration(80).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(220)
                            .setInterpolator(OvershootInterpolator(3f)).start()
                }
                false
            }
        }
        stack.addView(powerBtn, FrameLayout.LayoutParams(dp(190), dp(190), Gravity.CENTER))
        hero.addView(stack, LinearLayout.LayoutParams(dp(280), dp(280)))
        statusTv = text("", 16f, MUTED).apply { setLineSpacing(0f, 1.2f) }
        hero.addView(statusTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        col.addView(hero, LinearLayout.LayoutParams(-1, 0, 1f))

        // اللوحة السفلية
        val r = dp(28).toFloat()
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(SHEET); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }

        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; background = rounded(BG, 20); setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        modeBtns = modeNames.mapIndexed { i, n ->
            text(n, 15f).apply {
                setPadding(0, dp(11), 0, dp(11))
                setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); setMode(i) }
            }
        }
        modeBtns.forEach { seg.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        sheet.addView(seg, LinearLayout.LayoutParams(-1, -2))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutTransition = LayoutTransition()
        }

        brightValue = text("100%", 14f, ACCENT, true)
        val bSeek = SeekBar(this).apply {
            max = (maxStrength - 1).coerceAtLeast(1); progress = level - 1; styleSeek(this)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    level = p + 1
                    brightValue.text = "${level * 100 / maxStrength}%"
                    if (u && running && mode == 0) setTorch(true)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        brightnessRow = sliderRow("شدة الإضاءة", brightValue, bSeek)
        controls.addView(brightnessRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        speedValue = text("", 14f, ACCENT, true)
        val sSeek = SeekBar(this).apply {
            max = 9; progress = speedProgress; styleSeek(this)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    speedProgress = p; prefs.edit().putInt("speed", p).apply()
                    speedValue.text = when { p <= 2 -> "بطيء"; p <= 6 -> "متوسط"; else -> "سريع" }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        speedValue.text = when { speedProgress <= 2 -> "بطيء"; speedProgress <= 6 -> "متوسط"; else -> "سريع" }
        speedRow = sliderRow("سرعة الوميض", speedValue, sSeek)
        controls.addView(speedRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        morseInput = EditText(this).apply {
            hint = "اكتب كلمة بالإنجليزية، مثل HELP"
            setHintTextColor(MUTED); setTextColor(Color.WHITE); textSize = 16f
            background = rounded(FIELD, 14); setPadding(dp(16), dp(12), dp(16), dp(12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            imeOptions = EditorInfo.IME_ACTION_DONE; setSingleLine(true)
            setText(prefs.getString("morse", "SOS")); gravity = Gravity.CENTER
            setOnEditorActionListener { v, _, _ -> hideKeyboard(v); true }
        }
        controls.addView(morseInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        sheet.addView(controls, LinearLayout.LayoutParams(-1, -2))

        // الشرائح السفلية
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val screenChip = chip("💡 الشاشة") { showScreenLight(true) }.also { styleChip(it, false) }
        timerChip = chip("") {
            timerIdx = (timerIdx + 1) % timerOptions.size
            prefs.edit().putInt("timer", timerIdx).apply()
            handler.removeCallbacks(autoOff); handler.removeCallbacks(tick)
            if (running) scheduleTimer()
            updateUi()
        }
        autoChip = chip("") {
            prefs.edit().putBoolean("auto", !prefs.getBoolean("auto", false)).apply(); updateUi()
        }
        listOf(screenChip, timerChip, autoChip).forEachIndexed { i, c ->
            chips.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        sheet.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        col.addView(sheet, LinearLayout.LayoutParams(-1, -2))

        root.addView(ScrollView(this).apply {
            isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER
            addView(col, ViewGroup.LayoutParams(-1, -2))
        }, FrameLayout.LayoutParams(-1, -1))

        // إضاءة الشاشة
        overlay = FrameLayout(this).apply { visibility = View.GONE }
        colorView = View(this).apply {
            setBackgroundColor(screenColors[0])
            setOnClickListener {
                colorIdx = (colorIdx + 1) % screenColors.size
                setBackgroundColor(screenColors[colorIdx])
            }
        }
        overlay.addView(colorView, FrameLayout.LayoutParams(-1, -1))
        overlay.addView(text("✕", 26f, Color.DKGRAY).apply {
            background = rounded(Color.parseColor("#66FFFFFF"), 24)
            setOnClickListener { showScreenLight(false) }
        }, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(40); marginEnd = dp(16)
        })
        overlay.addView(text("اضغط لتغيير اللون", 14f, Color.DKGRAY),
            FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = dp(48) })
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        setContentView(root, ViewGroup.LayoutParams(-1, -1))
    }

    private fun hideKeyboard(v: View) {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
        v.clearFocus()
    }

    private fun showScreenLight(show: Boolean) {
        overlay.visibility = if (show) View.VISIBLE else View.GONE
        val lp = window.attributes
        lp.screenBrightness = if (show) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
    }

    // ---------- المنطق ----------

    private fun setMode(m: Int) {
        mode = m; prefs.edit().putInt("mode", m).apply()
        if (running) { handler.removeCallbacksAndMessages(null); startTorch() } else updateUi()
    }

    private fun toggle() { if (running) stopTorch() else startTorch() }

    private fun scheduleTimer() {
        val min = timerOptions[timerIdx]
        if (min > 0) {
            endAt = SystemClock.elapsedRealtime() + min * 60000L
            handler.postDelayed(autoOff, min * 60000L)
            handler.post(tick)
        } else endAt = 0
    }

    private fun startTorch() {
        if (camId == null) { Toast.makeText(this, "لا توجد فلاشة في هذا الجهاز", Toast.LENGTH_SHORT).show(); return }
        handler.removeCallbacksAndMessages(null)
        if (mode == 3) {
            hideKeyboard(morseInput)
            val txt = morseInput.text.toString()
            prefs.edit().putString("morse", txt).apply()
            morse = buildMorse(txt)
            if (morse.isEmpty()) {
                Toast.makeText(this, "اكتب حروفًا إنجليزية أو أرقامًا", Toast.LENGTH_SHORT).show(); return
            }
        }
        running = true
        step = 0; phase = false
        if (mode == 0) { loopActive = false; setTorch(true) }
        else { loopActive = true; handler.post(loop) }
        scheduleTimer()
        updateUi()
    }

    private fun stopTorch() {
        running = false; loopActive = false; lit = false; endAt = 0
        handler.removeCallbacksAndMessages(null)
        setTorch(false)
        updateUi()
    }

    private fun setTorch(on: Boolean) {
        val id = camId ?: return
        try {
            if (on && mode == 0 && Build.VERSION.SDK_INT >= 33 && maxStrength > 1)
                cm.turnOnTorchWithStrengthLevel(id, level)
            else cm.setTorchMode(id, on)
            lit = on
            if (loopActive) refreshButton()
        } catch (e: Exception) {
            Toast.makeText(this, "تعذّر تشغيل الفلاشة، قد تكون الكاميرا مستخدمة", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- العرض ----------

    private fun refreshButton() {
        val on = if (loopActive) lit else running
        powerBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (on) setColor(ACCENT) else { setColor(FIELD); setStroke(dp(3), Color.parseColor("#33FFFFFF")) }
        }
        powerBtn.setTextColor(if (on) BG else MUTED)
        ring1.animate().alpha(if (on) 1f else 0f).setDuration(if (loopActive) 60 else 300).start()
        ring2.animate().alpha(if (on) 1f else 0f).setDuration(if (loopActive) 60 else 300).start()

        if (running && !loopActive) {
            if (pulse == null) {
                pulse = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 1500; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE
                    addUpdateListener {
                        val v = it.animatedValue as Float
                        ring1.scaleX = 1f + 0.05f * v; ring1.scaleY = ring1.scaleX
                        ring2.scaleX = 1f + 0.10f * v; ring2.scaleY = ring2.scaleX
                    }
                    start()
                }
            }
        } else {
            pulse?.cancel(); pulse = null
            ring1.scaleX = 1f; ring1.scaleY = 1f; ring2.scaleX = 1f; ring2.scaleY = 1f
        }
    }

    private fun updateStatus() {
        statusTv.text = when {
            camId == null -> "لا توجد فلاشة في هذا الجهاز"
            running -> {
                var s = "تعمل · " + modeNames[mode]
                if (endAt > 0) {
                    val left = ((endAt - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
                    s += "\nتتوقف بعد %02d:%02d".format(left / 60, left % 60)
                }
                s
            }
            else -> "متوقفة\nاضغط للتشغيل"
        }
        statusTv.setTextColor(if (running) ACCENT else MUTED)
    }

    private fun updateUi() {
        val target = if (running) BG_ON else BG
        if (target != curBg) {
            ObjectAnimator.ofArgb(root, "backgroundColor", curBg, target).setDuration(350).start()
            curBg = target
        }
        refreshButton()
        updateStatus()
        modeBtns.forEachIndexed { i, b ->
            val sel = i == mode
            b.background = if (sel) rounded(ACCENT, 16) else null
            b.setTextColor(if (sel) BG else Color.WHITE)
            b.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        brightnessRow.visibility =
            if (mode == 0 && Build.VERSION.SDK_INT >= 33 && maxStrength > 1) View.VISIBLE else View.GONE
        brightValue.text = "${level * 100 / maxStrength}%"
        speedRow.visibility = if (mode == 1) View.VISIBLE else View.GONE
        morseInput.visibility = if (mode == 3) View.VISIBLE else View.GONE
        val t = timerOptions[timerIdx]
        timerChip.text = "⏱ " + if (t == 0) "بدون مؤقت" else "$t دقيقة"
        styleChip(timerChip, t > 0)
        val auto = prefs.getBoolean("auto", false)
        autoChip.text = "⚡ تلقائي"
        styleChip(autoChip, auto)
    }

    override fun onStop() {
        super.onStop()
        if (loopActive) stopTorch()
    }

    override fun onDestroy() {
        super.onDestroy()
        pulse?.cancel()
        try { cm.unregisterTorchCallback(torchCb) } catch (_: Exception) {}
        if (isFinishing && running && timerOptions[timerIdx] > 0) setTorch(false)
    }
}
