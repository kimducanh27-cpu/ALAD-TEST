package com.alad.app.core.service

import com.alad.app.core.config.AppConstants
import com.alad.app.ui.theme.AladMotion
import com.alad.app.ui.theme.MotionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayEdgeSnapTest {

    private val defaultBounds = SafeAreaBounds(left = 24, top = 120, right = 1056, bottom = 2160)
    private val petSizePx = 168 // 56dp @ 3x density
    private val density = 3f

    @Test
    fun resolveOverlayDockSideAndYFractionCoverValidOutOfRangeAndNonFinite() {
        assertEquals(AppConstants.OVERLAY_DOCK_LEFT, AppConstants.resolveOverlayDockSide("left"))
        assertEquals(AppConstants.OVERLAY_DOCK_LEFT, AppConstants.resolveOverlayDockSide(" LEFT "))
        assertEquals(AppConstants.OVERLAY_DOCK_RIGHT, AppConstants.resolveOverlayDockSide("right"))
        assertEquals(AppConstants.OVERLAY_DOCK_RIGHT, AppConstants.resolveOverlayDockSide(null))
        assertEquals(AppConstants.OVERLAY_DOCK_RIGHT, AppConstants.resolveOverlayDockSide("center"))

        assertEquals(0.5f, AppConstants.resolveOverlayDockYFraction(0.5f), 0.0001f)
        assertEquals(0f, AppConstants.resolveOverlayDockYFraction(-1f), 0.0001f)
        assertEquals(1f, AppConstants.resolveOverlayDockYFraction(2f), 0.0001f)
        assertEquals(0.62f, AppConstants.resolveOverlayDockYFraction(null), 0.0001f)
        assertEquals(0.62f, AppConstants.resolveOverlayDockYFraction(Float.NaN), 0.0001f)
        assertEquals(0.62f, AppConstants.resolveOverlayDockYFraction(Float.POSITIVE_INFINITY), 0.0001f)
        assertEquals(0.62f, AppConstants.resolveOverlayDockYFraction(Float.NEGATIVE_INFINITY), 0.0001f)
    }

    @Test
    fun slowDropSnapsToNearestEdgeWithinSafeArea() {
        val snapLeft = OverlayEdgeSnap.computeSnapTarget(
            currentX = 200f,
            currentY = 1000f,
            velocityXPxPerSec = 0f,
            density = density,
            bounds = defaultBounds,
            petSizePx = petSizePx
        )
        assertEquals(AppConstants.OVERLAY_DOCK_LEFT, snapLeft.side)
        assertEquals(defaultBounds.left, snapLeft.xPx)
        assertEquals(1000, snapLeft.yPx)
        assertTrue(snapLeft.yFraction in 0f..1f)

        val snapRight = OverlayEdgeSnap.computeSnapTarget(
            currentX = 700f,
            currentY = 1000f,
            velocityXPxPerSec = 100f,
            density = density,
            bounds = defaultBounds,
            petSizePx = petSizePx
        )
        assertEquals(AppConstants.OVERLAY_DOCK_RIGHT, snapRight.side)
        assertEquals(defaultBounds.right - petSizePx, snapRight.xPx)
    }

    @Test
    fun fastHorizontalFlingOverridesNearestEdgeAtDensityScaledThreshold() {
        // Near right edge, but flung left >= 450 * 3 = 1350 px/s -> snaps LEFT
        val flingLeft = OverlayEdgeSnap.computeSnapTarget(
            currentX = 800f,
            currentY = 600f,
            velocityXPxPerSec = -(OverlayEdgeSnap.FLING_VELOCITY_DP_PER_SEC * density),
            density = density,
            bounds = defaultBounds,
            petSizePx = petSizePx
        )
        assertEquals(AppConstants.OVERLAY_DOCK_LEFT, flingLeft.side)
        assertEquals(defaultBounds.left, flingLeft.xPx)

        // Near left edge, but flung right >= 1350 px/s -> snaps RIGHT
        val flingRight = OverlayEdgeSnap.computeSnapTarget(
            currentX = 60f,
            currentY = 600f,
            velocityXPxPerSec = OverlayEdgeSnap.FLING_VELOCITY_DP_PER_SEC * density,
            density = density,
            bounds = defaultBounds,
            petSizePx = petSizePx
        )
        assertEquals(AppConstants.OVERLAY_DOCK_RIGHT, flingRight.side)
        assertEquals(defaultBounds.right - petSizePx, flingRight.xPx)
    }

    @Test
    fun degenerateZeroHeightBoundsNeverProduceNaNOrOutOfBounds() {
        val tinyBounds = SafeAreaBounds(left = 16, top = 100, right = 400, bottom = 150)
        val snap = OverlayEdgeSnap.computeSnapTarget(
            currentX = Float.NaN,
            currentY = Float.POSITIVE_INFINITY,
            velocityXPxPerSec = Float.NaN,
            density = 0f,
            bounds = tinyBounds,
            petSizePx = petSizePx
        )
        assertTrue(snap.yFraction.isFinite())
        assertEquals(AppConstants.DEFAULT_OVERLAY_DOCK_Y_FRACTION, snap.yFraction, 0.0001f)
        assertEquals(tinyBounds.top, snap.yPx)
    }

    @Test
    fun gravityConversionHitTestAndEdgeSnapMotionTokenSatisfyContract() {
        assertEquals(
            888,
            OverlayEdgeSnap.rightGravityXToLeftGravityX(
                rightInsetX = 24,
                containerWidthPx = 1080,
                viewWidthPx = 168
            )
        )
        assertTrue(OverlayEdgeSnap.isPointInsideRect(540f, 2000f, left = 456, top = 1916, right = 624, bottom = 2084))
        assertFalse(OverlayEdgeSnap.isPointInsideRect(100f, 2000f, left = 456, top = 1916, right = 624, bottom = 2084))
        assertFalse(OverlayEdgeSnap.isPointInsideRect(Float.NaN, 2000f, left = 456, top = 1916, right = 624, bottom = 2084))

        assertTrue(AladMotion.DURATION_EDGE_SNAP_MS in 1..260)
        assertEquals(
            0,
            AladMotion.effectiveDurationMs(
                AladMotion.DURATION_EDGE_SNAP_MS,
                MotionPolicy(reducedMotion = true)
            )
        )
    }
}
