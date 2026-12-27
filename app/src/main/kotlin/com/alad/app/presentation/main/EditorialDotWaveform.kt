package com.alad.app.presentation.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import com.alad.app.ui.theme.AladMotion
import com.alad.app.ui.theme.LocalEditorialColors
import com.alad.app.ui.theme.MotionPolicy
import com.alad.app.ui.theme.rememberMotionPolicy
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Editorial Quiet Ink dot-matrix acoustic waveform.
 * Flat monochrome ink dots in Idle; emerald-accented animated matrix in Live.
 * Automatically freezes when system animations are disabled (reduced motion) or app is stopped.
 */
@Composable
fun EditorialDotWaveform(
    isConnected: Boolean,
    amplitude: Float,
    compact: Boolean,
    modifier: Modifier = Modifier,
    motionPolicy: MotionPolicy = rememberMotionPolicy()
) {
    val animatedAmplitude by animateFloatAsState(
        targetValue = if (isConnected) amplitude.coerceIn(0.08f, 1f) else 0.14f,
        animationSpec = AladMotion.amplitudeSpec(motionPolicy),
        label = "eq_dot_amplitude"
    )

    val phase = if (AladMotion.shouldRunLoop(isActive = isConnected, policy = motionPolicy)) {
        val infiniteTransition = rememberInfiniteTransition(label = "eq_dot_wave")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 2f * PI.toFloat(),
            animationSpec = AladMotion.wavePhaseSpec(),
            label = "eq_dot_phase"
        ).value
    } else {
        0.55f
    }

    val editorial = LocalEditorialColors.current
    val coreColor by animateColorAsState(
        targetValue = if (isConnected) editorial.liveEmerald else editorial.waveInkCore,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "eq_dot_core_color"
    )
    val midColor by animateColorAsState(
        targetValue = if (isConnected) editorial.liveEmerald.copy(alpha = 0.55f) else editorial.waveInkMid,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "eq_dot_mid_color"
    )
    val edgeColor by animateColorAsState(
        targetValue = if (isConnected) editorial.liveEmerald.copy(alpha = 0.24f) else editorial.waveInkEdge,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "eq_dot_edge_color"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val columns = if (compact) 31 else 37
        val maxHalfRows = if (compact) 4 else 7
        val colStep = w / (columns + 1).toFloat()
        val rowStep = (h * 0.84f) / (maxHalfRows * 2 + 1).toFloat()
        val dotRadius = (minOf(colStep, rowStep) * 0.27f).coerceIn(1.5f, 3.2f)
        val centerY = h * 0.5f

        for (col in 0 until columns) {
            val normX = col.toFloat() / (columns - 1).coerceAtLeast(1).toFloat()
            val distFromCenter = abs(normX - 0.5f) * 2f
            val bell = (0.5f * (1f + cos(distFromCenter * PI.toFloat()))).coerceIn(0.08f, 1f)

            val energy = if (isConnected) {
                val w1 = 0.55f + 0.45f * sin(phase + normX * 4.5f * PI.toFloat())
                val w2 = 0.5f + 0.5f * sin(phase * 1.35f + normX * 7.2f * PI.toFloat())
                bell * (0.28f + 0.72f * animatedAmplitude) * (0.65f * w1 + 0.35f * w2)
            } else {
                val resting = 0.58f + 0.42f * sin(0.6f + normX * 3.8f * PI.toFloat())
                bell * (0.24f + 0.48f * resting)
            }

            val halfRows = (energy * maxHalfRows).roundToInt().coerceIn(0, maxHalfRows)
            val x = (col + 1) * colStep

            for (r in -halfRows..halfRows) {
                val y = centerY + r * rowStep
                val distRatio = if (maxHalfRows == 0) 0f else abs(r).toFloat() / maxHalfRows.toFloat()
                val color = when {
                    distFromCenter > 0.78f || distRatio > 0.72f -> edgeColor
                    distFromCenter > 0.45f || distRatio > 0.38f -> midColor
                    else -> coreColor
                }
                drawCircle(
                    color = color,
                    radius = dotRadius,
                    center = Offset(x, y)
                )
            }
        }
    }
}
