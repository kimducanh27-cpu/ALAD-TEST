package com.alad.app.core.service

import com.alad.app.core.config.AppConstants

data class SafeAreaBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

data class SnapTarget(
    val side: String,
    val xPx: Int,
    val yPx: Int,
    val yFraction: Float
)

/**
 * Pure Kotlin edge-snapping, coordinate-conversion, and dismiss-target hit-testing helper
 * for Floating Pet. Free of Android View/Context dependencies for deterministic JVM testing.
 */
object OverlayEdgeSnap {
    const val FLING_VELOCITY_DP_PER_SEC = 450f
    const val SAFE_EDGE_MARGIN_DP = 8f
    const val PET_SIZE_DP = 56
    const val DISMISS_TARGET_SIZE_DP = 56
    const val IDLE_DIM_AFTER_MS = 10_000L
    const val IDLE_DIM_ALPHA = 0.65f
    const val SUBTITLE_DRAG_ALPHA = 0.25f
    const val SPEAKING_AMPLITUDE_THRESHOLD = 0.15f

    fun computeSnapTarget(
        currentX: Float,
        currentY: Float,
        velocityXPxPerSec: Float,
        density: Float,
        bounds: SafeAreaBounds,
        petSizePx: Int
    ): SnapTarget {
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val safePetSize = petSizePx.coerceAtLeast(1)
        val thresholdPx = FLING_VELOCITY_DP_PER_SEC * safeDensity

        val minX = bounds.left
        val maxX = maxOf(bounds.left, bounds.right - safePetSize)
        val minY = bounds.top
        val maxY = maxOf(bounds.top, bounds.bottom - safePetSize)

        val safeCurrentX = if (currentX.isFinite()) currentX else maxX.toFloat()
        val safeCurrentY = if (currentY.isFinite()) currentY else yPxForFraction(
            AppConstants.DEFAULT_OVERLAY_DOCK_Y_FRACTION,
            bounds,
            safePetSize
        ).toFloat()

        val side = when {
            velocityXPxPerSec.isFinite() && velocityXPxPerSec <= -thresholdPx -> AppConstants.OVERLAY_DOCK_LEFT
            velocityXPxPerSec.isFinite() && velocityXPxPerSec >= thresholdPx -> AppConstants.OVERLAY_DOCK_RIGHT
            else -> {
                val centerX = safeCurrentX + safePetSize / 2f
                val midX = (bounds.left + bounds.right) / 2f
                if (centerX < midX) AppConstants.OVERLAY_DOCK_LEFT else AppConstants.OVERLAY_DOCK_RIGHT
            }
        }

        val targetX = if (side == AppConstants.OVERLAY_DOCK_LEFT) minX else maxX
        val clampedY = safeCurrentY.toInt().coerceIn(minY, maxY)
        val availableHeight = maxY - minY
        val yFraction = if (availableHeight <= 0) {
            AppConstants.DEFAULT_OVERLAY_DOCK_Y_FRACTION
        } else {
            ((clampedY - minY).toFloat() / availableHeight.toFloat()).coerceIn(0f, 1f)
        }

        return SnapTarget(
            side = side,
            xPx = targetX,
            yPx = clampedY,
            yFraction = yFraction
        )
    }

    fun yPxForFraction(
        yFraction: Float,
        bounds: SafeAreaBounds,
        petSizePx: Int
    ): Int {
        val safeFraction = AppConstants.resolveOverlayDockYFraction(yFraction)
        val safePetSize = petSizePx.coerceAtLeast(1)
        val minY = bounds.top
        val maxY = maxOf(bounds.top, bounds.bottom - safePetSize)
        return (minY + (maxY - minY) * safeFraction).toInt().coerceIn(minY, maxY)
    }

    /**
     * Converts a Gravity.RIGHT x-inset into a Gravity.LEFT x-coordinate in one atomic step
     * so switching gravity on drag start never causes a single-frame jump.
     */
    fun rightGravityXToLeftGravityX(
        rightInsetX: Int,
        containerWidthPx: Int,
        viewWidthPx: Int
    ): Int {
        return (containerWidthPx - viewWidthPx - rightInsetX).coerceAtLeast(0)
    }

    fun isPointInsideRect(
        rawX: Float,
        rawY: Float,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): Boolean {
        if (!rawX.isFinite() || !rawY.isFinite()) return false
        return rawX >= left && rawX <= right && rawY >= top && rawY <= bottom
    }
}
