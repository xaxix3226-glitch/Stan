package com.example.detection

import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight background watchdog that detects main-thread stalls exceeding 700ms
 * and records the main thread's stack trace in [StanLogger].
 */
object MainThreadWatchdog {
    private const val TAG = "MainThreadWatchdog"
    const val STALL_THRESHOLD_MS = 700L
    private const val CHECK_INTERVAL_MS = 250L

    private val running = AtomicBoolean(false)
    @Volatile
    private var watchdogThread: Thread? = null

    fun start(
        thresholdMs: Long = STALL_THRESHOLD_MS,
        checkIntervalMs: Long = CHECK_INTERVAL_MS
    ) {
        if (!running.compareAndSet(false, true)) return

        val mainHandler = Handler(Looper.getMainLooper())
        val thread = Thread({
            val tickAck = AtomicBoolean(true)
            var tickPostedAt = 0L
            var reportedForCurrentStall = false

            val heartbeat = Runnable {
                tickAck.set(true)
            }

            while (running.get()) {
                try {
                    if (tickAck.getAndSet(false)) {
                        tickPostedAt = SystemClock.uptimeMillis()
                        reportedForCurrentStall = false
                        mainHandler.post(heartbeat)
                    } else {
                        val elapsed = SystemClock.uptimeMillis() - tickPostedAt
                        if (elapsed >= thresholdMs && !reportedForCurrentStall) {
                            reportedForCurrentStall = true
                            if (!Debug.isDebuggerConnected()) {
                                val stackTrace = Looper.getMainLooper().thread.stackTrace
                                    .take(30)
                                    .joinToString(separator = "\n  at ") { it.toString() }
                                StanLogger.e(
                                    TAG,
                                    "Main thread stalled for ${elapsed}ms!\n  at $stackTrace"
                                )
                            }
                        }
                    }
                    Thread.sleep(checkIntervalMs)
                } catch (_: InterruptedException) {
                    break
                } catch (e: Exception) {
                    StanLogger.w(TAG, "Watchdog loop error: ${e.message}")
                }
            }
        }, "Stan-MainThreadWatchdog").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }

        watchdogThread = thread
        thread.start()
    }

    fun stop() {
        running.set(false)
        watchdogThread?.interrupt()
        watchdogThread = null
    }

    fun isRunning(): Boolean = running.get()
}
