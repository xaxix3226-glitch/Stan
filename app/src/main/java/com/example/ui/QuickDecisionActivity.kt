package com.example.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import com.example.security.PinLockManager
import com.example.service.NotificationActionReceiver
import com.example.service.StanNotificationHelper
import com.example.ui.components.QuickDecisionPopupContent
import com.example.ui.theme.StanTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class QuickDecisionActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        handleIntent(intent)

        setContent {
            StanTheme {
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                val currentRecordId by DecisionQueueManager.activeRecordIdFlow.collectAsState()
                val refreshTrigger by DecisionQueueManager.refreshTriggerFlow.collectAsState()
                val remainingQueueCount by DecisionQueueManager.queueCountFlow.collectAsState()
                val stanPrefs = remember { StanPreferences(context) }
                val isPrivacyMode by stanPrefs.privacyModeFlow.collectAsState()
                val pinState by PinLockManager.stateFlow.collectAsState()
                val protectWindow = isPrivacyMode || pinState.isPinEnabled

                LaunchedEffect(protectWindow) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        setRecentsScreenshotEnabled(!protectWindow)
                    } else {
                        if (protectWindow) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        }
                    }
                }

                var record by remember { mutableStateOf<ScreenshotRecord?>(null) }
                var hasInitialized by remember { mutableStateOf(false) }

                val dismissPopup: () -> Unit = {
                    val active = record
                    if (active != null && active.createdByStan && active.status == ScreenshotStatus.WAITING_FOR_USER) {
                        val appContext = context.applicationContext
                        val targetId = active.id
                        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                            NotificationActionReceiver.applyRetentionDecision(
                                context = appContext,
                                recordId = targetId,
                                retention = com.example.data.RetentionType.KEEP
                            )
                            StanNotificationHelper.cancelDecisionNotification(
                                appContext,
                                StanNotificationHelper.decisionNotificationId(targetId)
                            )
                        }
                    }
                    DecisionQueueManager.clearQueue()
                    if (!isFinishing && !isDestroyed) {
                        finish()
                    }
                }

                BackHandler { dismissPopup() }

                LaunchedEffect(currentRecordId, refreshTrigger) {
                    val id = currentRecordId
                    if (id != null && id != -1L) {
                        hasInitialized = true
                        val loaded = withContext(Dispatchers.IO) {
                            StanDatabase.getDatabase(context).screenshotDao().getById(id)
                        }
                        if (loaded == null || loaded.status != ScreenshotStatus.WAITING_FOR_USER) {
                            record = null
                            DecisionQueueManager.advanceQueue()
                        } else {
                            record = loaded
                        }
                    } else if (hasInitialized && currentRecordId == null) {
                        if (!isFinishing && !isDestroyed) {
                            finish()
                        }
                    }
                }

                val allowEdit = com.example.data.canOfferEditInPopup(
                    record = record,
                    isLiveDetection = record?.isLiveDetection == true
                )
                QuickDecisionPopupContent(
                    record = record,
                    remainingQueueCount = remainingQueueCount,
                    isPrivacyMode = isPrivacyMode,
                    allowEdit = allowEdit,
                    onApplyDecision = { retention, customDurationMs, customKey ->
                        val targetId = record?.id ?: currentRecordId
                        if (targetId != null && targetId > 0L) {
                            scope.launch(Dispatchers.IO) {
                                NotificationActionReceiver.applyRetentionDecision(
                                    context = context,
                                    recordId = targetId,
                                    retention = retention,
                                    customDurationMs = customDurationMs,
                                    customKey = customKey
                                )
                                val notifId = intent.getIntExtra(StanNotificationHelper.EXTRA_NOTIFICATION_ID, -1)
                                if (notifId != -1) {
                                    StanNotificationHelper.cancelDecisionNotification(context, notifId)
                                } else {
                                    StanNotificationHelper.cancelDecisionNotification(
                                        context,
                                        StanNotificationHelper.decisionNotificationId(targetId)
                                    )
                                }
                                DecisionQueueManager.advanceQueue()
                            }
                        } else {
                            DecisionQueueManager.advanceQueue()
                        }
                    },
                    onDismiss = dismissPopup
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val recordId = intent.getLongExtra(StanNotificationHelper.EXTRA_RECORD_ID, -1L)
        if (recordId != -1L) {
            DecisionQueueManager.presentScreenshot(recordId)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // If no more records are pending, clear state
        if (!DecisionQueueManager.hasPending()) {
            DecisionQueueManager.clearQueue()
        }
    }

    companion object {
        fun launch(context: Context, recordId: Long) {
            if (recordId <= 0L) return
            try {
                DecisionQueueManager.presentScreenshot(recordId)
                val intent = Intent(context, QuickDecisionActivity::class.java).apply {
                    putExtra(StanNotificationHelper.EXTRA_RECORD_ID, recordId)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                StanLogger.e("QuickDecisionActivity", "Failed to launch activity: ${e.message}", e)
            }
        }
    }
}
