package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CustomTimeUnit
import com.example.data.RetentionHelper
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanPreferences
import com.example.data.isVideo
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
import com.example.ui.theme.StanWarning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScreenshotCard(
    record: ScreenshotRecord,
    isBulkMode: Boolean = false,
    isSelected: Boolean = false,
    isPrivacyMode: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onChangeRetention: (RetentionType) -> Unit,
    onCustomRetention: ((Long, String) -> Unit)? = null,
    onDeleteNow: () -> Unit,
    onKeep: () -> Unit,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val stanPrefs = remember(context) { StanPreferences(context) }
    val allPresets by stanPrefs.popupPresetsFlow.collectAsState()
    val enabledMenuPresets = remember(allPresets) {
        allPresets.filter { it.isMainSlot || it.enabled }
    }
    var showMenu by remember { mutableStateOf(false) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var showDiagnosticDialog by remember { mutableStateOf(false) }
    var customAmountText by remember { mutableStateOf("6") }
    var customUnit by remember { mutableStateOf(CustomTimeUnit.HOURS) }
    var unitMenuExpanded by remember { mutableStateOf(false) }

    val liveExpirationState = rememberLiveExpirationState(record.scheduledDeletionAt, record.status)
    val isExpiringSoon = CountdownHelper.isExpiringSoon(record.scheduledDeletionAt)
    val retentionLabel = RetentionHelper.formatRetentionDisplay(record.retentionType)

    fun openScreenshot() {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(record.mediaStoreUri), record.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Cannot open image: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) StanRed else StanBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .combinedClickable(
                onClick = {
                    if (isBulkMode) {
                        onToggleSelect()
                    } else {
                        openScreenshot()
                    }
                },
                onLongClick = {
                    onLongClick?.invoke() ?: onToggleSelect()
                }
            )
            .testTag("screenshot_card_${record.id}"),
        color = if (isSelected) StanSurfaceHighlight else StanSurface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Bulk select checkbox
            AnimatedVisibility(visible = isBulkMode) {
                Row {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelect() },
                        colors = CheckboxDefaults.colors(
                            checkedColor = StanRed,
                            uncheckedColor = StanTextMuted,
                            checkmarkColor = Color.White
                        ),
                        modifier = Modifier.testTag("card_checkbox_${record.id}")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
            }

            // Thumbnail
            PrivateThumbnail(
                uriString = record.mediaStoreUri,
                isVideo = record.isVideo,
                isHidden = isPrivacyMode,
                contentDescription = record.displayName,
                eyeIconSize = 20.dp,
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, StanBorder, RoundedCornerShape(8.dp))
            )

            Spacer(modifier = Modifier.width(12.dp))

            // Details
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = record.displayName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StanTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(3.dp))

                // Status & Countdown Row
                when (record.status) {
                    ScreenshotStatus.SCHEDULED -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.HourglassTop,
                                contentDescription = null,
                                tint = if (isExpiringSoon) StanRed else StanRedLight,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = liveExpirationState,
                                fontSize = 11.sp,
                                fontWeight = if (isExpiringSoon) FontWeight.Bold else FontWeight.Medium,
                                color = if (isExpiringSoon) StanRed else StanRedLight
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "• $retentionLabel",
                                fontSize = 11.sp,
                                color = StanTextMuted
                            )
                        }
                    }

                    ScreenshotStatus.WAITING_FOR_USER -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = null,
                                tint = StanWarning,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Needs retention decision",
                                fontSize = 11.sp,
                                color = StanWarning,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    ScreenshotStatus.KEEP -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.PushPin,
                                contentDescription = null,
                                tint = StanSuccess,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Kept forever",
                                fontSize = 11.sp,
                                color = StanSuccess,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    ScreenshotStatus.DELETED -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = StanTextMuted,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Cleaned by Stan",
                                fontSize = 11.sp,
                                color = StanTextMuted
                            )
                        }
                    }

                    ScreenshotStatus.DELETION_FAILED -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { showDiagnosticDialog = true }
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = StanRed,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Failed • Tap to Fix",
                                fontSize = 11.sp,
                                color = StanRed,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    ScreenshotStatus.MISSING -> {
                        Text(
                            text = "Manually deleted or moved",
                            fontSize = 11.sp,
                            color = StanTextMuted
                        )
                    }

                    else -> {
                        Text(
                            text = record.status,
                            fontSize = 11.sp,
                            color = StanTextMuted
                        )
                    }
                }
            }

            // More / Action Menu
            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier.size(36.dp).testTag("card_menu_button_${record.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Actions",
                        tint = StanTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                    modifier = Modifier
                        .background(StanSurfaceHighlight)
                        .border(1.dp, StanBorder, RoundedCornerShape(8.dp))
                ) {
                    DropdownMenuItem(
                        text = { Text("Open Screenshot", fontSize = 13.sp, color = StanTextPrimary) },
                        leadingIcon = {
                            Icon(Icons.Default.OpenInNew, contentDescription = null, tint = StanTextSecondary, modifier = Modifier.size(16.dp))
                        },
                        onClick = {
                            showMenu = false
                            openScreenshot()
                        }
                    )

                    DropdownMenuItem(
                        text = { Text("Keep Forever", fontSize = 13.sp, color = StanTextPrimary) },
                        leadingIcon = {
                            Icon(Icons.Default.PushPin, contentDescription = null, tint = StanSuccess, modifier = Modifier.size(16.dp))
                        },
                        onClick = {
                            showMenu = false
                            onKeep()
                        }
                    )

                    enabledMenuPresets.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text("Set: ${preset.fullDisplay}", fontSize = 13.sp, color = StanTextPrimary) },
                            onClick = {
                                showMenu = false
                                val (ret, ms, key) = preset.resolveRetention()
                                if (ret == RetentionType.CUSTOM && key != null) {
                                    onCustomRetention?.invoke(ms, key) ?: onChangeRetention(ret)
                                } else {
                                    onChangeRetention(ret)
                                }
                            }
                        )
                    }

                    DropdownMenuItem(
                        text = { Text("Set: Custom Duration...", fontSize = 13.sp, color = StanRedLight) },
                        onClick = {
                            showMenu = false
                            showCustomDialog = true
                        }
                    )

                    DropdownMenuItem(
                        text = { Text("Delete Now", fontSize = 13.sp, color = StanRed) },
                        leadingIcon = {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = StanRed, modifier = Modifier.size(16.dp))
                        },
                        onClick = {
                            showMenu = false
                            onDeleteNow()
                        }
                    )

                    if (record.status == ScreenshotStatus.DELETION_FAILED) {
                        DropdownMenuItem(
                            text = { Text("Diagnose Deletion Issue", fontSize = 13.sp, color = StanRedLight) },
                            onClick = {
                                showMenu = false
                                showDiagnosticDialog = true
                            }
                        )
                        if (onRetry != null) {
                            DropdownMenuItem(
                                text = { Text("Retry Deletion", fontSize = 13.sp, color = StanRedLight) },
                                onClick = {
                                    showMenu = false
                                    onRetry()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCustomDialog) {
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = {
                Text(
                    text = "CUSTOM RETENTION",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    color = StanRed
                )
            },
            text = {
                Column {
                    Text(
                        text = "Choose how long to keep this screenshot before deletion:",
                        fontSize = 13.sp,
                        color = StanTextSecondary
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customAmountText,
                            onValueChange = { input ->
                                customAmountText = input.filter { it.isDigit() }.take(4)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("card_custom_amount_input"),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = StanTextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = StanRed,
                                unfocusedBorderColor = StanBorder,
                                focusedContainerColor = StanSurfaceHighlight,
                                unfocusedContainerColor = StanSurfaceHighlight
                            )
                        )

                        Box(modifier = Modifier.weight(1.3f)) {
                            androidx.compose.material3.OutlinedButton(
                                onClick = { unitMenuExpanded = true },
                                modifier = Modifier.fillMaxWidth().testTag("card_custom_unit_dropdown"),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = StanSurfaceHighlight,
                                    contentColor = StanTextPrimary
                                ),
                                border = androidx.compose.foundation.BorderStroke(1.dp, StanBorder)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(text = customUnit.label, fontSize = 13.sp)
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = null,
                                        tint = StanTextSecondary
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = unitMenuExpanded,
                                onDismissRequest = { unitMenuExpanded = false },
                                modifier = Modifier.background(StanSurface)
                            ) {
                                CustomTimeUnit.entries.forEach { unit ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = unit.label,
                                                color = if (unit == customUnit) StanRed else StanTextPrimary
                                            )
                                        },
                                        onClick = {
                                            customUnit = unit
                                            unitMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amount = customAmountText.toLongOrNull()?.coerceAtLeast(1L) ?: 6L
                        val durationMs = customUnit.toMillis(amount)
                        val customKey = RetentionHelper.makeCustomKey(amount, customUnit)
                        showCustomDialog = false
                        onCustomRetention?.invoke(durationMs, customKey)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StanRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("confirm_custom_retention_btn")
                ) {
                    Text("SET RETENTION")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showCustomDialog = false },
                    modifier = Modifier.testTag("cancel_custom_retention_btn")
                ) {
                    Text("CANCEL", color = StanTextMuted)
                }
            },
            containerColor = StanSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (showDiagnosticDialog) {
        AlertDialog(
            onDismissRequest = { showDiagnosticDialog = false },
            title = {
                Text(
                    text = "Deletion Issue Diagnosis",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = StanTextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Why deletion failed:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StanRed
                    )
                    Text(
                        text = record.failureReason ?: "Direct deletion blocked by Android Scoped Storage.",
                        fontSize = 13.sp,
                        color = StanTextSecondary,
                        lineHeight = 18.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Under Android 11+ storage policies, deleting screenshots created by other apps requires 'Manage Media' permission or system confirmation. Granting Media Management allows Stan to clean screenshots automatically without interrupting you.",
                        fontSize = 12.sp,
                        color = StanTextMuted,
                        lineHeight = 16.sp
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val intent = com.example.data.StanPermissionManager.getManageMediaIntent(context)
                        ?: com.example.data.StanPermissionManager.getAllFilesAccessIntent(context)
                        ?: com.example.data.StanPermissionManager.getAppSettingsIntent(context)

                    Button(
                        onClick = {
                            showDiagnosticDialog = false
                            try {
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                context.startActivity(com.example.data.StanPermissionManager.getAppSettingsIntent(context))
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StanRed),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Fix Permission", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                    }

                    OutlinedButton(
                        onClick = {
                            showDiagnosticDialog = false
                            onDeleteNow()
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Retry Deletion", fontSize = 12.sp, color = StanTextPrimary)
                    }
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showDiagnosticDialog = false }) {
                    Text("Close", color = StanTextMuted)
                }
            },
            containerColor = StanSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

/**
 * Grid-based card item designed for LazyVerticalGrid.
 * Supports multi-select checkbox, quick deletion button, retention badge, and quick action menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScreenshotGridCard(
    record: ScreenshotRecord,
    isBulkMode: Boolean = false,
    isSelected: Boolean = false,
    isPrivacyMode: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onChangeRetention: (RetentionType) -> Unit,
    onCustomRetention: ((Long, String) -> Unit)? = null,
    onDeleteNow: () -> Unit,
    onKeep: () -> Unit,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val stanPrefs = remember(context) { StanPreferences(context) }
    val allPresets by stanPrefs.popupPresetsFlow.collectAsState()
    val enabledMenuPresets = remember(allPresets) {
        allPresets.filter { it.isMainSlot || it.enabled }
    }
    var showMenu by remember { mutableStateOf(false) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var showDiagnosticDialog by remember { mutableStateOf(false) }
    var customAmountText by remember { mutableStateOf("6") }
    var customUnit by remember { mutableStateOf(CustomTimeUnit.HOURS) }
    var unitMenuExpanded by remember { mutableStateOf(false) }

    val liveExpirationState = rememberLiveExpirationState(record.scheduledDeletionAt, record.status)
    val isExpiringSoon = CountdownHelper.isExpiringSoon(record.scheduledDeletionAt)

    fun openScreenshot() {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(record.mediaStoreUri), record.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Cannot open image: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) StanRed else StanBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .combinedClickable(
                onClick = {
                    if (isBulkMode) {
                        onToggleSelect()
                    } else {
                        openScreenshot()
                    }
                },
                onLongClick = {
                    onLongClick?.invoke() ?: onToggleSelect()
                }
            )
            .testTag("screenshot_grid_item_${record.id}"),
        color = StanSurface,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Image Preview Area with Overlay Badges and Quick Actions
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp)
                    .background(StanBackground)
            ) {
                PrivateThumbnail(
                    uriString = record.mediaStoreUri,
                    isVideo = record.isVideo,
                    isHidden = isPrivacyMode,
                    contentDescription = record.displayName,
                    eyeIconSize = 24.dp,
                    modifier = Modifier.fillMaxSize()
                )

                // Top row over thumbnail: Multi-select checkbox & Quick Delete button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    if (isBulkMode) {
                        Surface(
                            shape = CircleShape,
                            color = StanSurface.copy(alpha = 0.85f),
                            modifier = Modifier.size(28.dp)
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { onToggleSelect() },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = StanRed,
                                    uncheckedColor = StanTextMuted,
                                    checkmarkColor = Color.White
                                ),
                                modifier = Modifier
                                    .size(28.dp)
                                    .testTag("grid_checkbox_${record.id}")
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.size(1.dp))
                    }

                    // Quick Delete Action Icon Button on thumbnail
                    Surface(
                        shape = CircleShape,
                        color = StanSurface.copy(alpha = 0.85f),
                        modifier = Modifier.size(30.dp)
                    ) {
                        IconButton(
                            onClick = onDeleteNow,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("grid_quick_delete_${record.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Quick Delete",
                                tint = StanRedLight,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // Bottom badge over thumbnail showing expiration timer or status
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                ) {
                    when (record.status) {
                        ScreenshotStatus.SCHEDULED -> {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = if (isExpiringSoon) StanRed.copy(alpha = 0.9f) else StanSurface.copy(alpha = 0.85f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.HourglassTop,
                                        contentDescription = null,
                                        tint = if (isExpiringSoon) Color.White else StanRedLight,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = liveExpirationState,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isExpiringSoon) Color.White else StanTextPrimary
                                    )
                                }
                            }
                        }
                        ScreenshotStatus.WAITING_FOR_USER -> {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = StanWarning.copy(alpha = 0.9f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Timer,
                                        contentDescription = null,
                                        tint = Color.Black,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "Review",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.Black
                                    )
                                }
                            }
                        }
                        ScreenshotStatus.KEEP -> {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = StanSuccess.copy(alpha = 0.9f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PushPin,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "Kept",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                        ScreenshotStatus.DELETION_FAILED -> {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = StanRed.copy(alpha = 0.9f),
                                modifier = Modifier.clickable { showDiagnosticDialog = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "Failed • Fix",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card Footer: Filename and More Options
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = record.displayName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = StanTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier
                            .size(26.dp)
                            .testTag("grid_menu_button_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Options",
                            tint = StanTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        modifier = Modifier
                            .background(StanSurfaceHighlight)
                            .border(1.dp, StanBorder, RoundedCornerShape(8.dp))
                    ) {
                        DropdownMenuItem(
                            text = { Text("Open Screenshot", fontSize = 13.sp, color = StanTextPrimary) },
                            leadingIcon = {
                                Icon(Icons.Default.OpenInNew, contentDescription = null, tint = StanTextSecondary, modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                showMenu = false
                                openScreenshot()
                            }
                        )

                        DropdownMenuItem(
                            text = { Text("Keep Forever", fontSize = 13.sp, color = StanTextPrimary) },
                            leadingIcon = {
                                Icon(Icons.Default.PushPin, contentDescription = null, tint = StanSuccess, modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                showMenu = false
                                onKeep()
                            }
                        )

                        enabledMenuPresets.forEach { preset ->
                            DropdownMenuItem(
                                text = { Text("Set: ${preset.fullDisplay}", fontSize = 13.sp, color = StanTextPrimary) },
                                onClick = {
                                    showMenu = false
                                    val (ret, ms, key) = preset.resolveRetention()
                                    if (ret == RetentionType.CUSTOM && key != null) {
                                        onCustomRetention?.invoke(ms, key) ?: onChangeRetention(ret)
                                    } else {
                                        onChangeRetention(ret)
                                    }
                                }
                            )
                        }

                        DropdownMenuItem(
                            text = { Text("Set: Custom Duration...", fontSize = 13.sp, color = StanRedLight) },
                            onClick = {
                                showMenu = false
                                showCustomDialog = true
                            }
                        )

                        DropdownMenuItem(
                            text = { Text("Delete Now", fontSize = 13.sp, color = StanRed) },
                            leadingIcon = {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = StanRed, modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                showMenu = false
                                onDeleteNow()
                            }
                        )

                        if (record.status == ScreenshotStatus.DELETION_FAILED) {
                            DropdownMenuItem(
                                text = { Text("Diagnose Deletion Issue", fontSize = 13.sp, color = StanRedLight) },
                                onClick = {
                                    showMenu = false
                                    showDiagnosticDialog = true
                                }
                            )
                            if (onRetry != null) {
                                DropdownMenuItem(
                                    text = { Text("Retry Deletion", fontSize = 13.sp, color = StanRedLight) },
                                    onClick = {
                                        showMenu = false
                                        onRetry()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomDialog) {
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = {
                Text(
                    text = "CUSTOM RETENTION",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    color = StanRed
                )
            },
            text = {
                Column {
                    Text(
                        text = "Choose how long to keep this screenshot before deletion:",
                        fontSize = 13.sp,
                        color = StanTextSecondary
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customAmountText,
                            onValueChange = { input ->
                                customAmountText = input.filter { it.isDigit() }.take(4)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("card_custom_amount_input"),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = StanTextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = StanRed,
                                unfocusedBorderColor = StanBorder,
                                focusedContainerColor = StanSurfaceHighlight,
                                unfocusedContainerColor = StanSurfaceHighlight
                            )
                        )

                        Box(modifier = Modifier.weight(1.3f)) {
                            androidx.compose.material3.OutlinedButton(
                                onClick = { unitMenuExpanded = true },
                                modifier = Modifier.fillMaxWidth().testTag("card_custom_unit_dropdown"),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = StanSurfaceHighlight,
                                    contentColor = StanTextPrimary
                                ),
                                border = androidx.compose.foundation.BorderStroke(1.dp, StanBorder)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(text = customUnit.label, fontSize = 13.sp)
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = null,
                                        tint = StanTextSecondary
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = unitMenuExpanded,
                                onDismissRequest = { unitMenuExpanded = false },
                                modifier = Modifier.background(StanSurface)
                            ) {
                                CustomTimeUnit.entries.forEach { unit ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = unit.label,
                                                color = if (unit == customUnit) StanRed else StanTextPrimary
                                            )
                                        },
                                        onClick = {
                                            customUnit = unit
                                            unitMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amount = customAmountText.toLongOrNull()?.coerceAtLeast(1L) ?: 6L
                        val durationMs = customUnit.toMillis(amount)
                        val customKey = RetentionHelper.makeCustomKey(amount, customUnit)
                        showCustomDialog = false
                        onCustomRetention?.invoke(durationMs, customKey)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StanRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("confirm_custom_retention_btn")
                ) {
                    Text("SET RETENTION")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showCustomDialog = false },
                    modifier = Modifier.testTag("cancel_custom_retention_btn")
                ) {
                    Text("CANCEL", color = StanTextMuted)
                }
            },
            containerColor = StanSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (showDiagnosticDialog) {
        AlertDialog(
            onDismissRequest = { showDiagnosticDialog = false },
            title = {
                Text(
                    text = "Deletion Issue Diagnosis",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = StanTextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Why deletion failed:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StanRed
                    )
                    Text(
                        text = record.failureReason ?: "Direct deletion blocked by Android Scoped Storage.",
                        fontSize = 13.sp,
                        color = StanTextSecondary,
                        lineHeight = 18.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Under Android 11+ storage policies, deleting screenshots created by other apps requires 'Manage Media' permission or system confirmation. Granting Media Management allows Stan to clean screenshots automatically without interrupting you.",
                        fontSize = 12.sp,
                        color = StanTextMuted,
                        lineHeight = 16.sp
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val intent = com.example.data.StanPermissionManager.getManageMediaIntent(context)
                        ?: com.example.data.StanPermissionManager.getAllFilesAccessIntent(context)
                        ?: com.example.data.StanPermissionManager.getAppSettingsIntent(context)

                    Button(
                        onClick = {
                            showDiagnosticDialog = false
                            try {
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                context.startActivity(com.example.data.StanPermissionManager.getAppSettingsIntent(context))
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StanRed),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Fix Permission", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                    }

                    OutlinedButton(
                        onClick = {
                            showDiagnosticDialog = false
                            onDeleteNow()
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Retry Deletion", fontSize = 12.sp, color = StanTextPrimary)
                    }
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showDiagnosticDialog = false }) {
                    Text("Close", color = StanTextMuted)
                }
            },
            containerColor = StanSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }
}
