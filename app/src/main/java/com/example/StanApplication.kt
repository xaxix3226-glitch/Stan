package com.example

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.StrictMode
import androidx.core.content.ContextCompat
import com.example.detection.MainThreadWatchdog
import com.example.detection.StanLogger
import com.example.ui.DecisionQueueManager
import com.example.ui.QuickDecisionOverlayManager

class StanApplication : Application() {

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                StanLogger.i("StanApplication", "Screen turned off; locking previews & dismissing any active overlay")
                com.example.security.PinLockManager.onScreenOff()
                DecisionQueueManager.clearQueue()
                QuickDecisionOverlayManager.forceDismiss(context, "screen_off")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        // Initialize PIN lock state (always starts locked on cold start)
        com.example.security.PinLockManager.ensureInitialized(this)

        // Failsafe: ensure no orphaned overlay can survive app start
        DecisionQueueManager.clearQueue()
        QuickDecisionOverlayManager.forceDismiss(this, "application_on_create")

        // Wire empty-queue failsafe so clearing/advancing to empty always removes any overlay window
        DecisionQueueManager.setOnQueueEmptyListener {
            QuickDecisionOverlayManager.forceDismiss(this, "queue_empty")
        }

        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectAll()
                    .penaltyLog()
                    .build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectAll()
                    .penaltyLog()
                    .build()
            )
        }

        MainThreadWatchdog.start()

        try {
            ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (e: Exception) {
            StanLogger.w("StanApplication", "Failed to register ACTION_SCREEN_OFF receiver: ${e.message}")
        }
    }
}
