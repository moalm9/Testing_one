package com.example.flashlight

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.content.res.ColorStateList

class MainActivity : Activity() {
    private val BG = Color.parseColor("#16161D")
    private val CARD = Color.parseColor("#262631")
    private val ACCENT = Color.parseColor("#FFC107")

    private lateinit var cm: CameraManager
    private var camId: String? = null
    private var maxStrength = 1
    private var level = 1
    private var mode = 0            // 0 ثابت، 1 وميض، 2 SOS
    private var speedProgress = 6
    private var timerIdx = 0
    private val timerOptions = intArrayOf(0, 5, 10, 30, 60)
    private var running = false
    private var loopActive = false
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var powerBtn: TextView
    private lateinit var statusTv: TextView
    private lateinit var modeBtns: List<TextView>
    private lateinit var brightnessRow: LinearLayout
    private lateinit var speedRow: LinearLayout
    private lateinit var timerBtn: TextView
    private lateinit var overlay: View
    private val prefs by lazy { getSharedPreferences("flash", MODE_PRIVATE) }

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
                val s = sos[step % sos.size]; step++
                setTorch(s.first)
                handler.postDelayed(this, s.second)
            }
        }
    }
    private val autoOff = Runnable { stopTorch() }

    private val torchCb = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId != camId || loopActive) return
            if (enabled != running) { running = enabled; handler.post { updateUi() } }
        }
    }

    private fun speedMs(): Long = (1000 - speedProgress * 100).toLong()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
        cm.registerTorchCallback(torchCb, handler)
        updateUi()
    }

    private fun roundBg(color: Int, radius: Int = 16) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }

    private fun label(text: String, size: Float = 16f, color: Int = Color.WHITE) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color); gravity = Gravity.CENTER
    }

    private fun styleSeek(s: SeekBar) {
        s.progressTintList = ColorStateList.valueOf(ACCENT)
        s.thumbTintList = ColorStateList.valueOf(ACCENT)
    }

    private fun buildUi() {
        val root = FrameLayout(this)
        root.setBackgroundColor(BG)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        root.fitsSystemWindows = true

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        col.addView(label("الفلاشة", 26f).apply { typeface = Typeface.DEFAULT_BOLD },
            LinearLayout.LayoutParams(-1, -2))

        powerBtn = label("⏻", 84f).apply {
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); toggle() }
        }
        col.addView(powerBtn, LinearLayout.LayoutParams(dp(190), dp(190)).apply {
            topMargin = dp(24); bottomMargin = dp(8)
        })
        statusTv = label("", 16f, Color.LTGRAY)
        col.addView(statusTv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(20) })

        val modes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val names = listOf("ثابت", "وميض", "SOS")
        modeBtns = names.mapIndexed { i, n ->
            label(n, 16f).apply {
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { setMode(i) }
            }
        }
        modeBtns.forEachIndexed { i, b ->
            modes.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (i > 0) marginStart = dp(8)
            })
        }
        col.addView(modes, LinearLayout.LayoutParams(-1, -2))

        brightnessRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = roundBg(CARD)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            addView(label("شدة الإضاءة", 14f, Color.LTGRAY))
            addView(SeekBar(this@MainActivity).apply {
                max = (maxStrength - 1).coerceAtLeast(1); progress = level - 1
                styleSeek(this)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                        level = p + 1
                        if (u && running && mode == 0) setTorch(true)
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
        }
        col.addView(brightnessRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        speedRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = roundBg(CARD)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            addView(label("سرعة الوميض", 14f, Color.LTGRAY))
            addView(SeekBar(this@MainActivity).apply {
                max = 9; progress = speedProgress; styleSeek(this)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                        speedProgress = p; prefs.edit().putInt("speed", p).apply()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
        }
        col.addView(speedRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        timerBtn = label("", 16f).apply {
            background = roundBg(CARD); setPadding(0, dp(14), 0, dp(14))
            setOnClickListener {
                timerIdx = (timerIdx + 1) % timerOptions.size
                prefs.edit().putInt("timer", timerIdx).apply()
                handler.removeCallbacks(autoOff)
                if (running && timerOptions[timerIdx] > 0)
                    handler.postDelayed(autoOff, timerOptions[timerIdx] * 60000L)
                updateUi()
            }
        }
        col.addView(timerBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        val screenBtn = label("💡 إضاءة الشاشة", 16f).apply {
            background = roundBg(CARD); setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { showScreenLight(true) }
        }
        col.addView(screenBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        overlay = label("اضغط للإغلاق", 18f, Color.GRAY).apply {
            setBackgroundColor(Color.WHITE); visibility = View.GONE
            setOnClickListener { showScreenLight(false) }
        }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        setContentView(root, ViewGroup.LayoutParams(-1, -1))
    }

    private fun showScreenLight(show: Boolean) {
        overlay.visibility = if (show) View.VISIBLE else View.GONE
        val lp = window.attributes
        lp.screenBrightness = if (show) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
    }

    private fun setMode(m: Int) {
        mode = m; prefs.edit().putInt("mode", m).apply()
        if (running) { handler.removeCallbacks(loop); startTorch() } else updateUi()
    }

    private fun toggle() { if (running) stopTorch() else startTorch() }

    private fun startTorch() {
        if (camId == null) { Toast.makeText(this, "لا توجد فلاشة في هذا الجهاز", Toast.LENGTH_SHORT).show(); return }
        handler.removeCallbacksAndMessages(null)
        running = true
        step = 0; phase = false
        if (mode == 0) { loopActive = false; setTorch(true) }
        else { loopActive = true; handler.post(loop) }
        if (timerOptions[timerIdx] > 0) handler.postDelayed(autoOff, timerOptions[timerIdx] * 60000L)
        updateUi()
    }

    private fun stopTorch() {
        running = false; loopActive = false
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
        } catch (e: Exception) {
            Toast.makeText(this, "تعذّر تشغيل الفلاشة، قد تكون الكاميرا مستخدمة", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateUi() {
        powerBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (running) { setColor(ACCENT); setStroke(dp(10), Color.parseColor("#66FFC107")) }
            else { setColor(CARD); setStroke(dp(10), Color.parseColor("#22FFFFFF")) }
        }
        powerBtn.setTextColor(if (running) BG else Color.GRAY)
        statusTv.text = when {
            camId == null -> "لا توجد فلاشة في هذا الجهاز"
            running -> "تعمل"
            else -> "متوقفة · اضغط للتشغيل"
        }
        modeBtns.forEachIndexed { i, b ->
            val sel = i == mode
            b.background = roundBg(if (sel) ACCENT else CARD)
            b.setTextColor(if (sel) BG else Color.WHITE)
            b.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        brightnessRow.visibility =
            if (mode == 0 && Build.VERSION.SDK_INT >= 33 && maxStrength > 1) View.VISIBLE else View.GONE
        speedRow.visibility = if (mode == 1) View.VISIBLE else View.GONE
        val t = timerOptions[timerIdx]
        timerBtn.text = "⏱ إيقاف تلقائي: " + if (t == 0) "بدون" else "$t دقيقة"
    }

    override fun onStop() {
        super.onStop()
        if (loopActive) stopTorch()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { cm.unregisterTorchCallback(torchCb) } catch (_: Exception) {}
        if (isFinishing && running && timerOptions[timerIdx] > 0) setTorch(false)
    }
}
