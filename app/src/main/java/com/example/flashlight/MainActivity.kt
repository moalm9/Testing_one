package com.example.flashlight

import android.content.Context
import android.graphics.Color
import android.hardware.camera2.CameraManager
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private var isOn = false
    private lateinit var cameraManager: CameraManager
    private var cameraId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        cameraId = cameraManager.cameraIdList.firstOrNull {
            cameraManager.getCameraCharacteristics(it)
                .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }

        val button = Button(this).apply {
            text = "تشغيل"
            textSize = 22f
            setOnClickListener { toggle(this) }
        }
        setContentView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#111111"))
            addView(button, LinearLayout.LayoutParams(500, 500))
        })
    }

    private fun toggle(button: Button) {
        val id = cameraId ?: run {
            Toast.makeText(this, "لا توجد فلاشة في هذا الجهاز", Toast.LENGTH_SHORT).show()
            return
        }
        isOn = !isOn
        cameraManager.setTorchMode(id, isOn)
        button.text = if (isOn) "إيقاف" else "تشغيل"
    }

    override fun onStop() {
        super.onStop()
        if (isOn) { cameraId?.let { cameraManager.setTorchMode(it, false) }; isOn = false }
    }
}
