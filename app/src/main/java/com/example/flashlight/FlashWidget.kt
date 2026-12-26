package com.example.flashlight

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews

class FlashWidget : AppWidgetProvider() {
    companion object { const val ACTION_TOGGLE = "com.example.flashlight.WIDGET_TOGGLE" }

    private fun views(ctx: Context, on: Boolean) = RemoteViews(ctx.packageName, R.layout.widget).apply {
        setInt(R.id.w_icon, "setBackgroundResource", if (on) R.drawable.widget_on else R.drawable.widget_off)
        setInt(R.id.w_icon, "setColorFilter", if (on) Color.parseColor("#16161D") else Color.WHITE)
        val pi = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, FlashWidget::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        setOnClickPendingIntent(R.id.w_icon, pi)
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { mgr.updateAppWidget(it, views(ctx, false)) }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACTION_TOGGLE) { super.onReceive(ctx, intent); return }
        val pending = goAsync()
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        if (id == null) { pending.finish(); return }
        val cb = object : CameraManager.TorchCallback() {
            var done = false
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                if (cameraId != id || done) return
                done = true
                cm.unregisterTorchCallback(this)
                try {
                    cm.setTorchMode(id, !enabled)
                    AppWidgetManager.getInstance(ctx)
                        .updateAppWidget(ComponentName(ctx, FlashWidget::class.java), views(ctx, !enabled))
                } catch (_: Exception) {}
                pending.finish()
            }
        }
        cm.registerTorchCallback(cb, Handler(Looper.getMainLooper()))
    }
}
