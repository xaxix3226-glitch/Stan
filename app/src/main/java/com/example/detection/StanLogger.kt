package com.example.detection

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DiagnosticLogEntry(
    val timestamp: Long = System.currentTimeMillis(),
    val tag: String,
    val message: String,
    val isError: Boolean = false
) {
    val formattedTime: String
        get() = StanLogger.formatTime(timestamp)
}

object StanLogger {
    const val MAX_LOGS = 200
    const val DEFAULT_VISIBLE_LINES = 50

    private val lock = Any()
    private val buffer = ArrayDeque<DiagnosticLogEntry>(MAX_LOGS)
    private val timeFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat {
            return SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        }
    }
    private val exportTimeFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat {
            return SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        }
    }

    // Lightweight version counter avoids copying and re-emitting the entire log list on every call.
    private val _logVersion = MutableStateFlow(0)
    val logVersion: StateFlow<Int> = _logVersion.asStateFlow()

    fun formatTime(timestampMs: Long): String {
        return timeFormatter.get()?.format(Date(timestampMs)) ?: timestampMs.toString()
    }

    fun formatExportTime(timestampMs: Long): String {
        return exportTimeFormatter.get()?.format(Date(timestampMs)) ?: timestampMs.toString()
    }

    fun d(tag: String, message: String) {
        Log.d(tag, message)
        appendLog(tag, message, isError = false)
    }

    fun i(tag: String, message: String) {
        Log.i(tag, message)
        appendLog(tag, message, isError = false)
    }

    fun w(tag: String, message: String) {
        Log.w(tag, message)
        appendLog(tag, message, isError = true)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val fullMsg = if (throwable != null) "$message: ${throwable.message}" else message
        Log.e(tag, fullMsg, throwable)
        appendLog(tag, fullMsg, isError = true)
    }

    private fun appendLog(tag: String, message: String, isError: Boolean) {
        val entry = DiagnosticLogEntry(
            tag = tag,
            message = message,
            isError = isError
        )
        val nextVersion = synchronized(lock) {
            buffer.addFirst(entry)
            while (buffer.size > MAX_LOGS) {
                buffer.removeLast()
            }
            _logVersion.value + 1
        }
        _logVersion.value = nextVersion
    }

    /**
     * Returns up to [limit] most-recent entries (newest first) as a snapshot list.
     * Should only be called when the log viewer is visible or exporting logs.
     */
    fun getRecentLogs(limit: Int = DEFAULT_VISIBLE_LINES): List<DiagnosticLogEntry> {
        if (limit <= 0) return emptyList()
        return synchronized(lock) {
            val count = minOf(limit, buffer.size)
            val snapshot = ArrayList<DiagnosticLogEntry>(count)
            var i = 0
            for (entry in buffer) {
                if (i >= count) break
                snapshot.add(entry)
                i++
            }
            snapshot
        }
    }

    fun getLogCount(): Int = synchronized(lock) { buffer.size }

    fun formatForExport(header: String = ""): String {
        val snapshot = getRecentLogs(MAX_LOGS).asReversed()
        return buildString {
            if (header.isNotBlank()) {
                appendLine(header.trimEnd())
                appendLine()
            }
            appendLine("=== Stan Diagnostic Log (${snapshot.size} entries) ===")
            for (entry in snapshot) {
                val level = if (entry.isError) "E" else "I"
                append(formatExportTime(entry.timestamp))
                append(' ')
                append(level)
                append('/')
                append(entry.tag)
                append(": ")
                appendLine(entry.message)
            }
        }
    }

    fun clearLogs() {
        val nextVersion = synchronized(lock) {
            buffer.clear()
            _logVersion.value + 1
        }
        _logVersion.value = nextVersion
    }
}
