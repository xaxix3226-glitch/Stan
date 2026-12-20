package com.example.ui

import kotlin.math.roundToInt

enum class PopupPositionPreset(
    val key: String,
    val label: String,
    val fractionY: Float,
    val fractionX: Float
) {
    TOP("TOP", "Top", 0.0f, 0.5f),
    CENTER("CENTER", "Center", 0.5f, 0.5f),
    BOTTOM("BOTTOM", "Bottom", 1.0f, 0.5f),
    CUSTOM("CUSTOM", "Custom", 0.0f, 0.5f);

    companion object {
        fun fromKey(key: String?): PopupPositionPreset {
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: TOP
        }
    }
}

enum class PopupSizeMode(
    val key: String,
    val label: String,
    val maxWidthDp: Int,
    val horizontalPaddingDp: Int,
    val verticalPaddingDp: Int,
    val compactScale: Boolean
) {
    COMPACT("COMPACT", "Compact", 340, 12, 10, true),
    NORMAL("NORMAL", "Normal", 440, 16, 14, false);

    companion object {
        fun fromKey(key: String?): PopupSizeMode {
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: NORMAL
        }
    }
}

data class PopupPositionConfig(
    val preset: PopupPositionPreset = PopupPositionPreset.TOP,
    val fractionX: Float = 0.5f,
    val fractionY: Float = 0.0f,
    val sizeMode: PopupSizeMode = PopupSizeMode.NORMAL,
    val avoidSystemScreenshotPreview: Boolean = true
) {
    companion object {
        val DEFAULT = PopupPositionConfig(
            preset = PopupPositionPreset.TOP,
            fractionX = 0.5f,
            fractionY = 0.0f,
            sizeMode = PopupSizeMode.NORMAL,
            avoidSystemScreenshotPreview = true
        )
    }
}

data class PopupLayoutResult(
    val leftPx: Int,
    val topPx: Int,
    val windowYOffsetPx: Int,
    val wasClampedVertically: Boolean,
    val appliedPreviewAvoidancePx: Int
)

/**
 * Pure placement & overflow-clamping math for the floating Stan pop-up.
 * Coordinates are stored as 0.0..1.0 fractions of usable safe area so positions
 * adapt cleanly across screen sizes, small phones, and portrait/landscape rotation.
 */
object PopupPositionMath {

    const val SCREENSHOT_PREVIEW_CLEARANCE_DP = 132
    const val EDGE_MARGIN_DP = 12

    fun computeLayout(
        screenWidthPx: Int,
        screenHeightPx: Int,
        topInsetPx: Int,
        bottomInsetPx: Int,
        cardWidthPx: Int,
        cardHeightPx: Int,
        fractionX: Float,
        fractionY: Float,
        avoidSystemScreenshotPreview: Boolean,
        screenshotPreviewClearancePx: Int,
        edgeMarginPx: Int
    ): PopupLayoutResult {
        val safeW = screenWidthPx.coerceAtLeast(1)
        val safeH = screenHeightPx.coerceAtLeast(1)
        val safeTop = topInsetPx.coerceAtLeast(0)
        val safeBottom = bottomInsetPx.coerceAtLeast(0)
        val safeEdge = edgeMarginPx.coerceAtLeast(0)
        val safeCardW = cardWidthPx.coerceAtLeast(0)
        val safeCardH = cardHeightPx.coerceAtLeast(0)

        val minTop = safeTop + safeEdge
        val maxBottom = (safeH - safeBottom - safeEdge).coerceAtLeast(minTop)
        val safeHeight = (maxBottom - minTop).coerceAtLeast(0)

        val minLeft = safeEdge
        val maxLeft = (safeW - safeEdge - safeCardW).coerceAtLeast(minLeft)
        val clampedX = minLeft + ((maxLeft - minLeft) * fractionX.coerceIn(0f, 1f)).roundToInt()

        // Vertical placement against the full safe zone first
        val fullAvailableY = (safeHeight - safeCardH).coerceAtLeast(0)
        var desiredTop = minTop + (fullAvailableY * fractionY.coerceIn(0f, 1f)).roundToInt()
        var wasClamped = false
        var appliedAvoidance = 0

        if (safeCardH >= safeHeight) {
            // Card is taller than safe area (e.g. very small screen or landscape): pin to top safe edge
            desiredTop = minTop
            wasClamped = true
        } else {
            val maxAllowedBottom = if (avoidSystemScreenshotPreview) {
                val clearance = screenshotPreviewClearancePx.coerceAtLeast(0)
                val raisedBottom = (maxBottom - clearance).coerceAtLeast(minTop + safeCardH)
                raisedBottom
            } else {
                maxBottom
            }

            if (desiredTop + safeCardH > maxAllowedBottom) {
                val beforeTop = desiredTop
                desiredTop = maxAllowedBottom - safeCardH
                if (avoidSystemScreenshotPreview && maxAllowedBottom < maxBottom) {
                    appliedAvoidance = (beforeTop - desiredTop).coerceAtLeast(0)
                }
                wasClamped = true
            }
            if (desiredTop < minTop) {
                desiredTop = minTop
                wasClamped = true
            }
        }

        // For TYPE_APPLICATION_OVERLAY without FLAG_LAYOUT_IN_SCREEN, y=0 starts below the status bar.
        val windowYOffset = (desiredTop - safeTop).coerceAtLeast(0)
        return PopupLayoutResult(
            leftPx = clampedX.coerceIn(minLeft, maxLeft),
            topPx = desiredTop,
            windowYOffsetPx = windowYOffset,
            wasClampedVertically = wasClamped,
            appliedPreviewAvoidancePx = appliedAvoidance
        )
    }

    /**
     * Converts a dragged card position (top-left inside the container) into normalized 0..1 fractions
     * within the usable safe area (excluding status bar and gesture bar).
     */
    fun fractionsFromTopLeft(
        containerWidthPx: Int,
        containerHeightPx: Int,
        topInsetPx: Int,
        bottomInsetPx: Int,
        cardWidthPx: Int,
        cardHeightPx: Int,
        leftPx: Float,
        topPx: Float,
        edgeMarginPx: Int
    ): Pair<Float, Float> {
        val minLeft = edgeMarginPx.coerceAtLeast(0).toFloat()
        val maxLeft = (containerWidthPx - edgeMarginPx.coerceAtLeast(0) - cardWidthPx).toFloat().coerceAtLeast(minLeft)
        val availX = (maxLeft - minLeft)
        val fracX = if (availX > 0f) ((leftPx - minLeft) / availX).coerceIn(0f, 1f) else 0.5f

        val minTop = (topInsetPx.coerceAtLeast(0) + edgeMarginPx.coerceAtLeast(0)).toFloat()
        val maxBottom = (containerHeightPx - bottomInsetPx.coerceAtLeast(0) - edgeMarginPx.coerceAtLeast(0)).toFloat().coerceAtLeast(minTop)
        val maxTop = (maxBottom - cardHeightPx).coerceAtLeast(minTop)
        val availY = (maxTop - minTop)
        val fracY = if (availY > 0f) ((topPx - minTop) / availY).coerceIn(0f, 1f) else 0.0f

        return fracX to fracY
    }
}
