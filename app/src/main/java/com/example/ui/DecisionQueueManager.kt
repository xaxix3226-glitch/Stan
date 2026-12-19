package com.example.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentLinkedQueue

object DecisionQueueManager {
    private val pendingRecordQueue = ConcurrentLinkedQueue<Long>()
    private val _activeRecordIdFlow = MutableStateFlow<Long?>(null)
    val activeRecordIdFlow: StateFlow<Long?> = _activeRecordIdFlow.asStateFlow()

    private val _refreshTriggerFlow = MutableStateFlow(0L)
    val refreshTriggerFlow: StateFlow<Long> = _refreshTriggerFlow.asStateFlow()

    private val _queueCountFlow = MutableStateFlow(0)
    val queueCountFlow: StateFlow<Int> = _queueCountFlow.asStateFlow()

    @Volatile
    private var onQueueEmptyListener: (() -> Unit)? = null

    fun setOnQueueEmptyListener(listener: (() -> Unit)?) {
        onQueueEmptyListener = listener
    }

    @Synchronized
    fun presentScreenshot(recordId: Long) {
        if (recordId <= 0L) return
        val current = _activeRecordIdFlow.value
        // Preserve any different active record so rapid bursts are queued rather than dropped.
        if (current != null && current != recordId && !pendingRecordQueue.contains(current)) {
            pendingRecordQueue.add(current)
        }
        pendingRecordQueue.remove(recordId)
        _activeRecordIdFlow.value = recordId
        _refreshTriggerFlow.value = System.currentTimeMillis()
        updateQueueCount()
    }

    @Synchronized
    fun enqueueRecord(recordId: Long) {
        presentScreenshot(recordId)
    }

    fun advanceQueue() {
        val becameEmpty = synchronized(this) {
            val next = pendingRecordQueue.poll()
            _activeRecordIdFlow.value = next
            updateQueueCount()
            next == null
        }
        if (becameEmpty) {
            onQueueEmptyListener?.invoke()
        }
    }

    fun clearQueue() {
        synchronized(this) {
            pendingRecordQueue.clear()
            _activeRecordIdFlow.value = null
            _queueCountFlow.value = 0
        }
        onQueueEmptyListener?.invoke()
    }

    @Synchronized
    fun hasPending(): Boolean {
        return _activeRecordIdFlow.value != null || pendingRecordQueue.isNotEmpty()
    }

    fun isEmpty(): Boolean = !hasPending()

    private fun updateQueueCount() {
        val currentCount = if (_activeRecordIdFlow.value != null) 1 else 0
        _queueCountFlow.value = currentCount + pendingRecordQueue.size
    }
}
