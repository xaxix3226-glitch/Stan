package com.example.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.data.ScreenshotStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

object CountdownHelper {
    const val ONE_HOUR_MS = 60L * 60L * 1000L
    const val FAST_TICK_MS = 1_000L
    const val SLOW_TICK_MS = 30_000L

    fun formatCountdown(targetTimestamp: Long?, currentTimestamp: Long = System.currentTimeMillis()): String {
        if (targetTimestamp == null) return "No expiration"
        val remaining = targetTimestamp - currentTimestamp
        if (remaining <= 0) return "Expiring now"

        val seconds = remaining / 1000L
        val minutes = seconds / 60L
        val hours = minutes / 60L
        val days = hours / 24L

        return when {
            days > 0 -> {
                val remHours = hours % 24
                if (days < 3 && remHours > 0) "${days}d ${remHours}h" else "${days}d"
            }
            hours > 0 -> {
                val remMin = minutes % 60
                if (hours < 3 && remMin > 0) "${hours}h ${remMin}m" else "${hours}h"
            }
            minutes > 0 -> {
                val remSec = seconds % 60
                "${minutes}m ${remSec}s"
            }
            else -> "${seconds}s"
        }
    }

    /**
     * Formats the exact expiration state:
     * e.g. "14d remaining • Normal", "2h remaining • Expiring soon", "9m remaining • Expiring soon", "Deleting..."
     */
    fun formatExpirationState(
        targetTimestamp: Long?,
        status: String,
        currentTimestamp: Long = System.currentTimeMillis()
    ): String {
        when (status) {
            ScreenshotStatus.KEEP -> return "Kept permanently"
            ScreenshotStatus.SKIPPED -> return "Skipped (no auto-delete)"
            ScreenshotStatus.DELETED -> return "Cleaned by Stan"
            ScreenshotStatus.DELETION_FAILED -> return "Deletion failed"
            ScreenshotStatus.MISSING -> return "Manually deleted or moved"
            ScreenshotStatus.WAITING_FOR_USER -> return "Needs retention decision"
        }

        if (targetTimestamp == null) return "No expiration"
        val remaining = targetTimestamp - currentTimestamp
        if (remaining <= 0) return "Deleting..."

        val seconds = remaining / 1000L
        val minutes = seconds / 60L
        val hours = minutes / 60L
        val days = hours / 24L

        return when {
            days >= 3 -> "${days}d remaining • Normal"
            days in 1..2 -> {
                val remHours = hours % 24
                if (remHours > 0) "${days}d ${remHours}h remaining • Normal" else "${days}d remaining • Normal"
            }
            hours in 1..23 -> {
                val remMin = minutes % 60
                if (remMin > 0) "${hours}h ${remMin}m remaining • Expiring soon" else "${hours}h remaining • Expiring soon"
            }
            minutes in 1..59 -> "${minutes}m remaining • Expiring soon"
            else -> "${seconds}s remaining • Expiring soon"
        }
    }

    fun isExpiringSoon(targetTimestamp: Long?, currentTimestamp: Long = System.currentTimeMillis()): Boolean {
        if (targetTimestamp == null) return false
        val remaining = targetTimestamp - currentTimestamp
        return remaining in 1..(24 * 60 * 60 * 1000L)
    }

    fun isUnderOneHour(targetTimestamp: Long?, currentTimestamp: Long = System.currentTimeMillis()): Boolean {
        if (targetTimestamp == null) return false
        val remaining = targetTimestamp - currentTimestamp
        return remaining in 1..ONE_HOUR_MS
    }

    fun computeTickIntervalMs(hasUrgentItem: Boolean): Long {
        return if (hasUrgentItem) FAST_TICK_MS else SLOW_TICK_MS
    }
}

/**
 * Single shared ticker so list rows never launch per-row 1-second coroutines.
 * Ticks every 1 second only while at least one subscribed item is under 1 hour from deletion;
 * otherwise ticks every 30 seconds.
 */
object SharedTicker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val urgentTargets = ConcurrentHashMap<Any, Long>()
    private val activeSubscribers = ConcurrentHashMap.newKeySet<Any>()

    private val _nowMillis = MutableStateFlow(System.currentTimeMillis())
    val nowMillis: StateFlow<Long> = _nowMillis.asStateFlow()

    private var tickerJob: Job? = null

    fun subscribe(owner: Any, targetTimestamp: Long?) {
        activeSubscribers.add(owner)
        if (targetTimestamp != null) {
            urgentTargets[owner] = targetTimestamp
        } else {
            urgentTargets.remove(owner)
        }
        ensureRunning()
    }

    fun unsubscribe(owner: Any) {
        activeSubscribers.remove(owner)
        urgentTargets.remove(owner)
        if (activeSubscribers.isEmpty()) {
            tickerJob?.cancel()
            tickerJob = null
        }
    }

    fun hasUrgentTarget(now: Long = System.currentTimeMillis()): Boolean {
        return urgentTargets.values.any { CountdownHelper.isUnderOneHour(it, now) }
    }

    private fun ensureRunning() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive && activeSubscribers.isNotEmpty()) {
                val current = System.currentTimeMillis()
                _nowMillis.value = current
                val interval = CountdownHelper.computeTickIntervalMs(hasUrgentTarget(current))
                delay(interval)
            }
            tickerJob = null
        }
    }
}

/**
 * Single shared clock for list screens: ticks every 1s only when [hasUrgentItem] is true,
 * otherwise every 30s.
 */
@Composable
fun rememberSharedClockMillis(hasUrgentItem: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(hasUrgentItem) {
        val interval = CountdownHelper.computeTickIntervalMs(hasUrgentItem)
        while (true) {
            delay(interval)
            now = System.currentTimeMillis()
        }
    }

    return now
}

@Composable
fun rememberLiveCountdown(targetTimestamp: Long?): String {
    val owner = remember { Any() }
    DisposableEffect(owner, targetTimestamp) {
        if (targetTimestamp != null && targetTimestamp > System.currentTimeMillis()) {
            SharedTicker.subscribe(owner, targetTimestamp)
        } else {
            SharedTicker.unsubscribe(owner)
        }
        onDispose {
            SharedTicker.unsubscribe(owner)
        }
    }
    val now by SharedTicker.nowMillis.collectAsState()
    return CountdownHelper.formatCountdown(targetTimestamp, now)
}

@Composable
fun rememberLiveExpirationState(targetTimestamp: Long?, status: String): String {
    val owner = remember { Any() }
    val shouldTrack = status == ScreenshotStatus.SCHEDULED &&
        targetTimestamp != null &&
        targetTimestamp > System.currentTimeMillis()

    DisposableEffect(owner, targetTimestamp, shouldTrack) {
        if (shouldTrack) {
            SharedTicker.subscribe(owner, targetTimestamp)
        } else {
            SharedTicker.unsubscribe(owner)
        }
        onDispose {
            SharedTicker.unsubscribe(owner)
        }
    }

    val now by SharedTicker.nowMillis.collectAsState()
    return CountdownHelper.formatExpirationState(targetTimestamp, status, now)
}
