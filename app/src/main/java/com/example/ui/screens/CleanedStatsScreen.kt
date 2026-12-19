package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CleanedPeriodSummaryRow
import com.example.data.DailyCleanedStatRow
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedContainer
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToLong

enum class CleanedPeriod(val label: String) {
    SEVEN_DAYS("7 days"),
    THIRTY_DAYS("30 days"),
    ALL_TIME("All time")
}

data class DailyCleanedBarData(
    val dayKey: String,
    val dayLabel: String,
    val fullDateLabel: String,
    val totalBytes: Long,
    val itemCount: Int,
    val isToday: Boolean
)

fun periodStartTimestamp(
    period: CleanedPeriod,
    nowMs: Long = System.currentTimeMillis()
): Long {
    if (period == CleanedPeriod.ALL_TIME) return 0L
    val daysBack = if (period == CleanedPeriod.SEVEN_DAYS) 6 else 29
    val cal = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -daysBack)
    }
    return cal.timeInMillis
}

fun buildLast7DaysBuckets(
    rows: List<DailyCleanedStatRow>,
    nowMs: Long = System.currentTimeMillis()
): List<DailyCleanedBarData> {
    val byDay = rows.associateBy { it.dayKey }
    val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val shortFmt = SimpleDateFormat("EEE", Locale.US)
    val fullFmt = SimpleDateFormat("EEE, MMM d", Locale.US)

    val cal = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -6)
    }

    return (0..6).map { idx ->
        val date = cal.time
        val key = keyFmt.format(date)
        val match = byDay[key]
        val isToday = idx == 6
        val bucket = DailyCleanedBarData(
            dayKey = key,
            dayLabel = if (isToday) "Today" else shortFmt.format(date),
            fullDateLabel = if (isToday) "Today" else fullFmt.format(date),
            totalBytes = match?.totalBytes?.coerceAtLeast(0L) ?: 0L,
            itemCount = match?.itemCount?.coerceAtLeast(0) ?: 0,
            isToday = isToday
        )
        cal.add(Calendar.DAY_OF_YEAR, 1)
        bucket
    }
}

fun formatStorageSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    if (safe == 0L) return "0 MB"
    val kb = safe / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> String.format(Locale.US, "%.1f KB", kb.coerceAtLeast(0.1))
    }
}

fun formatAverageDuration(avgMs: Double?): String {
    if (avgMs == null || avgMs <= 0.0 || avgMs.isNaN()) return "—"
    val totalMinutes = (avgMs / 60_000.0).roundToLong()
    val days = totalMinutes / (60L * 24L)
    val hours = (totalMinutes % (60L * 24L)) / 60L
    val minutes = totalMinutes % 60L
    return when {
        days > 0L -> if (hours > 0L) "${days}d ${hours}h" else "${days}d"
        hours > 0L -> if (minutes > 0L) "${hours}h ${minutes}m" else "${hours}h"
        totalMinutes > 0L -> "${totalMinutes}m"
        else -> "<1m"
    }
}

@Composable
fun CleanedStatsScreen(
    period: CleanedPeriod,
    summary: CleanedPeriodSummaryRow,
    weeklyBars: List<DailyCleanedBarData>,
    onSelectPeriod: (CleanedPeriod) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    var selectedBarIndex by remember(weeklyBars) {
        mutableIntStateOf((weeklyBars.size - 1).coerceAtLeast(0))
    }

    val safeSelectedIndex = selectedBarIndex.coerceIn(0, (weeklyBars.size - 1).coerceAtLeast(0))
    val selectedBar = weeklyBars.getOrNull(safeSelectedIndex)
    val hasAnyData = summary.totalItems > 0 || weeklyBars.any { it.itemCount > 0 }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StanBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("cleaned_stats_screen")
    ) {
        // Header with Back Arrow + Title "Cleaned"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("cleaned_stats_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = StanTextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Cleaned",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = StanTextPrimary
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Period toggle: 7 days | 30 days | All time
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cleaned_period_toggle"),
                shape = RoundedCornerShape(16.dp),
                color = StanSurface,
                border = BorderStroke(1.dp, StanBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CleanedPeriod.entries.forEach { option ->
                        val isSelected = option == period
                        Surface(
                            onClick = { onSelectPeriod(option) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) StanRed else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("cleaned_period_${option.name.lowercase()}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = option.label,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else StanTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (!hasAnyData) {
                // Empty state
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cleaned_empty_state"),
                    shape = RoundedCornerShape(20.dp),
                    color = StanSurface,
                    border = BorderStroke(1.dp, StanBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(StanRedContainer)
                                .border(1.dp, StanRed.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CleaningServices,
                                contentDescription = null,
                                tint = StanRedLight,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Nothing cleaned yet",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = StanTextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Deleted screenshots and screen recordings will show up here with real space saved.",
                            fontSize = 13.sp,
                            color = StanTextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                // 1. Headline: total space freed + total items cleaned
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cleaned_headline_card"),
                    shape = RoundedCornerShape(20.dp),
                    color = StanSurface,
                    border = BorderStroke(1.dp, StanBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp)
                    ) {
                        Text(
                            text = "SPACE FREED",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.0.sp,
                            color = StanTextMuted
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = formatStorageSize(summary.totalBytes),
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Black,
                            color = StanTextPrimary,
                            modifier = Modifier.testTag("cleaned_total_size_text")
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val itemWord = if (summary.totalItems == 1) "item" else "items"
                        Text(
                            text = "${summary.totalItems} $itemWord cleaned · ${period.label}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = StanRedLight,
                            modifier = Modifier.testTag("cleaned_total_items_text")
                        )
                    }
                }

                // 2. Weekly bar chart (last 7 days, Canvas, today red, others grey, tap bar for detail)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cleaned_weekly_chart_card"),
                    shape = RoundedCornerShape(20.dp),
                    color = StanSurface,
                    border = BorderStroke(1.dp, StanBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Last 7 days",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = StanTextPrimary
                            )
                            selectedBar?.let { bar ->
                                val barItemsLabel = if (bar.itemCount == 1) "1 item" else "${bar.itemCount} items"
                                Text(
                                    text = "${bar.fullDateLabel}: ${formatStorageSize(bar.totalBytes)} · $barItemsLabel",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (bar.isToday) StanRedLight else StanTextSecondary,
                                    modifier = Modifier.testTag("cleaned_selected_bar_label")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        WeeklyCleanedBarChart(
                            bars = weeklyBars,
                            selectedIndex = safeSelectedIndex,
                            onSelectBar = { idx -> selectedBarIndex = idx }
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            weeklyBars.forEachIndexed { idx, bar ->
                                val isSel = idx == safeSelectedIndex
                                Text(
                                    text = bar.dayLabel,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSel || bar.isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = when {
                                        bar.isToday -> StanRedLight
                                        isSel -> StanTextPrimary
                                        else -> StanTextMuted
                                    },
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { selectedBarIndex = idx }
                                )
                            }
                        }
                    }
                }

                // 3. Three small stat cards: Screenshots cleaned, Recordings cleaned, Avg time before deletion
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CleanedMiniStatCard(
                        label = "Screenshots",
                        value = summary.screenshotCount.toString(),
                        icon = Icons.Default.Image,
                        accent = StanRedLight,
                        testTag = "cleaned_stat_screenshots",
                        modifier = Modifier.weight(1f)
                    )
                    CleanedMiniStatCard(
                        label = "Recordings",
                        value = summary.recordingCount.toString(),
                        icon = Icons.Default.Videocam,
                        accent = StanTextPrimary,
                        testTag = "cleaned_stat_recordings",
                        modifier = Modifier.weight(1f)
                    )
                    CleanedMiniStatCard(
                        label = "Avg time",
                        value = formatAverageDuration(summary.avgLifetimeMs),
                        icon = Icons.Default.Schedule,
                        accent = StanTextSecondary,
                        testTag = "cleaned_stat_avg_time",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun WeeklyCleanedBarChart(
    bars: List<DailyCleanedBarData>,
    selectedIndex: Int,
    onSelectBar: (Int) -> Unit
) {
    val maxBytes = remember(bars) {
        (bars.maxOfOrNull { it.totalBytes } ?: 0L).coerceAtLeast(1L)
    }

    val baselineColor = StanBorder
    val todayColor = StanRed
    val greyBarColor = StanTextMuted.copy(alpha = 0.55f)
    val selectedGreyColor = StanTextSecondary
    val emptyBarColor = StanSurfaceHighlight

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(156.dp)
            .pointerInput(bars) {
                detectTapGestures { offset ->
                    if (bars.isNotEmpty() && size.width > 0) {
                        val slotW = size.width.toFloat() / bars.size.toFloat()
                        val idx = (offset.x / slotW).toInt().coerceIn(0, bars.lastIndex)
                        onSelectBar(idx)
                    }
                }
            }
            .testTag("cleaned_bar_chart_canvas")
    ) {
        val count = bars.size
        if (count == 0) return@Canvas

        val baselineY = size.height - 4.dp.toPx()
        val maxBarHeight = (baselineY - 12.dp.toPx()).coerceAtLeast(12.dp.toPx())
        val slotWidth = size.width / count.toFloat()
        val barWidth = (slotWidth * 0.52f).coerceAtMost(32.dp.toPx())
        val radius = CornerRadius(6.dp.toPx(), 6.dp.toPx())

        // Baseline
        drawLine(
            color = baselineColor,
            start = Offset(0f, baselineY),
            end = Offset(size.width, baselineY),
            strokeWidth = 1.dp.toPx()
        )

        bars.forEachIndexed { index, bar ->
            val centerX = slotWidth * index + slotWidth / 2f
            val left = centerX - barWidth / 2f
            val ratio = if (bar.totalBytes > 0L) {
                (bar.totalBytes.toFloat() / maxBytes.toFloat()).coerceIn(0.06f, 1f)
            } else {
                0.03f
            }
            val barH = if (bar.totalBytes > 0L) {
                maxBarHeight * ratio
            } else {
                4.dp.toPx()
            }
            val top = baselineY - barH

            val barColor = when {
                bar.totalBytes <= 0L -> emptyBarColor
                bar.isToday -> todayColor
                index == selectedIndex -> selectedGreyColor
                else -> greyBarColor
            }

            drawRoundRect(
                color = barColor,
                topLeft = Offset(left, top),
                size = Size(barWidth, barH),
                cornerRadius = radius
            )

            // Subtle selection indicator dot at top of selected bar
            if (index == selectedIndex) {
                drawCircle(
                    color = if (bar.isToday) StanRedLight else Color.White,
                    radius = 3.dp.toPx(),
                    center = Offset(centerX, (top - 7.dp.toPx()).coerceAtLeast(3.dp.toPx()))
                )
            }
        }
    }
}

@Composable
private fun CleanedMiniStatCard(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = StanSurface,
        border = BorderStroke(1.dp, StanBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = value,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                color = StanTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                fontSize = 11.sp,
                color = StanTextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
