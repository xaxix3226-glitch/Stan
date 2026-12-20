package com.example.ui

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowInsets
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
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import com.example.detection.StanScanRunner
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
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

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
        if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }
    }

    fun onDestroy() {
        if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
            store.clear()
        }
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
    private val primedRecord = AtomicReference<ScreenshotRecord?>(null)
    @Volatile
    private var lastCardWidthPx: Int = 0
    @Volatile
    private var lastCardHeightPx: Int = 0
    @Volatile
    private var isShowing = false

    private val _isOverlayShowingFlow = MutableStateFlow(false)
    val isOverlayShowingFlow: StateFlow<Boolean> = _isOverlayShowingFlow.asStateFlow()

    /**
     * Caches a freshly inserted record so the overlay draws on its first frame
     * without paying for an extra Room lookup on the critical path.
     */
    fun primeRecord(record: ScreenshotRecord) {
        if (record.id > 0L && record.status == ScreenshotStatus.WAITING_FOR_USER) {
            primedRecord.set(record)
        }
    }

    /**
     * Pre-creates WindowManager, OverlayLifecycleOwner, and ComposeView when monitoring starts
     * so showing the live screenshot pop-up is just adding the pre-built view to the window.
     */
    fun preWarm(context: Context) {
        val appContext = context.applicationContext
        runOnMainSerialized {
            if (isShowing || composeView != null) {
                return@runOnMainSerialized
            }
            if (!canDrawOverlaysSafe(appContext)) {
                return@runOnMainSerialized
            }
            try {
                createOverlayObjectsOnMainThread(appContext)
                StanLogger.d(TAG, "Overlay WindowManager & ComposeView pre-warmed")
            } catch (e: Exception) {
                StanLogger.w(TAG, "Overlay pre-warm failed: ${e.message}")
                cleanupObjectsOnMainThread("prewarm_failed")
            }
        }
    }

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
        // Keep detached pre-warmed view intact when permission is granted and nothing is showing.
        if (isShowing || !overlayAllowed) {
            DecisionQueueManager.clearQueue()
            forceDismiss(appContext, reason)
        } else if (composeView == null && overlayAllowed && StanPreferences(appContext).isMonitoringEnabled()) {
            preWarm(appContext)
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

    private fun createOverlayObjectsOnMainThread(context: Context) {
        if (windowManager == null) {
            windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        }
        val owner = OverlayLifecycleOwner()
        lifecycleOwner = owner

        composeView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)

            setContent {
                StanTheme {
                    val currentRecordId by DecisionQueueManager.activeRecordIdFlow.collectAsState()
                    val refreshTrigger by DecisionQueueManager.refreshTriggerFlow.collectAsState()
                    val remainingQueueCount by DecisionQueueManager.queueCountFlow.collectAsState()
                    val stanPrefs = remember { StanPreferences(context) }
                    val isPrivacyMode by stanPrefs.privacyModeFlow.collectAsState()
                    val positionConfig by stanPrefs.popupPositionFlow.collectAsState()

                    var record by remember {
                        val cached = primedRecord.get()
                        mutableStateOf(
                            if (cached != null && cached.id == currentRecordId && cached.status == ScreenshotStatus.WAITING_FOR_USER) {
                                cached
                            } else {
                                null
                            }
                        )
                    }

                    LaunchedEffect(currentRecordId, refreshTrigger) {
                        if (!isShowing) {
                            return@LaunchedEffect
                        }
                        if (!canDrawOverlaysSafe(context)) {
                            record = null
                            DecisionQueueManager.clearQueue()
                            forceDismiss(context, "permission_revoked")
                            return@LaunchedEffect
                        }

                        val id = currentRecordId
                        if (id != null && id > 0L) {
                            val cached = primedRecord.get()
                            if (cached != null && cached.id == id && cached.status == ScreenshotStatus.WAITING_FOR_USER) {
                                record = cached
                                primedRecord.compareAndSet(cached, null)
                            }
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
                            sizeMode = positionConfig.sizeMode,
                            positionConfig = positionConfig,
                            onCardSizeChanged = { widthPx, heightPx ->
                                updateOverlayPositionOnMainThread(context, widthPx, heightPx, positionConfig)
                            },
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
                                // If the user dismisses the second pop-up for a Stan-created cropped copy
                                // with X, treat it as Keep so it is never deleted without a timer chosen.
                                if (activeRecord.createdByStan && activeRecord.status == ScreenshotStatus.WAITING_FOR_USER) {
                                    val targetId = activeRecord.id
                                    overlayScope.launch {
                                        NotificationActionReceiver.applyRetentionDecision(
                                            context = context,
                                            recordId = targetId,
                                            retention = RetentionType.KEEP
                                        )
                                        val notifId = StanNotificationHelper.decisionNotificationId(targetId)
                                        StanNotificationHelper.cancelDecisionNotification(context, notifId)
                                    }
                                }
                                DecisionQueueManager.clearQueue()
                                forceDismiss(context, "user_dismiss")
                            }
                        )
                    }
                }
            }
        }
    }

    private fun readWindowBoundsAndInsets(context: Context): IntArray {
        val wm = windowManager ?: (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.currentWindowMetrics
            val bounds = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or
                    WindowInsets.Type.navigationBars() or
                    WindowInsets.Type.displayCutout()
            )
            intArrayOf(bounds.width(), bounds.height(), insets.top, insets.bottom)
        } else {
            val dm = context.resources.displayMetrics
            val res = context.resources
            val statusId = res.getIdentifier("status_bar_height", "dimen", "android")
            val navId = res.getIdentifier("navigation_bar_height", "dimen", "android")
            val statusPx = if (statusId > 0) res.getDimensionPixelSize(statusId) else 0
            val navPx = if (navId > 0) res.getDimensionPixelSize(navId) else 0
            intArrayOf(dm.widthPixels, dm.heightPixels, statusPx, navPx)
        }
    }

    private fun buildLayoutParams(
        context: Context,
        cardWidthPx: Int = lastCardWidthPx,
        cardHeightPx: Int = lastCardHeightPx,
        configOverride: PopupPositionConfig? = null
    ): WindowManager.LayoutParams {
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val config = configOverride ?: StanPreferences(context).getPopupPositionConfig()
        val density = context.resources.displayMetrics.density
        val bounds = readWindowBoundsAndInsets(context)
        val screenW = bounds[0]
        val screenH = bounds[1]
        val topInset = bounds[2]
        val bottomInset = bounds[3]

        val edgeMarginPx = (PopupPositionMath.EDGE_MARGIN_DP * density).roundToInt()
        val previewClearancePx = (PopupPositionMath.SCREENSHOT_PREVIEW_CLEARANCE_DP * density).roundToInt()
        val estCardW = if (cardWidthPx > 0) {
            cardWidthPx
        } else {
            minOf(screenW - (edgeMarginPx * 2), (config.sizeMode.maxWidthDp * density).roundToInt())
                .coerceAtLeast(1)
        }
        val estCardH = if (cardHeightPx > 0) {
            cardHeightPx
        } else {
            (420f * density).roundToInt().coerceAtMost((screenH - topInset - bottomInset).coerceAtLeast(1))
        }

        val layout = PopupPositionMath.computeLayout(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            topInsetPx = topInset,
            bottomInsetPx = bottomInset,
            cardWidthPx = estCardW,
            cardHeightPx = estCardH,
            fractionX = config.fractionX,
            fractionY = config.fractionY,
            avoidSystemScreenshotPreview = config.avoidSystemScreenshotPreview,
            screenshotPreviewClearancePx = previewClearancePx,
            edgeMarginPx = edgeMarginPx
        )

        val centeredHorizontally = abs(config.fractionX - 0.5f) < 0.015f
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (centeredHorizontally) {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = 0
            } else {
                gravity = Gravity.TOP or Gravity.START
                x = layout.leftPx
            }
            y = layout.windowYOffsetPx
        }
    }

    private fun updateOverlayPositionOnMainThread(
        context: Context,
        cardWidthPx: Int,
        cardHeightPx: Int,
        config: PopupPositionConfig
    ) {
        if (cardWidthPx <= 0 || cardHeightPx <= 0) return
        lastCardWidthPx = cardWidthPx
        lastCardHeightPx = cardHeightPx
        val view = composeView ?: return
        if (!isShowing || !view.isAttachedToWindow) return
        try {
            val nextParams = buildLayoutParams(context, cardWidthPx, cardHeightPx, config)
            val currentParams = view.layoutParams as? WindowManager.LayoutParams
            if (currentParams == null ||
                currentParams.gravity != nextParams.gravity ||
                currentParams.x != nextParams.x ||
                currentParams.y != nextParams.y
            ) {
                windowManager?.updateViewLayout(view, nextParams)
            }
        } catch (e: Exception) {
            StanLogger.w(TAG, "Error repositioning overlay: ${e.message}")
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
                StanScanRunner.markOverlayShown(activeId)
            } catch (e: Exception) {
                StanLogger.w(TAG, "Error updating overlay layout: ${e.message}")
            }
            return
        }

        // Reuse pre-warmed WindowManager + ComposeView if available and unattached; otherwise create fresh.
        if (isShowing || (composeView != null && composeView?.isAttachedToWindow == true)) {
            removeViewOnMainThread("cleanup_before_show")
        }

        try {
            if (composeView == null || lifecycleOwner == null || windowManager == null) {
                createOverlayObjectsOnMainThread(context)
            }
            lifecycleOwner?.onResume()
            val view = composeView ?: throw IllegalStateException("Overlay ComposeView unavailable")
            val params = buildLayoutParams(context)

            windowManager?.addView(view, params)
            isShowing = true
            _isOverlayShowingFlow.value = true
            StanScanRunner.markOverlayShown(activeId)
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

    private fun cleanupObjectsOnMainThread(reason: String) {
        composeView = null
        lifecycleOwner?.onDestroy()
        lifecycleOwner = null
        isShowing = false
        _isOverlayShowingFlow.value = false
        StanLogger.d(TAG, "Overlay objects cleaned up (reason=$reason)")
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
            primedRecord.set(null)
            if (hadView) {
                StanLogger.i(TAG, "Overlay removed (reason=$reason)")
            }
        }
    }

    fun isOverlayShowing(): Boolean = isShowing && composeView != null && composeView?.isAttachedToWindow == true
}
