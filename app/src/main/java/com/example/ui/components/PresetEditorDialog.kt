package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CustomTimeUnit
import com.example.data.PopupPreset
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary

private val EDITOR_TIME_UNITS = listOf(
    CustomTimeUnit.MINUTES,
    CustomTimeUnit.HOURS,
    CustomTimeUnit.DAYS,
    CustomTimeUnit.WEEKS
)

private data class EditableSlot(
    val slot: Int,
    val amount: String,
    val unit: CustomTimeUnit,
    val enabled: Boolean
)

@Composable
fun PresetEditorDialog(
    presets: List<PopupPreset>,
    onSavePreset: (slot: Int, amount: Long, unit: CustomTimeUnit, enabled: Boolean) -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit
) {
    val defaultSlots = remember {
        listOf(
            PopupPreset(1, 10, CustomTimeUnit.MINUTES, true),
            PopupPreset(2, 1, CustomTimeUnit.HOURS, true),
            PopupPreset(3, 3, CustomTimeUnit.DAYS, true),
            PopupPreset(4, 14, CustomTimeUnit.DAYS, true),
            PopupPreset(5, 30, CustomTimeUnit.MINUTES, true),
            PopupPreset(6, 6, CustomTimeUnit.HOURS, true),
            PopupPreset(7, 7, CustomTimeUnit.DAYS, true),
            PopupPreset(8, 30, CustomTimeUnit.DAYS, true)
        )
    }

    val slots = remember {
        mutableStateListOf<EditableSlot>().apply {
            defaultSlots.forEach { def ->
                val existing = presets.firstOrNull { it.slot == def.slot } ?: def
                val safeUnit = if (existing.unit in EDITOR_TIME_UNITS) existing.unit else CustomTimeUnit.DAYS
                add(
                    EditableSlot(
                        slot = def.slot,
                        amount = existing.amount.toString(),
                        unit = safeUnit,
                        enabled = if (def.isMainSlot) true else existing.enabled
                    )
                )
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StanSurface,
        shape = RoundedCornerShape(16.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = StanRed,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Quick presets",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = StanTextPrimary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("close_preset_editor_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = StanTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Slots 1–4 appear first (Main). Slots 5–8 appear under MORE TIMERS (Extra) and can be turned off individually.",
                    fontSize = 12.sp,
                    color = StanTextSecondary,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "MAIN (SLOTS 1–4)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    color = StanRedLight
                )
                Spacer(modifier = Modifier.height(8.dp))

                slots.take(4).forEachIndexed { idx, item ->
                    PresetSlotRow(
                        slotNumber = item.slot,
                        title = "Main ${item.slot}",
                        amount = item.amount,
                        onAmountChange = { newAmt -> slots[idx] = item.copy(amount = newAmt) },
                        unit = item.unit,
                        onUnitChange = { newUnit -> slots[idx] = item.copy(unit = newUnit) },
                        isExtra = false,
                        enabled = true,
                        onEnabledChange = {},
                        tagPrefix = "slot_${item.slot}"
                    )
                    if (idx < 3) Spacer(modifier = Modifier.height(8.dp))
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "EXTRA (SLOTS 5–8)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    color = StanRedLight
                )
                Spacer(modifier = Modifier.height(8.dp))

                slots.drop(4).forEachIndexed { offset, item ->
                    val idx = offset + 4
                    PresetSlotRow(
                        slotNumber = item.slot,
                        title = "Extra ${offset + 1}",
                        amount = item.amount,
                        onAmountChange = { newAmt -> slots[idx] = item.copy(amount = newAmt) },
                        unit = item.unit,
                        onUnitChange = { newUnit -> slots[idx] = item.copy(unit = newUnit) },
                        isExtra = true,
                        enabled = item.enabled,
                        onEnabledChange = { checked -> slots[idx] = item.copy(enabled = checked) },
                        tagPrefix = "slot_${item.slot}"
                    )
                    if (offset < 3) Spacer(modifier = Modifier.height(8.dp))
                }

                Spacer(modifier = Modifier.height(14.dp))

                TextButton(
                    onClick = {
                        onResetDefaults()
                        defaultSlots.forEachIndexed { idx, def ->
                            slots[idx] = EditableSlot(
                                slot = def.slot,
                                amount = def.amount.toString(),
                                unit = def.unit,
                                enabled = def.enabled
                            )
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .heightIn(min = 48.dp)
                        .testTag("reset_presets_defaults_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = StanTextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Reset all 8 to defaults",
                        fontSize = 12.sp,
                        color = StanTextMuted
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    slots.forEachIndexed { idx, item ->
                        val fallbackAmt = defaultSlots[idx].amount
                        val parsed = item.amount.toLongOrNull()?.coerceAtLeast(1L) ?: fallbackAmt
                        onSavePreset(item.slot, parsed, item.unit, if (item.slot in 1..4) true else item.enabled)
                    }
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = StanRed,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_presets_dialog_btn")
            ) {
                Text("Save Presets", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cancel_presets_dialog_btn")
            ) {
                Text("Cancel", color = StanTextSecondary, fontSize = 13.sp)
            }
        }
    )
}

@Composable
private fun PresetSlotRow(
    slotNumber: Int,
    title: String,
    amount: String,
    onAmountChange: (String) -> Unit,
    unit: CustomTimeUnit,
    onUnitChange: (CustomTimeUnit) -> Unit,
    isExtra: Boolean,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    tagPrefix: String
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.6f)
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, StanBorder, RoundedCornerShape(10.dp)),
        color = StanSurfaceHighlight
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = StanRedLight
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = StanRed.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        val amtVal = amount.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                        val previewPreset = PopupPreset(slotNumber, amtVal, unit, enabled)
                        Text(
                            text = previewPreset.buttonLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = StanRed,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                if (isExtra) {
                    Switch(
                        checked = enabled,
                        onCheckedChange = onEnabledChange,
                        modifier = Modifier.testTag("${tagPrefix}_enabled_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = StanRed,
                            uncheckedThumbColor = StanTextMuted,
                            uncheckedTrackColor = StanSurface
                        )
                    )
                }
            }

            if (enabled) {
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { input ->
                            onAmountChange(input.filter { it.isDigit() }.take(4))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("${tagPrefix}_amount_input"),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(
                            color = StanTextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = StanRed,
                            unfocusedBorderColor = StanBorder,
                            focusedContainerColor = StanSurface,
                            unfocusedContainerColor = StanSurface
                        ),
                        shape = RoundedCornerShape(8.dp)
                    )

                    Box(modifier = Modifier.weight(1.4f)) {
                        OutlinedButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("${tagPrefix}_unit_btn"),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = StanSurface,
                                contentColor = StanTextPrimary
                            ),
                            border = androidx.compose.foundation.BorderStroke(1.dp, StanBorder)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = unit.label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = "Select unit",
                                    tint = StanTextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            modifier = Modifier.background(StanSurface)
                        ) {
                            EDITOR_TIME_UNITS.forEach { u ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = u.label,
                                            color = if (u == unit) StanRed else StanTextPrimary,
                                            fontWeight = if (u == unit) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        onUnitChange(u)
                                        menuExpanded = false
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
