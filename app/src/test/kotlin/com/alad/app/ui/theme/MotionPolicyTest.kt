package com.alad.app.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SnapSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionPolicyTest {

    @Test
    fun standardUiDurationsAreStrictlyUnder300Ms() {
        assertTrue(AladMotion.standardUiDurationsMs.isNotEmpty())
        AladMotion.standardUiDurationsMs.forEach { durationMs ->
            assertTrue(
                "Standard UI duration $durationMs ms must be > 0 and < 300ms",
                durationMs in 1 until 300
            )
        }
        assertTrue(
            "Press feedback duration must be <= 150ms",
            AladMotion.DURATION_PRESS_MS <= 150
        )
    }

    @Test
    fun sheetDurationsAreWithin400MsBudget() {
        assertTrue(AladMotion.sheetDurationsMs.isNotEmpty())
        AladMotion.sheetDurationsMs.forEach { durationMs ->
            assertTrue(
                "Sheet duration $durationMs ms must be > 0 and <= 400ms",
                durationMs in 1..400
            )
        }
    }

    @Test
    fun scaleTokensNeverUseZeroScale() {
        assertTrue(AladMotion.PRESS_SCALE in 0.9f..0.99f)
        assertTrue(AladMotion.CTA_SWAP_SCALE > 0f)
        assertTrue(AladMotion.OVERLAY_ENTER_SCALE >= 0.95f)
    }

    @Test
    fun reducedMotionSnapsAllDurationsToZeroAndDisablesInfiniteLoops() {
        val reduced = MotionPolicy(reducedMotion = true, isForegroundActive = true)

        assertFalse(reduced.shouldAnimate)
        assertFalse(reduced.shouldRunInfiniteAnimations)
        assertFalse(AladMotion.shouldRunLoop(isActive = true, policy = reduced))

        AladMotion.standardUiDurationsMs.forEach { baseMs ->
            assertEquals(0, AladMotion.effectiveDurationMs(baseMs, reduced))
        }
        AladMotion.sheetDurationsMs.forEach { baseMs ->
            assertEquals(0, AladMotion.effectiveDurationMs(baseMs, reduced))
        }

        assertTrue(AladMotion.colorSpec<Float>(reduced) is SnapSpec)
        assertTrue(AladMotion.pressScaleSpec(reduced) is SnapSpec)
        assertTrue(AladMotion.amplitudeSpec(reduced) is SnapSpec)
        assertTrue(AladMotion.waveformHeightSpec(reduced) is SnapSpec)
        assertTrue(AladMotion.sheetContentSizeSpec(reduced) is SnapSpec)

        assertEquals(EnterTransition.None, AladMotion.liveStageEnter(reduced))
        assertEquals(ExitTransition.None, AladMotion.liveStageExit(reduced))
        assertEquals(EnterTransition.None, AladMotion.overlayEnter(reduced))
        assertEquals(ExitTransition.None, AladMotion.overlayExit(reduced))
    }

    @Test
    fun backgroundLifecycleHaltsWaveformAndEqLoops() {
        val backgrounded = MotionPolicy(reducedMotion = false, isForegroundActive = false)
        val foreground = MotionPolicy(reducedMotion = false, isForegroundActive = true)

        assertTrue(backgrounded.shouldAnimate)
        assertFalse(backgrounded.shouldRunInfiniteAnimations)
        assertFalse(AladMotion.shouldRunLoop(isActive = true, policy = backgrounded))

        assertTrue(foreground.shouldRunInfiniteAnimations)
        assertTrue(AladMotion.shouldRunLoop(isActive = true, policy = foreground))
        assertFalse(AladMotion.shouldRunLoop(isActive = false, policy = foreground))
    }
}
