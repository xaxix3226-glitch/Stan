package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.detection.StanLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DailyDigestReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        StanLogger.d("DailyDigestReceiver", "Daily digest broadcast received: ${intent?.action}")
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                DailyDigestScheduler.handleAlarmOrWake(context.applicationContext)
            } catch (e: Exception) {
                StanLogger.e("DailyDigestReceiver", "Error handling daily digest alarm", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
