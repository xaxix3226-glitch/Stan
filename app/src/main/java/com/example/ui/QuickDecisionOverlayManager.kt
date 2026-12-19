package com.example.ui

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import com.example.service.NotificationActionReceiver
import com.example.service.StanNotificationHelper
import com.example.ui.components.QuickDecisionPopupContent
import com.example.ui.theme.StanTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

class OverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    init {
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    fun onResume() {
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    fun onDestroy() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        store.clear()
    }
}

object QuickDecisionOverlayManager {

    private const val TAG = "QuickDecisionOverlayManager"

    private val opLock = Any()
    private val operationSeq = AtomicLong(0L)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val overlayScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var windowManager: WindowManager? = null
    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    @Volatile
    private var isShowing = false

    private val _isOverlayShowingFlow = MutableStateFlow(false)
    val isOverlayShowingFlow: StateFlow<Boolean> = _isOverlayShowingFlow.asStateFlow()

    fun show(context: Context, reason: String = "requested") {
        val appContext = context.applicationContext
        val seq = synchronized(opLock) {
            if (DecisionQueueManager.activeRecordIdFlow.value == null || DecisionQueueManager.isEmpty()) {
                StanLogger.d(TAG, "show($reason) ignored: queue is empty")
                return
            }
            operationSeq.incrementAndGet()
        }
        runOnMainSerialized {
            if (seq != operationSeq.get()) {
                StanLogger.d(TAG, "show($reason) cancelled by newer operation (seq=$seq)")
                return@runOnMainSerialized
            }
            showOnMainThread(appContext, reason)
        }
    }

    fun dismiss(reason: String = "dismiss") {
        val seq = synchronized(opLock) {
            operationSeq.incrementAndGet()
        }
        runOnMainSerialized {
            if (seq != operationSeq.get()) {
                // If another dismiss ran right after us, let that newer one win; if a show ran, skip.
                return@runOnMainSerialized
            }
            removeViewOnMainThread(reason)
        }
    }

    /**
     * Unconditional failsafe removal used by Application.onCreate, MainActivity.onResume,
     * ACTION_SCREEN_OFF, queue-empty, and overlay permission revocation paths.
     */
    fun forceDismiss(context: Context? = null, reason: String) {
        synchronized(opLock) {
            operationSeq.incrementAndGet()
        }
        runOnMainSerialized {
            if (context != null && windowManager == null) {
                windowManager = context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            }
            removeViewOnMainThread(reason)
        }
    }

    /**
     * Hides the overlay window while EditScreenshotActivity is open without clearing the queue,
     * so cancelling the editor can restore the exact same pop-up.
     */
    fun hideTemporarilyForEditor() {
        synchronized(opLock) {
            operationSeq.incrementAndGet()
        }
        runOnMainSerialized {
            removeViewOnMainThread("edit_screenshot_open")
        }
    }

    fun onHostResumed(context: Context) {
        val appContext = context.applicationContext
        val overlayAllowed = canDrawOverlaysSafe(appContext)
        if (overlayAllowed && StanPreferences(appContext).getPendingEditRecordId() > 0L) {
            StanLogger.d(TAG, "onHostResumed skipped: pending editor recovery active")
            return
        }
        val reason = when {
            !overlayAllowed -> "permission_revoked"
            DecisionQueueManager.isEmpty() -> "main_resume_empty_queue"
            else -> "main_resume"
        }
        if (isShowing || composeView != null || !overlayAllowed) {
            DecisionQueueManager.clearQueue()
            forceDismiss(appContext, reason)
        }
    }

    private fun runOnMainSerialized(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun canDrawOverlaysSafe(context: Context): Boolean {
        return try {
            Settings.canDrawOverlays(context)
        } catch (_: Exception) {
            false
        }
    }

    private fun showOnMainThread(context: Context, reason: String) {
        val activeId = DecisionQueueManager.activeRecordIdFlow.value
        if (activeId == null || activeId <= 0L || DecisionQueueManager.isEmpty()) {
            removeViewOnMainThread("queue_empty")
            return
        }

        if (!canDrawOverlaysSafe(context)) {
            StanLogger.w(TAG, "Overlay permission revoked or missing; removing overlay")
            removeViewOnMainThread("permission_revoked")
            QuickDecisionActivity.launch(context, activeId)
            return
        }

        // If overlay is already active and attached, let state flow update it without stacking a second window.
        if (isShowing && composeView != null && composeView?.isAttachedToWindow == true) {
            StanLogger.d(TAG, "Overlay already shown; updating content for record $activeId (reason=$reason)")
            try {
                windowManager?.updateViewLayout(composeView, composeView?.layoutParams)
            } catch (e: Exception) {
                StanLogger.w(TAG, "Error updating overlay layout: ${e.message}")
            }
            return
        }

        // Tear down any stale detached view before attaching a fresh one.
        if (composeView != null || isShowing) {
            removeViewOnMainThread("cleanup_before_show")
        }

        try {
            windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            lifecycleOwner = OverlayLifecycleOwner().apply {
                onResume()
            }

            composeView = ComposeView(context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setViewTreeLifecycleOwner(lifecycleOwner)
                setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                setViewTreeViewModelStoreOwner(lifecycleOwner)

                setContent {
                    StanTheme {
                        val currentRecordId by DecisionQueueManager.activeRecordIdFlow.collectAsState()
                        val refreshTrigger by DecisionQueueManager.refreshTriggerFlow.collectAsState()
                        val remainingQueueCount by DecisionQueueManager.queueCountFlow.collectAsState()
                        val stanPrefs = remember { StanPreferences(context) }
                        val isPrivacyMode by stanPrefs.privacyModeFlow.collectAsState()

                        var record by remember { mutableStateOf<ScreenshotRecord?>(null) }

                        LaunchedEffect(currentRecordId, refreshTrigger) {
                            if (!canDrawOverlaysSafe(context)) {
                                record = null
                                DecisionQueueManager.clearQueue()
                                forceDismiss(context, "permission_revoked")
                                return@LaunchedEffect
                            }

                            val id = currentRecordId
                            if (id != null && id > 0L) {
                                val loaded = withContext(Dispatchers.IO) {
                                    StanDatabase.getDatabase(context).screenshotDao().getById(id)
                                }
                                if (loaded == null || loaded.status != ScreenshotStatus.WAITING_FOR_USER) {
                                    StanLogger.d(
                                        TAG,
                                        "Record $id missing or status=${loaded?.status}; advancing queue"
                                    )
                                    record = null
                                    DecisionQueueManager.advanceQueue()
                                } else {
                                    record = loaded
                                }
                            } else {
                                record = null
                                forceDismiss(context, "queue_empty")
                            }
                        }

                        val activeRecord = record
                        if (activeRecord != null) {
                            val allowEdit = com.example.data.canOfferEditInPopup(
                                record = activeRecord,
                                isLiveDetection = activeRecord.isLiveDetection
                            )
                            QuickDecisionPopupContent(
                                record = activeRecord,
                                remainingQueueCount = remainingQueueCount,
                                isPrivacyMode = isPrivacyMode,
                                allowEdit = allowEdit,
                                isOverlay = true,
                                onApplyDecision = { retention, customMs, customKey ->
                                    val targetId = activeRecord.id
                                    overlayScope.launch {
                                        NotificationActionReceiver.applyRetentionDecision(
                                            context = context,
                                            recordId = targetId,
                                            retention = retention,
                                            customDurationMs = customMs,
                                            customKey = customKey
                                        )
                                        val notifId = StanNotificationHelper.decisionNotificationId(targetId)
                                        StanNotificationHelper.cancelDecisionNotification(context, notifId)
                                    }
                                    DecisionQueueManager.advanceQueue()
                                },
                                onDismiss = {
                                    DecisionQueueManager.clearQueue()
                                    forceDismiss(context, "user_dismiss")
                                }
                            )
                        }
                    }
                }
            }

            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }

            windowManager?.addView(composeView, params)
            isShowing = true
            _isOverlayShowingFlow.value = true
            StanLogger.i(TAG, "Overlay shown (reason=$reason, recordId=$activeId)")
        } catch (e: Exception) {
            StanLogger.e(TAG, "Failed to add WindowManager overlay (reason=$reason): ${e.message}", e)
            removeViewOnMainThread("add_view_failed")
            val fallbackId = DecisionQueueManager.activeRecordIdFlow.value
            if (fallbackId != null && fallbackId > 0L) {
                QuickDecisionActivity.launch(context, fallbackId)
            }
        }
    }

    private fun removeViewOnMainThread(reason: String) {
        val hadView = isShowing || composeView != null || lifecycleOwner != null
        try {
            val view = composeView
            if (view != null && view.isAttachedToWindow) {
                windowManager?.removeView(view)
            }
        } catch (e: Exception) {
            StanLogger.w(TAG, "Error removing view from WindowManager (reason=$reason): ${e.message}")
        } finally {
            composeView = null
            lifecycleOwner?.onDestroy()
            lifecycleOwner = null
            isShowing = false
            _isOverlayShowingFlow.value = false
            if (hadView) {
                StanLogger.i(TAG, "Overlay removed (reason=$reason)")
            }
        }
    }

    fun isOverlayShowing(): Boolean = isShowing && composeView != null && composeView?.isAttachedToWindow == true
}
