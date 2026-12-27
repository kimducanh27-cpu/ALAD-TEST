package com.alad.app.ui.theme

import android.animation.ValueAnimator
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/**
 * Runtime motion policy derived from system Animator Duration Scale and Activity/Service lifecycle.
 *
 * - [reducedMotion] is true when system animators are disabled (`ValueAnimator.areAnimatorsEnabled() == false`).
 * - [isForegroundActive] is false once lifecycle hits `ON_STOP`, halting infinite loops in background.
 */
@Immutable
data class MotionPolicy(
    val reducedMotion: Boolean = false,
    val isForegroundActive: Boolean = true
) {
    val shouldAnimate: Boolean
        get() = !reducedMotion

    val shouldRunInfiniteAnimations: Boolean
        get() = !reducedMotion && isForegroundActive
}

/**
 * Single source of truth for all Editorial Quiet Ink motion tokens, durations, and animation specs.
 * All regular UI transitions stay strictly < 300ms; sheet choreography stays <= 400ms.
 * Reduced-motion branches snap instantaneously (0ms) and disable infinite animations.
 */
object AladMotion {
    const val DURATION_SNAP_MS = 0
    const val DURATION_AMP_MS = 80
    const val DURATION_PRESS_MS = 120
    const val DURATION_MICRO_MS = 180
    const val DURATION_STANDARD_MS = 220
    const val DURATION_SCREEN_MS = 260
    const val DURATION_EDGE_SNAP_MS = 260
    const val DURATION_SHEET_ENTER_MS = 320
    const val DURATION_SHEET_EXIT_MS = 240

    // Infinite ambient cycles (gated by shouldRunLoop)
    const val DURATION_WAVE_CYCLE_MS = 2400
    const val DURATION_EQ_PULSE_MS = 750

    // Scale floors (never scale(0))
    const val PRESS_SCALE = 0.97f
    const val CTA_SWAP_SCALE = 0.94f
    const val OVERLAY_ENTER_SCALE = 0.95f

    /**
     * All standard (non-sheet, non-infinite) UI durations for contract verification.
     */
    val standardUiDurationsMs: List<Int> = listOf(
        DURATION_AMP_MS,
        DURATION_PRESS_MS,
        DURATION_MICRO_MS,
        DURATION_STANDARD_MS,
        DURATION_SCREEN_MS,
        DURATION_EDGE_SNAP_MS
    )

    val sheetDurationsMs: List<Int> = listOf(
        DURATION_SHEET_ENTER_MS,
        DURATION_SHEET_EXIT_MS
    )

    fun effectiveDurationMs(baseMs: Int, policy: MotionPolicy): Int {
        return if (policy.reducedMotion) DURATION_SNAP_MS else baseMs
    }

    fun shouldRunLoop(isActive: Boolean, policy: MotionPolicy): Boolean {
        return isActive && policy.shouldRunInfiniteAnimations
    }

    fun <T> colorSpec(policy: MotionPolicy): FiniteAnimationSpec<T> {
        return if (policy.reducedMotion) {
            snap()
        } else {
            tween(durationMillis = DURATION_MICRO_MS, easing = FastOutSlowInEasing)
        }
    }

    const val HOP_TRANSLATION_DP = 4f

    fun pressScaleSpec(policy: MotionPolicy, calmMode: Boolean = false): FiniteAnimationSpec<Float> {
        return if (policy.reducedMotion) {
            snap()
        } else {
            spring(
                dampingRatio = if (calmMode) Spring.DampingRatioNoBouncy else 0.65f,
                stiffness = if (calmMode) Spring.StiffnessMedium else Spring.StiffnessMediumLow
            )
        }
    }

    /**
     * Interruptible spring for expanding pills/cards (inspired by Clean-Room smooth motion spec).
     */
    fun <T> smoothMorphSpec(policy: MotionPolicy, calmMode: Boolean = false): FiniteAnimationSpec<T> {
        return if (policy.reducedMotion) {
            snap()
        } else {
            spring(
                dampingRatio = if (calmMode) Spring.DampingRatioNoBouncy else Spring.DampingRatioLowBouncy,
                stiffness = if (calmMode) Spring.StiffnessMedium else Spring.StiffnessMediumLow
            )
        }
    }

    fun amplitudeSpec(policy: MotionPolicy): FiniteAnimationSpec<Float> {
        return if (policy.reducedMotion) {
            snap()
        } else {
            tween(durationMillis = DURATION_AMP_MS, easing = LinearEasing)
        }
    }

    fun waveformHeightSpec(policy: MotionPolicy): FiniteAnimationSpec<Dp> {
        return if (policy.reducedMotion) {
            snap()
        } else {
            tween(durationMillis = DURATION_STANDARD_MS, easing = FastOutSlowInEasing)
        }
    }

    fun sheetContentSizeSpec(policy: MotionPolicy): FiniteAnimationSpec<IntSize> {
        return if (policy.reducedMotion) {
            snap()
        } else {
            tween(durationMillis = DURATION_STANDARD_MS, easing = FastOutSlowInEasing)
        }
    }

    fun wavePhaseSpec(): InfiniteRepeatableSpec<Float> {
        return infiniteRepeatable(
            animation = tween(durationMillis = DURATION_WAVE_CYCLE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    }

    fun overlayEqPulseSpec(): InfiniteRepeatableSpec<Float> {
        return infiniteRepeatable(
            animation = tween(durationMillis = DURATION_EQ_PULSE_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        )
    }

    fun ctaContentTransform(policy: MotionPolicy): ContentTransform {
        if (policy.reducedMotion) {
            return EnterTransition.None togetherWith ExitTransition.None
        }
        val enter = fadeIn(
            animationSpec = tween(durationMillis = DURATION_MICRO_MS, easing = LinearOutSlowInEasing)
        ) + scaleIn(
            initialScale = CTA_SWAP_SCALE,
            animationSpec = tween(durationMillis = DURATION_MICRO_MS, easing = LinearOutSlowInEasing)
        )
        val exit = fadeOut(
            animationSpec = tween(durationMillis = DURATION_PRESS_MS, easing = FastOutSlowInEasing)
        )
        return enter togetherWith exit
    }

    fun liveStageEnter(policy: MotionPolicy): EnterTransition {
        if (policy.reducedMotion) return EnterTransition.None
        return fadeIn(
            animationSpec = tween(durationMillis = DURATION_STANDARD_MS, easing = LinearOutSlowInEasing)
        ) + expandVertically(
            animationSpec = tween(durationMillis = DURATION_STANDARD_MS, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Bottom
        )
    }

    fun liveStageExit(policy: MotionPolicy): ExitTransition {
        if (policy.reducedMotion) return ExitTransition.None
        return fadeOut(
            animationSpec = tween(durationMillis = DURATION_MICRO_MS, easing = FastOutSlowInEasing)
        ) + shrinkVertically(
            animationSpec = tween(durationMillis = DURATION_MICRO_MS, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Bottom
        )
    }

    fun screenTransition(forwardToSettings: Boolean, policy: MotionPolicy): ContentTransform {
        if (policy.reducedMotion) {
            return EnterTransition.None togetherWith ExitTransition.None
        }
        val enterOffsetSign = if (forwardToSettings) 1 else -1
        val exitOffsetSign = -enterOffsetSign
        val enter = slideInHorizontally(
            animationSpec = tween(durationMillis = DURATION_SCREEN_MS, easing = FastOutSlowInEasing),
            initialOffsetX = { fullWidth -> (fullWidth * 0.22f * enterOffsetSign).toInt() }
        ) + fadeIn(
            animationSpec = tween(durationMillis = DURATION_SCREEN_MS, easing = LinearOutSlowInEasing)
        )
        val exit = slideOutHorizontally(
            animationSpec = tween(durationMillis = DURATION_SCREEN_MS, easing = FastOutSlowInEasing),
            targetOffsetX = { fullWidth -> (fullWidth * 0.12f * exitOffsetSign).toInt() }
        ) + fadeOut(
            animationSpec = tween(durationMillis = DURATION_MICRO_MS, easing = FastOutSlowInEasing)
        )
        return enter togetherWith exit
    }

    fun overlayEnter(policy: MotionPolicy): EnterTransition {
        if (policy.reducedMotion) return EnterTransition.None
        return fadeIn(
            animationSpec = tween(durationMillis = DURATION_STANDARD_MS, easing = LinearOutSlowInEasing)
        ) + scaleIn(
            initialScale = OVERLAY_ENTER_SCALE,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    fun overlayExit(policy: MotionPolicy): ExitTransition {
        if (policy.reducedMotion) return ExitTransition.None
        return fadeOut(
            animationSpec = tween(durationMillis = DURATION_MICRO_MS, easing = FastOutSlowInEasing)
        ) + scaleOut(
            targetScale = OVERLAY_ENTER_SCALE,
            animationSpec = tween(durationMillis = DURATION_MICRO_MS, easing = FastOutSlowInEasing)
        )
    }

    fun areSystemAnimatorsEnabled(): Boolean {
        return runCatching { ValueAnimator.areAnimatorsEnabled() }.getOrDefault(true)
    }
}

@Composable
fun rememberMotionPolicy(): MotionPolicy {
    val lifecycleOwner = LocalLifecycleOwner.current
    var animatorsEnabled by remember {
        mutableStateOf(AladMotion.areSystemAnimatorsEnabled())
    }
    var isForegroundActive by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isForegroundActive = true
                }
                Lifecycle.Event.ON_RESUME -> {
                    isForegroundActive = true
                    animatorsEnabled = AladMotion.areSystemAnimatorsEnabled()
                }
                Lifecycle.Event.ON_STOP -> {
                    isForegroundActive = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return remember(animatorsEnabled, isForegroundActive) {
        MotionPolicy(
            reducedMotion = !animatorsEnabled,
            isForegroundActive = isForegroundActive
        )
    }
}
