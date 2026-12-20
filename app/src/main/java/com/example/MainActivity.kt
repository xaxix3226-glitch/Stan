package com.example

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPermissionManager
import com.example.data.StanPreferences
import android.content.Intent
import com.example.security.PinLockManager
import com.example.service.ScreenshotMonitorService
import com.example.service.StanCleanupWorker
import com.example.service.StanNotificationHelper
import com.example.ui.CaptureListGroup
import com.example.ui.PauseOption
import com.example.ui.QuickDecisionManager
import com.example.ui.QuickDecisionOverlayManager
import com.example.ui.StanViewModel
import com.example.ui.components.PinDialogMode
import com.example.ui.components.PinLockDialog
import com.example.ui.screens.CaptureViewerScreen
import com.example.ui.screens.CategoryListScreen
import com.example.ui.screens.CleanedStatsScreen
import com.example.ui.screens.MainScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PopupPositionDemoScreen
import com.example.ui.screens.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import com.example.ui.theme.StanTheme

class MainActivity : FragmentActivity() {

    private val viewModel: StanViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDeepLinkIntent(intent)

        setContent {
            StanTheme {
                val context = LocalContext.current
                val lifecycleOwner = LocalLifecycleOwner.current
                val uiState by viewModel.uiState.collectAsState()
                val allScreenshots by viewModel.allScreenshots.collectAsState()
                val cleanedSummary by viewModel.cleanedSummaryFlow.collectAsState()
                val weeklyCleanedBars by viewModel.weeklyCleanedBarsFlow.collectAsState()
                val permissionDiagnosis by viewModel.permissionDiagnosis.collectAsState()
                val pinState by PinLockManager.stateFlow.collectAsState()
                val protectWindow = uiState.isPrivacyModeEnabled || pinState.isPinEnabled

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

                var pendingDeleteRecord by remember { mutableStateOf<ScreenshotRecord?>(null) }
                var pendingBulkDeleteCount by remember { mutableIntStateOf(0) }
                var userInitiatedStorageFix by remember { mutableStateOf(false) }
                var showUnlockDialog by remember { mutableStateOf(false) }
                var pendingUnlockAction by remember { mutableStateOf<(() -> Unit)?>(null) }

                fun runWithPinCheck(action: () -> Unit) {
                    if (PinLockManager.requiresUnlock(context)) {
                        pendingUnlockAction = action
                        showUnlockDialog = true
                    } else {
                        action()
                    }
                }

                val storagePermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    viewModel.refreshPermissions()
                    if (StanPermissionManager.hasStorageReadPermission(context)) {
                        userInitiatedStorageFix = false
                        viewModel.catchUpScan()
                        if (uiState.isMonitoringEnabled) {
                            ScreenshotMonitorService.start(context)
                        }
                    } else if (userInitiatedStorageFix) {
                        userInitiatedStorageFix = false
                        val required = StanPermissionManager.getRequiredStoragePermissions()
                        val canShowRationale = required.any { perm ->
                            ActivityCompat.shouldShowRequestPermissionRationale(this@MainActivity, perm)
                        }
                        if (!canShowRationale) {
                            StanPermissionManager.launchAppSettings(context)
                        }
                    }
                }

                fun launchStoragePermissionFix() {
                    userInitiatedStorageFix = true
                    storagePermissionLauncher.launch(StanPermissionManager.getRequiredStoragePermissions())
                }

                fun requestSingleDelete(record: ScreenshotRecord) {
                    if (uiState.showDeletionConfirmation) {
                        pendingDeleteRecord = record
                    } else {
                        viewModel.deleteNow(record)
                    }
                }

                fun requestBulkDelete() {
                    val count = uiState.bulkSelection.size
                    if (uiState.showDeletionConfirmation && count > 0) {
                        pendingBulkDeleteCount = count
                    } else {
                        viewModel.bulkDeleteNow()
                    }
                }

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> {
                                PinLockManager.checkUnlockExpiry()
                                QuickDecisionOverlayManager.onHostResumed(context)
                                viewModel.refreshPermissions()
                            }
                            Lifecycle.Event.ON_STOP -> {
                                if (!isChangingConfigurations) {
                                    PinLockManager.onAppBackgrounded()
                                }
                            }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                LaunchedEffect(Unit) {
                    withContext(Dispatchers.IO) {
                        StanCleanupWorker.schedulePeriodicWork(context)
                    }
                }

                LaunchedEffect(uiState.isOnboardingCompleted) {
                    if (uiState.isOnboardingCompleted && !StanPermissionManager.hasStorageReadPermission(context)) {
                        userInitiatedStorageFix = false
                        storagePermissionLauncher.launch(StanPermissionManager.getRequiredStoragePermissions())
                    }
                }

                LaunchedEffect(uiState.isOnboardingCompleted, uiState.isMonitoringEnabled) {
                    if (uiState.isOnboardingCompleted && uiState.isMonitoringEnabled) {
                        ScreenshotMonitorService.start(context)
                    }
                }

                // If the app was killed while EditScreenshotActivity was open, re-show the pop-up
                // for that record as long as it is still WAITING_FOR_USER (nothing edited or deleted).
                LaunchedEffect(uiState.isOnboardingCompleted) {
                    if (!uiState.isOnboardingCompleted) return@LaunchedEffect
                    val pendingId = withContext(Dispatchers.IO) {
                        val prefs = StanPreferences(context)
                        val id = prefs.getPendingEditRecordId()
                        if (id > 0L) {
                            val record = StanDatabase.getDatabase(context).screenshotDao().getById(id)
                            prefs.clearPendingEditRecordId()
                            if (record != null && record.status == ScreenshotStatus.WAITING_FOR_USER) {
                                id
                            } else {
                                -1L
                            }
                        } else {
                            -1L
                        }
                    }
                    if (pendingId > 0L) {
                        QuickDecisionManager.showDecisionPopup(context, pendingId)
                    }
                }

                if (!uiState.isOnboardingCompleted) {
                    OnboardingScreen(
                        onComplete = { viewModel.completeOnboarding() }
                    )
                } else {
                    if (pendingDeleteRecord != null || pendingBulkDeleteCount > 0) {
                        val isBulk = pendingBulkDeleteCount > 0
                        val targetRecord = pendingDeleteRecord
                        AlertDialog(
                            onDismissRequest = {
                                pendingDeleteRecord = null
                                pendingBulkDeleteCount = 0
                            },
                            containerColor = StanSurface,
                            shape = RoundedCornerShape(18.dp),
                            title = {
                                Text(
                                    text = if (isBulk) "Delete $pendingBulkDeleteCount Captures Now?" else "Delete Capture Now?",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StanTextPrimary
                                )
                            },
                            text = {
                                Text(
                                    text = if (isBulk) {
                                        "Permanently delete the $pendingBulkDeleteCount selected captures from device storage?"
                                    } else {
                                        "Permanently delete \"${targetRecord?.displayName ?: "this capture"}\" from device storage?"
                                    },
                                    fontSize = 13.sp,
                                    color = StanTextSecondary,
                                    lineHeight = 19.sp
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        val single = pendingDeleteRecord
                                        val bulk = pendingBulkDeleteCount > 0
                                        pendingDeleteRecord = null
                                        pendingBulkDeleteCount = 0
                                        if (bulk) {
                                            viewModel.bulkDeleteNow()
                                        } else if (single != null) {
                                            viewModel.deleteNow(single)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = StanRed,
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("confirm_delete_dialog_btn")
                                ) {
                                    Text("Delete Now", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        pendingDeleteRecord = null
                                        pendingBulkDeleteCount = 0
                                    }
                                ) {
                                    Text("Cancel", color = StanTextMuted, fontSize = 13.sp)
                                }
                            }
                        )
                    }

                    if (showUnlockDialog) {
                        PinLockDialog(
                            mode = PinDialogMode.UNLOCK,
                            onDismiss = {
                                showUnlockDialog = false
                                pendingUnlockAction = null
                            },
                            onSuccess = {
                                val nextAction = pendingUnlockAction
                                showUnlockDialog = false
                                pendingUnlockAction = null
                                nextAction?.invoke()
                            }
                        )
                    }

                    val activeRouteKey = when {
                        uiState.viewingRecordId != null -> "viewer_${uiState.viewingRecordId}"
                        uiState.isPositionDemoOpen -> "position_demo"
                        uiState.isSettingsOpen -> "settings"
                        uiState.isCleanedStatsOpen -> "cleaned_stats"
                        uiState.activeListGroup != null -> "group_${uiState.activeListGroup!!.name}"
                        else -> "home"
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(StanBackground)
                    ) {
                        AnimatedContent(
                            targetState = activeRouteKey,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "stan_screen_transition"
                        ) { route ->
                            when {
                                route.startsWith("viewer_") -> {
                                    val viewerRecord = allScreenshots.firstOrNull { it.id == uiState.viewingRecordId }
                                    if (viewerRecord != null) {
                                        CaptureViewerScreen(
                                            record = viewerRecord,
                                            popupPresets = uiState.popupPresets,
                                            isPrivacyMode = uiState.isPrivacyModeEnabled,
                                            onTogglePrivacyMode = {
                                                if (uiState.isPrivacyModeEnabled) {
                                                    runWithPinCheck { viewModel.togglePrivacyMode() }
                                                } else {
                                                    viewModel.togglePrivacyMode()
                                                }
                                            },
                                            onSetRetention = { id, ret -> viewModel.setRetention(id, ret) },
                                            onCustomRetention = { id, ms, key -> viewModel.setCustomRetention(id, ms, key) },
                                            onKeep = { id -> viewModel.setRetention(id, RetentionType.KEEP) },
                                            onDeleteNow = { rec -> requestSingleDelete(rec) },
                                            onBack = { viewModel.closeViewer() },
                                            onRequirePinUnlock = { action -> runWithPinCheck(action) }
                                        )
                                    } else {
                                        LaunchedEffect(Unit) { viewModel.closeViewer() }
                                    }
                                }
                                route == "position_demo" -> {
                                    PopupPositionDemoScreen(
                                        initialConfig = uiState.popupPositionConfig,
                                        onSave = { config -> viewModel.savePopupPositionConfig(config) },
                                        onBack = { viewModel.closePositionDemo() }
                                    )
                                }
                                route == "settings" -> {
                                    SettingsScreen(
                                        uiState = uiState,
                                        permissionDiagnosis = permissionDiagnosis,
                                        onBack = { viewModel.closeSettings() },
                                        onToggleMonitoring = { enabled -> viewModel.toggleMonitoring(enabled) },
                                        onPauseMonitoring = { option -> viewModel.pauseMonitoring(option) },
                                        onResumeMonitoring = { viewModel.resumeMonitoring() },
                                        onSetDefaultRetention = { rule -> viewModel.setDefaultRetentionRule(rule) },
                                        onSavePopupPreset = { slot, amount, unit, enabled -> viewModel.savePopupPreset(slot, amount, unit, enabled) },
                                        onResetPopupPresets = { viewModel.resetPopupPresets() },
                                         onTogglePrivacyMode = { enabled ->
                                            if (!enabled) {
                                                runWithPinCheck { viewModel.setPrivacyModeEnabled(false) }
                                            } else {
                                                viewModel.setPrivacyModeEnabled(true)
                                            }
                                        },
                                        onToggleNotifications = { enabled -> viewModel.setNotificationsEnabled(enabled) },
                                        onToggleDailyDigest = { enabled -> viewModel.setDailyDigestEnabled(enabled) },
                                        onSetDailyDigestTime = { hour, minute -> viewModel.setDailyDigestTime(hour, minute) },
                                        onToggleDeletionConfirmation = { show -> viewModel.setShowDeletionConfirmation(show) },
                                        onSetAfterSavingCropMode = { mode -> viewModel.setAfterSavingCropMode(mode) },
                                        onSetPopupPositionPreset = { preset -> viewModel.setPopupPositionPreset(preset) },
                                        onSetPopupAvoidScreenshotPreview = { avoid -> viewModel.setPopupAvoidScreenshotPreview(avoid) },
                                        onOpenPositionDemo = { viewModel.openPositionDemo() },
                                        onSetHomeWaitingItemsMode = { mode -> viewModel.setHomeWaitingItemsMode(mode) },
                                        onRequestStoragePermission = { launchStoragePermissionFix() },
                                        onRefreshPermissions = { viewModel.refreshPermissions() },
                                        onImportExistingCaptures = { viewModel.scanDeviceNow() }
                                    )
                                }
                                route == "cleaned_stats" -> {
                                    CleanedStatsScreen(
                                        period = uiState.cleanedPeriod,
                                        summary = cleanedSummary,
                                        weeklyBars = weeklyCleanedBars,
                                        onSelectPeriod = { p -> viewModel.setCleanedPeriod(p) },
                                        onBack = { viewModel.closeCleanedStats() }
                                    )
                                }
                                route.startsWith("group_") && uiState.activeListGroup != null -> {
                                    CategoryListScreen(
                                        group = uiState.activeListGroup!!,
                                        uiState = uiState,
                                        allRecords = allScreenshots,
                                        onBack = { viewModel.closeListGroup() },
                                        onTogglePrivacyMode = {
                                            if (uiState.isPrivacyModeEnabled) {
                                                runWithPinCheck { viewModel.togglePrivacyMode() }
                                            } else {
                                                viewModel.togglePrivacyMode()
                                            }
                                        },
                                        onOpenViewer = { rec -> runWithPinCheck { viewModel.openViewer(rec.id) } },
                                        onToggleBulkSelect = { id -> viewModel.toggleBulkSelection(id) },
                                        onSelectAll = { ids -> viewModel.selectAll(ids) },
                                        onClearBulk = { viewModel.clearBulkSelection() },
                                        onSetRetention = { id, retention -> viewModel.setRetention(id, retention) },
                                        onCustomRetention = { id, ms, key -> viewModel.setCustomRetention(id, ms, key) },
                                        onKeep = { id -> viewModel.setRetention(id, RetentionType.KEEP) },
                                        onDeleteNow = { rec -> requestSingleDelete(rec) },
                                        onBulkSetRetention = { retention -> viewModel.bulkSetRetention(retention) },
                                        onBulkCustomRetention = { ms, key -> viewModel.bulkSetCustomRetention(ms, key) },
                                        onBulkKeep = { viewModel.bulkKeep() },
                                        onBulkDeleteNow = { requestBulkDelete() }
                                    )
                                }
                                else -> {
                                    MainScreen(
                                        uiState = uiState,
                                        allRecords = allScreenshots,
                                        permissionDiagnosis = permissionDiagnosis,
                                        onTogglePrivacyMode = {
                                            if (uiState.isPrivacyModeEnabled) {
                                                runWithPinCheck { viewModel.togglePrivacyMode() }
                                            } else {
                                                viewModel.togglePrivacyMode()
                                            }
                                        },
                                        onOpenSettings = { viewModel.openSettings() },
                                        onOpenGroup = { group ->
                                            if (group == CaptureListGroup.CLEANED) {
                                                viewModel.openCleanedStats()
                                            } else {
                                                viewModel.openListGroup(group)
                                            }
                                        },
                                        onOpenViewer = { rec -> runWithPinCheck { viewModel.openViewer(rec.id) } },
                                        onEnableMonitoring = { viewModel.toggleMonitoring(true) },
                                        onPauseMonitoring = { viewModel.pauseMonitoring(PauseOption.MANUAL) },
                                        onResumeMonitoring = { viewModel.resumeMonitoring() },
                                        onScanDevice = { viewModel.scanDeviceNow() },
                                        onFixStoragePermission = { launchStoragePermissionFix() },
                                        onFixOverlayPermission = {
                                            try {
                                                context.startActivity(StanPermissionManager.getOverlayPermissionIntent(context))
                                            } catch (_: Exception) {
                                                StanPermissionManager.launchAppSettings(context)
                                            }
                                        },
                                        onToggleBulkSelect = { id -> viewModel.toggleBulkSelection(id) },
                                        onSelectAll = { ids -> viewModel.selectAll(ids) },
                                        onClearBulk = { viewModel.clearBulkSelection() },
                                        onSetRetention = { id, retention -> viewModel.setRetention(id, retention) },
                                        onCustomRetention = { id, ms, key -> viewModel.setCustomRetention(id, ms, key) },
                                        onKeep = { id -> viewModel.setRetention(id, RetentionType.KEEP) },
                                        onDeleteNow = { rec -> requestSingleDelete(rec) },
                                        onBulkSetRetention = { retention -> viewModel.bulkSetRetention(retention) },
                                        onBulkCustomRetention = { ms, key -> viewModel.bulkSetCustomRetention(ms, key) },
                                        onBulkKeep = { viewModel.bulkKeep() },
                                        onBulkDeleteNow = { requestBulkDelete() },
                                        onRequirePinUnlock = { action -> runWithPinCheck(action) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val openGroup = intent?.getStringExtra(StanNotificationHelper.EXTRA_OPEN_GROUP) ?: return
        if (openGroup == StanNotificationHelper.GROUP_EXPIRING_SOON) {
            viewModel.openListGroup(CaptureListGroup.EXPIRING_SOON)
            intent.removeExtra(StanNotificationHelper.EXTRA_OPEN_GROUP)
        }
    }
}
