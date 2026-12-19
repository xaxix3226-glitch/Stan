package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.example.detection.StanLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ScreenshotDeletionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        StanLogger.i("ScreenshotDeletionReceiver", "Alarm fired for deletion: ${intent?.action}")
        val recordId = intent?.getLongExtra(ScreenshotDeletionScheduler.EXTRA_RECORD_ID, -1L)
        val validId = if (recordId != null && recordId != -1L) recordId else null

        val pendingResult = goAsync()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "Stan:DeletionReceiverWakeLock"
        )
        wakeLock?.acquire(60_000L) // 1 minute safety timeout

        CoroutineScope(Dispatchers.IO).launch {
            try {
                ScreenshotDeletionScheduler.executeDeletions(context, validId)
            } catch (e: Exception) {
                StanLogger.e("ScreenshotDeletionReceiver", "Error during scheduled deletion", e)
            } finally {
                try {
                    if (wakeLock?.isHeld == true) {
                        wakeLock.release()
                    }
                } catch (ignored: Exception) {
                }
                pendingResult.finish()
            }
        }
    }
}
