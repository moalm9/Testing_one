package com.example.flashlight

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class FlashlightTile : TileService() {
    private lateinit var cm: CameraManager
    private var id: String? = null
    private var on = false

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == id) { on = enabled; refresh() }
        }
    }

    override fun onStartListening() {
        cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        cm.registerTorchCallback(callback, null)
        refresh()
    }

    override fun onStopListening() {
        try { cm.unregisterTorchCallback(callback) } catch (_: Exception) {}
    }

    override fun onClick() {
        val cam = id ?: return
        try { cm.setTorchMode(cam, !on) } catch (_: Exception) {}
    }

    private fun refresh() {
        val tile = qsTile ?: return
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "الفلاشة"
        tile.updateTile()
    }
}
