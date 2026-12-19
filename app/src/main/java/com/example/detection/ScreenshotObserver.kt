package com.example.detection

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.example.data.ScreenshotRecord
import kotlinx.coroutines.CoroutineScope

class ScreenshotObserver(
    private val context: Context,
    @Suppress("UNUSED_PARAMETER") coroutineScope: CoroutineScope? = null
) : ContentObserver(Handler(Looper.getMainLooper())) {

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        super.onChange(selfChange, uri)
        StanLogger.d("ScreenshotObserver", "onChange fired: selfChange=$selfChange, uri=$uri")
        StanScanRunner.onMediaStoreChanged(context, uri)
    }

    suspend fun processNewScreenshots(
        isManualScan: Boolean = false,
        targetUris: List<Uri> = emptyList()
    ): List<ScreenshotRecord> {
        return StanScanRunner.runScan(
            context = context,
            isManualScan = isManualScan,
            targetUris = targetUris
        )
    }
}
