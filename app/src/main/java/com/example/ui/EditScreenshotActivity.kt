package com.example.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AfterSavingCropMode
import com.example.data.PopupPreset
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.data.canOfferEditInPopup
import com.example.detection.StanLogger
import com.example.security.PinLockManager
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedContainer
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSuccess
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import com.example.ui.theme.StanTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

class EditScreenshotActivity : ComponentActivity() {

    companion object {
        const val EXTRA_RECORD_ID = "extra_edit_record_id"
        const val EXTRA_FROM_POPUP = "extra_from_popup"
        const val EXTRA_FROM_OVERLAY = "extra_from_overlay"

        /**
         * The ONLY entry point allowed to open EditScreenshotActivity.
         * Strictly verifies allowEdit, MediaStore image type, live detection flag,
         * and WAITING_FOR_USER status before launching.
         */
        fun openFromLivePopup(
            context: Context,
            record: ScreenshotRecord?,
            allowEdit: Boolean,
            isOverlay: Boolean
        ): Boolean {
            if (!allowEdit || !canOfferEditInPopup(record, record?.isLiveDetection == true)) {
                StanLogger.w(
                    "EditScreenshotActivity",
                    "Blocked editor launch (allowEdit=$allowEdit, id=${record?.id}, mime=${record?.mimeType}, live=${record?.isLiveDetection}, status=${record?.status})"
                )
                return false
            }
            val target = record ?: return false
            StanPreferences(context).setPendingEditRecordId(target.id)
            if (isOverlay) {
                QuickDecisionOverlayManager.hideTemporarilyForEditor()
            }
            val intent = Intent(context, EditScreenshotActivity::class.java).apply {
                putExtra(EXTRA_RECORD_ID, target.id)
                putExtra(EXTRA_FROM_POPUP, true)
                putExtra(EXTRA_FROM_OVERLAY, isOverlay)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            context.startActivity(intent)
            return true
        }
    }

    private var fromPopup: Boolean = false
    private var fromOverlay: Boolean = false
    private var savedSuccessfully: Boolean = false
    private var queueAdvancedForSave: Boolean = false
    private lateinit var prefs: StanPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = StanPreferences(this)

        val recordId = intent.getLongExtra(EXTRA_RECORD_ID, -1L)
        fromPopup = intent.getBooleanExtra(EXTRA_FROM_POPUP, false)
        fromOverlay = intent.getBooleanExtra(EXTRA_FROM_OVERLAY, false)

        if (recordId <= 0L) {
            prefs.clearPendingEditRecordId()
            finish()
            return
        }
        prefs.setPendingEditRecordId(recordId)

        setContent {
            StanTheme {
                val context = LocalContext.current
                val stanPrefs = remember { StanPreferences(context) }
                val isPrivacyMode by stanPrefs.privacyModeFlow.collectAsState()
                val pinState by PinLockManager.stateFlow.collectAsState()
                val protectWindow = isPrivacyMode || pinState.isPinEnabled
                val allPresets by stanPrefs.popupPresetsFlow.collectAsState()
                val afterSavingCropMode by stanPrefs.afterSavingCropModeFlow.collectAsState()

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

                EditScreenshotScreen(
                    recordId = recordId,
                    allPresets = allPresets,
                    afterSavingCropMode = afterSavingCropMode,
                    onCancel = { returnToCaller(didSave = false) },
                    onSavedComplete = { didUndo, savedCroppedRecord ->
                        savedSuccessfully = true
                        prefs.clearPendingEditRecordId()
                        if (!didUndo && fromPopup && !queueAdvancedForSave) {
                            queueAdvancedForSave = true
                            DecisionQueueManager.advanceQueue()
                        }
                        if (!didUndo && savedCroppedRecord != null &&
                            savedCroppedRecord.status == ScreenshotStatus.WAITING_FOR_USER
                        ) {
                            // Option (b): show the timer pop-up for the cropped copy (no Edit button).
                            QuickDecisionOverlayManager.primeRecord(savedCroppedRecord)
                            QuickDecisionManager.showDecisionPopup(applicationContext, savedCroppedRecord.id)
                        } else if (didUndo && fromOverlay && !DecisionQueueManager.isEmpty()) {
                            QuickDecisionOverlayManager.show(applicationContext, "crop_undone")
                        }
                        finish()
                    },
                    onSaveSucceededBeforeUndo = {
                        savedSuccessfully = true
                        prefs.clearPendingEditRecordId()
                        if (fromPopup && !queueAdvancedForSave) {
                            queueAdvancedForSave = true
                            DecisionQueueManager.advanceQueue()
                        }
                    }
                )
            }
        }
    }

    private fun returnToCaller(didSave: Boolean) {
        prefs.clearPendingEditRecordId()
        if (!didSave && fromOverlay && !DecisionQueueManager.isEmpty()) {
            QuickDecisionOverlayManager.show(applicationContext, "edit_cancelled")
        }
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            prefs.clearPendingEditRecordId()
        }
        if (!savedSuccessfully && fromOverlay && isFinishing && !DecisionQueueManager.isEmpty()) {
            QuickDecisionOverlayManager.show(applicationContext, "edit_activity_closed")
        }
    }
}

private enum class DragHandle {
    NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, TOP, BOTTOM, LEFT, RIGHT, MOVE
}

@Composable
private fun EditScreenshotScreen(
    recordId: Long,
    allPresets: List<PopupPreset>,
    afterSavingCropMode: AfterSavingCropMode,
    onCancel: () -> Unit,
    onSavedComplete: (didUndo: Boolean, savedCroppedRecord: ScreenshotRecord?) -> Unit,
    onSaveSucceededBeforeUndo: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var record by remember { mutableStateOf<ScreenshotRecord?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var rotationDegrees by remember { mutableIntStateOf(0) }
    var cropRect by remember { mutableStateOf(CropRectNorm.FULL) }
    var selectedAspect by remember { mutableStateOf(CropAspectRatio.FREE) }

    // Default cropped copy retention = Keep (null). User can tap "Change" to choose from 8 slots.
    var targetPreset by remember { mutableStateOf<PopupPreset?>(null) }
    var showRetentionPicker by remember { mutableStateOf(false) }

    var isSaving by remember { mutableStateOf(false) }
    var saveResult by remember { mutableStateOf<CropSaveResult.Success?>(null) }
    var undoRemainingMs by remember { mutableLongStateOf(CropSaveManager.UNDO_DELAY_MS) }
    var isUndoing by remember { mutableStateOf(false) }

    BackHandler {
        when {
            isSaving -> Unit
            saveResult != null -> onSavedComplete(false, saveResult?.newRecord)
            else -> onCancel()
        }
    }

    LaunchedEffect(recordId) {
        isLoading = true
        val loadedRecord = withContext(Dispatchers.IO) {
            StanDatabase.getDatabase(context).screenshotDao().getById(recordId)
        }
        if (loadedRecord == null) {
            loadError = "Screenshot record not found."
            isLoading = false
            return@LaunchedEffect
        }
        record = loadedRecord
        val bmp = CropSaveManager.loadBitmapForPreview(context, loadedRecord.mediaStoreUri)
        if (bmp == null) {
            loadError = "Couldn't load the screenshot image."
        } else {
            previewBitmap = bmp
        }
        isLoading = false
    }

    // Rotate the preview bitmap cleanly whenever rotationDegrees changes
    val rotatedBitmap = remember(previewBitmap, rotationDegrees) {
        val base = previewBitmap ?: return@remember null
        val normRot = ((rotationDegrees % 360) + 360) % 360
        if (normRot == 0) {
            base
        } else {
            val matrix = android.graphics.Matrix().apply { postRotate(normRot.toFloat()) }
            Bitmap.createBitmap(base, 0, 0, base.width, base.height, matrix, true)
        }
    }

    val imageAspect = remember(rotatedBitmap) {
        val bmp = rotatedBitmap
        if (bmp != null && bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else 1f
    }

    val effectiveAspectRatio: Float? = remember(selectedAspect, imageAspect) {
        when (selectedAspect) {
            CropAspectRatio.FREE -> null
            CropAspectRatio.ORIGINAL -> imageAspect
            else -> selectedAspect.ratio
        }
    }

    val hasChanges = remember(cropRect, rotationDegrees) {
        CropSaveManager.hasImageChanged(cropRect, rotationDegrees)
    }

    // 10-second Undo countdown timer after successful save
    LaunchedEffect(saveResult) {
        val result = saveResult ?: return@LaunchedEffect
        onSaveSucceededBeforeUndo()
        val endMs = System.currentTimeMillis() + CropSaveManager.UNDO_DELAY_MS
        while (true) {
            val rem = (endMs - System.currentTimeMillis()).coerceAtLeast(0L)
            undoRemainingMs = rem
            if (rem <= 0L) break
            delay(100L)
        }
        // Undo window expired: delete original through existing deletion pipeline
        if (!isUndoing) {
            CropSaveManager.deleteOriginalAfterUndoWindow(context, result.originalBackup.id)
            onSavedComplete(false, result.newRecord)
        }
    }

    val performSaveCrop: () -> Unit = {
        val target = record
        if (target != null && !isSaving && hasChanges) {
            isSaving = true
            scope.launch {
                val res = CropSaveManager.saveCroppedCopy(
                    context = context,
                    original = target,
                    cropRect = cropRect,
                    rotationDegrees = rotationDegrees,
                    targetPreset = targetPreset,
                    afterSavingMode = afterSavingCropMode
                )
                isSaving = false
                when (res) {
                    is CropSaveResult.Success -> {
                        saveResult = res
                    }
                    is CropSaveResult.Failure -> {
                        Toast.makeText(
                            context,
                            "Couldn't save crop: ${res.message}. Original kept untouched.",
                            Toast.LENGTH_LONG
                        ).show()
                        onCancel()
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("edit_screenshot_screen")
    ) {
        // Top bar matching v2 PDF: X, "Edit screenshot", "Save"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(StanSurface)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = {
                    if (saveResult != null) onSavedComplete(false, saveResult?.newRecord) else onCancel()
                },
                enabled = !isSaving,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("edit_cancel_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Cancel",
                    tint = StanTextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Text(
                text = "Edit screenshot",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = StanTextPrimary
            )

            TextButton(
                onClick = performSaveCrop,
                enabled = hasChanges && !isSaving && saveResult == null && previewBitmap != null,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("edit_top_save_btn")
            ) {
                Text(
                    text = "Save",
                    color = if (hasChanges && saveResult == null) StanRedLight else StanTextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Main editor canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading -> {
                    CircularProgressIndicator(color = StanRed)
                }
                loadError != null -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = loadError.orEmpty(),
                            color = StanTextSecondary,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onCancel,
                            border = BorderStroke(1.dp, StanBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = StanTextPrimary)
                        ) {
                            Text("Go back")
                        }
                    }
                }
                rotatedBitmap != null -> {
                    InteractiveCropCanvas(
                        bitmap = rotatedBitmap,
                        cropRect = cropRect,
                        aspectRatio = effectiveAspectRatio,
                        enabled = !isSaving && saveResult == null,
                        onCropRectChange = { cropRect = it },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Bottom controls OR 10-second Undo banner after Save
        val currentSaveResult = saveResult
        if (currentSaveResult != null) {
            val progress = (undoRemainingMs.toFloat() / CropSaveManager.UNDO_DELAY_MS.toFloat()).coerceIn(0f, 1f)
            val secondsLeft = ((undoRemainingMs + 999L) / 1000L).coerceAtLeast(0L)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("crop_undo_banner"),
                color = StanSurface,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, StanRed.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
                        color = StanRed,
                        trackColor = StanSurfaceHighlight
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Crop saved",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = StanTextPrimary
                            )
                            Text(
                                text = "Original deleted in ${secondsLeft}s",
                                fontSize = 12.sp,
                                color = StanTextSecondary
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    if (isUndoing) return@OutlinedButton
                                    isUndoing = true
                                    scope.launch {
                                        CropSaveManager.undoCropOriginalDeletion(
                                            context = context,
                                            backup = currentSaveResult.originalBackup,
                                            croppedRecord = currentSaveResult.newRecord
                                        )
                                        Toast.makeText(
                                            context,
                                            "Undone — original kept, cropped copy removed",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        onSavedComplete(true, null)
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("crop_undo_btn"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, StanRed),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = StanRedContainer,
                                    contentColor = StanRedLight
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Undo,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("UNDO", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }

                            Button(
                                onClick = { onSavedComplete(false, currentSaveResult.newRecord) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("crop_done_btn"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = StanSurfaceHighlight,
                                    contentColor = StanTextPrimary
                                )
                            ) {
                                Text("Done", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = StanSurface,
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Aspect ratio chips + rotate button matching v2 PDF page 7
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CropAspectRatio.entries.forEach { aspect ->
                            val isSelected = selectedAspect == aspect
                            Surface(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(24.dp))
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelected) Color.White else StanBorder,
                                        shape = RoundedCornerShape(24.dp)
                                    )
                                    .clickable(enabled = !isSaving) {
                                        selectedAspect = aspect
                                        val ratio = when (aspect) {
                                            CropAspectRatio.FREE -> null
                                            CropAspectRatio.ORIGINAL -> imageAspect
                                            else -> aspect.ratio
                                        }
                                        val cx = (cropRect.left + cropRect.right) / 2f
                                        val cy = (cropRect.top + cropRect.bottom) / 2f
                                        cropRect = if (ratio == null) {
                                            cropRect
                                        } else {
                                            CropSaveManager.fitAspectRect(imageAspect, ratio, cx to cy)
                                        }
                                    }
                                    .testTag("aspect_chip_${aspect.name.lowercase()}"),
                                color = if (isSelected) Color.White else StanBackground
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = aspect.label,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) Color.Black else StanTextSecondary
                                    )
                                }
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .border(1.dp, StanBorder, RoundedCornerShape(24.dp))
                                .clickable(enabled = !isLoading && !isSaving && previewBitmap != null) {
                                    rotationDegrees = (rotationDegrees + 90) % 360
                                    cropRect = CropSaveManager.fitAspectRect(
                                        imageAspect = if (imageAspect > 0f) 1f / imageAspect else 1f,
                                        targetAspect = if (selectedAspect == CropAspectRatio.ORIGINAL) {
                                            if (imageAspect > 0f) 1f / imageAspect else 1f
                                        } else {
                                            selectedAspect.ratio
                                        }
                                    )
                                }
                                .testTag("edit_rotate_btn"),
                            color = StanBackground
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.RotateRight,
                                    contentDescription = "Rotate 90 degrees",
                                    tint = StanTextPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Primary button matches Settings > Editing > "After saving a crop" (disabled until image changes)
                    val primaryButtonLabel = remember(targetPreset, afterSavingCropMode) {
                        if (targetPreset != null) {
                            AfterSavingCropMode.KEEP.saveButtonLabel
                        } else {
                            afterSavingCropMode.saveButtonLabel
                        }
                    }
                    Button(
                        onClick = performSaveCrop,
                        enabled = hasChanges && !isSaving && previewBitmap != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("edit_save_crop_btn"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StanRed,
                            contentColor = Color.White,
                            disabledContainerColor = StanSurfaceHighlight,
                            disabledContentColor = StanTextMuted
                        )
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("SAVING…", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Text(
                                text = primaryButtonLabel,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.5.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Small "Change" link under Save button to override timer from the 8 slots
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !isSaving) { showRetentionPicker = true }
                            .padding(horizontal = 12.dp)
                            .testTag("edit_change_retention_link")
                    ) {
                        val chosenLabel = targetPreset?.let {
                            "Deletes after ${it.buttonLabel}."
                        } ?: when (afterSavingCropMode) {
                            AfterSavingCropMode.KEEP -> "Cropped copy is kept."
                            AfterSavingCropMode.ASK_FOR_TIMER -> "You'll pick a timer after saving."
                            AfterSavingCropMode.DEFAULT_TIMER -> "Uses your default timer."
                        }
                        Text(
                            text = "$chosenLabel ",
                            fontSize = 12.sp,
                            color = StanTextSecondary
                        )
                        Text(
                            text = "Change",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = StanRedLight,
                            textDecoration = TextDecoration.Underline
                        )
                    }
                }
            }
        }
    }

    if (showRetentionPicker) {
        val enabledSlots = remember(allPresets) {
            allPresets.filter { it.isMainSlot || it.enabled }
        }
        AlertDialog(
            onDismissRequest = { showRetentionPicker = false },
            containerColor = StanSurface,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = "Save cropped copy as",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = StanTextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RetentionChoiceRow(
                        label = "Kept (default)",
                        selected = targetPreset == null,
                        onClick = {
                            targetPreset = null
                            showRetentionPicker = false
                        }
                    )
                    enabledSlots.forEach { preset ->
                        RetentionChoiceRow(
                            label = "Delete after ${preset.fullDisplay}",
                            selected = targetPreset?.slot == preset.slot,
                            onClick = {
                                targetPreset = preset
                                showRetentionPicker = false
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRetentionPicker = false }) {
                    Text("Close", color = StanTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun RetentionChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, if (selected) StanRed else StanBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        color = if (selected) StanRedContainer else StanBackground
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) StanRedLight else StanTextPrimary
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Selected",
                    tint = StanRedLight,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun InteractiveCropCanvas(
    bitmap: Bitmap,
    cropRect: CropRectNorm,
    aspectRatio: Float?,
    enabled: Boolean,
    onCropRectChange: (CropRectNorm) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val touchRadiusPx = with(density) { 28.dp.toPx() }
    val minCropPx = with(density) { 48.dp.toPx() }

    val latestCrop by rememberUpdatedState(cropRect)
    val latestAspect by rememberUpdatedState(aspectRatio)
    val latestOnChange by rememberUpdatedState(onCropRectChange)
    val latestEnabled by rememberUpdatedState(enabled)

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val containerW = constraints.maxWidth.toFloat()
        val containerH = constraints.maxHeight.toFloat()
        val bmpW = bitmap.width.toFloat().coerceAtLeast(1f)
        val bmpH = bitmap.height.toFloat().coerceAtLeast(1f)
        val scale = min(containerW / bmpW, containerH / bmpH)
        val drawW = bmpW * scale
        val drawH = bmpH * scale
        val offsetX = (containerW - drawW) / 2f
        val offsetY = (containerH - drawH) / 2f

        val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
        var activeHandle by remember { mutableStateOf(DragHandle.NONE) }
        var dragStartX by remember { mutableFloatStateOf(0f) }
        var dragStartY by remember { mutableFloatStateOf(0f) }

        val drawWState by rememberUpdatedState(drawW)
        val drawHState by rememberUpdatedState(drawH)
        val offsetXState by rememberUpdatedState(offsetX)
        val offsetYState by rememberUpdatedState(offsetY)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(bitmap) {
                    detectDragGestures(
                        onDragStart = { start ->
                            if (!latestEnabled) {
                                activeHandle = DragHandle.NONE
                                return@detectDragGestures
                            }
                            val r = latestCrop
                            val left = offsetXState + r.left * drawWState
                            val top = offsetYState + r.top * drawHState
                            val right = offsetXState + r.right * drawWState
                            val bottom = offsetYState + r.bottom * drawHState
                            val midX = (left + right) / 2f
                            val midY = (top + bottom) / 2f

                            activeHandle = when {
                                hypot(start.x - left, start.y - top) <= touchRadiusPx -> DragHandle.TOP_LEFT
                                hypot(start.x - right, start.y - top) <= touchRadiusPx -> DragHandle.TOP_RIGHT
                                hypot(start.x - left, start.y - bottom) <= touchRadiusPx -> DragHandle.BOTTOM_LEFT
                                hypot(start.x - right, start.y - bottom) <= touchRadiusPx -> DragHandle.BOTTOM_RIGHT
                                abs(start.x - midX) <= touchRadiusPx && abs(start.y - top) <= touchRadiusPx -> DragHandle.TOP
                                abs(start.x - midX) <= touchRadiusPx && abs(start.y - bottom) <= touchRadiusPx -> DragHandle.BOTTOM
                                abs(start.x - left) <= touchRadiusPx && abs(start.y - midY) <= touchRadiusPx -> DragHandle.LEFT
                                abs(start.x - right) <= touchRadiusPx && abs(start.y - midY) <= touchRadiusPx -> DragHandle.RIGHT
                                start.x in left..right && start.y in top..bottom -> DragHandle.MOVE
                                else -> DragHandle.NONE
                            }
                            dragStartX = start.x
                            dragStartY = start.y
                        },
                        onDragEnd = { activeHandle = DragHandle.NONE },
                        onDragCancel = { activeHandle = DragHandle.NONE },
                        onDrag = { change, dragAmount ->
                            if (!latestEnabled || activeHandle == DragHandle.NONE) return@detectDragGestures
                            change.consume()

                            val dw = drawWState.coerceAtLeast(1f)
                            val dh = drawHState.coerceAtLeast(1f)
                            val minNormW = (minCropPx / dw).coerceIn(0.05f, 0.5f)
                            val minNormH = (minCropPx / dh).coerceIn(0.05f, 0.5f)

                            val dx = dragAmount.x / dw
                            val dy = dragAmount.y / dh
                            val r = latestCrop
                            val ratio = latestAspect // target pixel width/height
                            val imgAspect = dw / dh
                            // Normalized ratio: w / h = ratio / imgAspect
                            val normRatio = ratio?.let { it / imgAspect }

                            val next = when (activeHandle) {
                                DragHandle.MOVE -> {
                                    val w = r.width
                                    val h = r.height
                                    val nl = (r.left + dx).coerceIn(0f, 1f - w)
                                    val nt = (r.top + dy).coerceIn(0f, 1f - h)
                                    CropRectNorm(nl, nt, nl + w, nt + h)
                                }
                                DragHandle.LEFT -> {
                                    val nl = (r.left + dx).coerceIn(0f, r.right - minNormW)
                                    if (normRatio == null) {
                                        r.copy(left = nl)
                                    } else {
                                        resizeWithRatio(r, nl, r.right, r.top, r.bottom, normRatio, anchorRight = true, anchorBottom = false, minNormW, minNormH)
                                    }
                                }
                                DragHandle.RIGHT -> {
                                    val nr = (r.right + dx).coerceIn(r.left + minNormW, 1f)
                                    if (normRatio == null) {
                                        r.copy(right = nr)
                                    } else {
                                        resizeWithRatio(r, r.left, nr, r.top, r.bottom, normRatio, anchorRight = false, anchorBottom = false, minNormW, minNormH)
                                    }
                                }
                                DragHandle.TOP -> {
                                    val nt = (r.top + dy).coerceIn(0f, r.bottom - minNormH)
                                    if (normRatio == null) {
                                        r.copy(top = nt)
                                    } else {
                                        val nh = r.bottom - nt
                                        val nw = (nh * normRatio).coerceIn(minNormW, 1f)
                                        val cx = (r.left + r.right) / 2f
                                        val nl = (cx - nw / 2f).coerceIn(0f, 1f - nw)
                                        val cappedH = nw / normRatio
                                        CropRectNorm(nl, (r.bottom - cappedH).coerceIn(0f, 1f - minNormH), nl + nw, r.bottom)
                                    }
                                }
                                DragHandle.BOTTOM -> {
                                    val nb = (r.bottom + dy).coerceIn(r.top + minNormH, 1f)
                                    if (normRatio == null) {
                                        r.copy(bottom = nb)
                                    } else {
                                        val nh = nb - r.top
                                        val nw = (nh * normRatio).coerceIn(minNormW, 1f)
                                        val cx = (r.left + r.right) / 2f
                                        val nl = (cx - nw / 2f).coerceIn(0f, 1f - nw)
                                        val cappedH = nw / normRatio
                                        CropRectNorm(nl, r.top, nl + nw, (r.top + cappedH).coerceIn(r.top + minNormH, 1f))
                                    }
                                }
                                DragHandle.TOP_LEFT -> {
                                    val nl = (r.left + dx).coerceIn(0f, r.right - minNormW)
                                    val nt = (r.top + dy).coerceIn(0f, r.bottom - minNormH)
                                    if (normRatio == null) {
                                        r.copy(left = nl, top = nt)
                                    } else {
                                        resizeWithRatio(r, nl, r.right, nt, r.bottom, normRatio, anchorRight = true, anchorBottom = true, minNormW, minNormH)
                                    }
                                }
                                DragHandle.TOP_RIGHT -> {
                                    val nr = (r.right + dx).coerceIn(r.left + minNormW, 1f)
                                    val nt = (r.top + dy).coerceIn(0f, r.bottom - minNormH)
                                    if (normRatio == null) {
                                        r.copy(right = nr, top = nt)
                                    } else {
                                        resizeWithRatio(r, r.left, nr, nt, r.bottom, normRatio, anchorRight = false, anchorBottom = true, minNormW, minNormH)
                                    }
                                }
                                DragHandle.BOTTOM_LEFT -> {
                                    val nl = (r.left + dx).coerceIn(0f, r.right - minNormW)
                                    val nb = (r.bottom + dy).coerceIn(r.top + minNormH, 1f)
                                    if (normRatio == null) {
                                        r.copy(left = nl, bottom = nb)
                                    } else {
                                        resizeWithRatio(r, nl, r.right, r.top, nb, normRatio, anchorRight = true, anchorBottom = false, minNormW, minNormH)
                                    }
                                }
                                DragHandle.BOTTOM_RIGHT -> {
                                    val nr = (r.right + dx).coerceIn(r.left + minNormW, 1f)
                                    val nb = (r.bottom + dy).coerceIn(r.top + minNormH, 1f)
                                    if (normRatio == null) {
                                        r.copy(right = nr, bottom = nb)
                                    } else {
                                        resizeWithRatio(r, r.left, nr, r.top, nb, normRatio, anchorRight = false, anchorBottom = false, minNormW, minNormH)
                                    }
                                }
                                DragHandle.NONE -> r
                            }
                            latestOnChange(next.clamped(minSize = 0.05f))
                        }
                    )
                }
        ) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "Screenshot to crop",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                val left = offsetX + cropRect.left * drawW
                val top = offsetY + cropRect.top * drawH
                val right = offsetX + cropRect.right * drawW
                val bottom = offsetY + cropRect.bottom * drawH
                val cropW = (right - left).coerceAtLeast(1f)
                val cropH = (bottom - top).coerceAtLeast(1f)

                // Darken outside the crop rectangle using Path difference
                val outerPath = Path().apply {
                    addRect(Rect(offsetX, offsetY, offsetX + drawW, offsetY + drawH))
                }
                val innerPath = Path().apply {
                    addRect(Rect(left, top, right, bottom))
                }
                val dimPath = Path().apply {
                    op(outerPath, innerPath, PathOperation.Difference)
                }
                drawPath(dimPath, color = Color.Black.copy(alpha = 0.62f))

                // Rule-of-thirds grid lines
                val gridColor = Color.White.copy(alpha = 0.35f)
                for (i in 1..2) {
                    val gx = left + cropW * (i / 3f)
                    val gy = top + cropH * (i / 3f)
                    drawLine(gridColor, Offset(gx, top), Offset(gx, bottom), strokeWidth = 1.dp.toPx())
                    drawLine(gridColor, Offset(left, gy), Offset(right, gy), strokeWidth = 1.dp.toPx())
                }

                // Crisp crop border
                drawRect(
                    color = Color.White,
                    topLeft = Offset(left, top),
                    size = Size(cropW, cropH),
                    style = Stroke(width = 1.5.dp.toPx())
                )

                // Bold corner drag handles
                val handleLen = min(22.dp.toPx(), min(cropW, cropH) / 3f)
                val handleStroke = 3.5.dp.toPx()
                val handleColor = StanRedLight

                // Top-left
                drawLine(handleColor, Offset(left, top), Offset(left + handleLen, top), handleStroke, StrokeCap.Square)
                drawLine(handleColor, Offset(left, top), Offset(left, top + handleLen), handleStroke, StrokeCap.Square)
                // Top-right
                drawLine(handleColor, Offset(right, top), Offset(right - handleLen, top), handleStroke, StrokeCap.Square)
                drawLine(handleColor, Offset(right, top), Offset(right, top + handleLen), handleStroke, StrokeCap.Square)
                // Bottom-left
                drawLine(handleColor, Offset(left, bottom), Offset(left + handleLen, bottom), handleStroke, StrokeCap.Square)
                drawLine(handleColor, Offset(left, bottom), Offset(left, bottom - handleLen), handleStroke, StrokeCap.Square)
                // Bottom-right
                drawLine(handleColor, Offset(right, bottom), Offset(right - handleLen, bottom), handleStroke, StrokeCap.Square)
                drawLine(handleColor, Offset(right, bottom), Offset(right, bottom - handleLen), handleStroke, StrokeCap.Square)

                // Edge midpoint bars
                val barHalf = min(14.dp.toPx(), min(cropW, cropH) / 4f)
                val midX = (left + right) / 2f
                val midY = (top + bottom) / 2f
                drawLine(Color.White, Offset(midX - barHalf, top), Offset(midX + barHalf, top), 3.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White, Offset(midX - barHalf, bottom), Offset(midX + barHalf, bottom), 3.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White, Offset(left, midY - barHalf), Offset(left, midY + barHalf), 3.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White, Offset(right, midY - barHalf), Offset(right, midY + barHalf), 3.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

private fun resizeWithRatio(
    current: CropRectNorm,
    left: Float,
    right: Float,
    top: Float,
    bottom: Float,
    normRatio: Float,
    anchorRight: Boolean,
    anchorBottom: Boolean,
    minNormW: Float,
    minNormH: Float
): CropRectNorm {
    val maxW = if (anchorRight) current.right else (1f - current.left)
    val maxH = if (anchorBottom) current.bottom else (1f - current.top)

    var w = (right - left).coerceIn(minNormW, maxW)
    var h = w / normRatio
    if (h > maxH) {
        h = maxH
        w = h * normRatio
    }
    if (h < minNormH) {
        h = minNormH
        w = (h * normRatio).coerceAtMost(maxW)
        h = w / normRatio
    }
    val nl = if (anchorRight) (current.right - w).coerceIn(0f, 1f - w) else current.left.coerceIn(0f, 1f - w)
    val nt = if (anchorBottom) (current.bottom - h).coerceIn(0f, 1f - h) else current.top.coerceIn(0f, 1f - h)
    return CropRectNorm(nl, nt, nl + w, nt + h)
}
