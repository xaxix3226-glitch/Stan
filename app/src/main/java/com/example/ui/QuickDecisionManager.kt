package com.example.ui

import android.content.Context
import android.provider.Settings
import com.example.detection.StanLogger

object QuickDecisionManager {

    fun showDecisionPopup(context: Context, recordId: Long) {
        if (recordId <= 0L) return
        StanLogger.i("QuickDecisionManager", "showDecisionPopup invoked for record $recordId")
        DecisionQueueManager.presentScreenshot(recordId)

        if (Settings.canDrawOverlays(context)) {
            StanLogger.i("QuickDecisionManager", "Overlay permission active. Showing WindowManager overlay.")
            QuickDecisionOverlayManager.show(context, reason = "live_capture")
        } else {
            StanLogger.i("QuickDecisionManager", "Overlay permission not granted. Launching QuickDecisionActivity.")
            QuickDecisionActivity.launch(context, recordId)
        }
    }
}
