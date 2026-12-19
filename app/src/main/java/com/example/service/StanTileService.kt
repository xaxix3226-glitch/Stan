package com.example.service

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.example.R
import com.example.data.StanPreferences

@RequiresApi(Build.VERSION_CODES.N)
class StanTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val prefs = StanPreferences(this)
        val currentlyActive = prefs.isMonitoringEnabled() && !prefs.isPaused()
        val shouldEnable = !currentlyActive

        prefs.setMonitoringEnabled(shouldEnable)
        if (shouldEnable) {
            prefs.setPauseUntil(0L) // Clear pause if any
            ScreenshotMonitorService.start(this)
        } else {
            ScreenshotMonitorService.stop(this)
        }
        updateTileState()
        com.example.widget.StanAppWidgetProvider.updateAllWidgets(this)
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val prefs = StanPreferences(this)
        val isMonitoring = prefs.isMonitoringEnabled() && !prefs.isPaused()

        tile.state = if (isMonitoring) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Stan Monitor"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_stan)
        tile.contentDescription = if (isMonitoring) "Stan is monitoring screenshots" else "Stan monitoring is off"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (isMonitoring) "Active" else "Off"
        }
        tile.updateTile()
    }

    companion object {
        fun requestTileUpdate(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    requestListeningState(
                        context.applicationContext,
                        ComponentName(context.applicationContext, StanTileService::class.java)
                    )
                } catch (_: Exception) {}
            }
        }
    }
}
