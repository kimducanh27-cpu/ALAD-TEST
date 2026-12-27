package com.alad.app.core.service

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.alad.app.R
import com.alad.app.core.config.AppConstants
import com.alad.app.data.repository.DubbingSessionRepository
import com.alad.app.ui.theme.AladMotion
import com.alad.app.ui.theme.LocalEditorialColors
import com.alad.app.ui.theme.LocalSmoothPastelColors
import com.alad.app.ui.theme.rememberMotionPolicy

enum class PetExpression {
    IDLE,
    LISTENING,
    SPEAKING,
    MUTED,
    DRAGGING
}

internal fun resolvePetExpression(
    isRunning: Boolean,
    isMuted: Boolean,
    amplitude: Float,
    isDragging: Boolean
): PetExpression = when {
    isDragging -> PetExpression.DRAGGING
    !isRunning -> PetExpression.IDLE
    isMuted -> PetExpression.MUTED
    amplitude.isFinite() && amplitude >= OverlayEdgeSnap.SPEAKING_AMPLITUDE_THRESHOLD -> PetExpression.SPEAKING
    else -> PetExpression.LISTENING
}

@Composable
fun AladFloatingPet(
    visible: Boolean,
    dockSide: String,
    isMenuExpanded: Boolean,
    isDragging: Boolean,
    isIdleDimmed: Boolean,
    isScreenInteractive: Boolean,
    onExitFinished: () -> Unit,
    onToggleMenu: () -> Unit,
    onSwitchDockSide: () -> Unit,
    onToggleDubbing: (Boolean) -> Unit,
    onToggleMutePersist: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val isRunning by DubbingSessionRepository.isDubbingRunning.collectAsState()
    val isMuted by DubbingSessionRepository.isDubbingMuted.collectAsState()
    val amplitude by DubbingSessionRepository.audioAmplitude.collectAsState()
    val isSubtitleVisible by DubbingSessionRepository.isSubtitleOverlayVisible.collectAsState()

    val motionPolicy = rememberMotionPolicy()
    val transitionState = androidx.compose.runtime.remember { MutableTransitionState(false) }

    LaunchedEffect(visible) {
        transitionState.targetState = visible
    }
    LaunchedEffect(transitionState.isIdle, transitionState.currentState, visible) {
        if (!visible && transitionState.isIdle && !transitionState.currentState) {
            onExitFinished()
        }
    }

    val expression = resolvePetExpression(
        isRunning = isRunning,
        isMuted = isMuted,
        amplitude = amplitude,
        isDragging = isDragging
    )

    val targetAlpha = if (isIdleDimmed && !isDragging && !isMenuExpanded && !isRunning) {
        OverlayEdgeSnap.IDLE_DIM_ALPHA
    } else {
        1f
    }
    val petAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "floating_pet_alpha"
    )

    val shouldAnimateLoop = AladMotion.shouldRunLoop(
        isActive = isScreenInteractive && !isIdleDimmed && !isDragging && (isRunning || expression == PetExpression.IDLE),
        policy = motionPolicy
    )

    val bobOffsetDp = if (shouldAnimateLoop) {
        val infiniteTransition = rememberInfiniteTransition(label = "pet_bob_transition")
        val bob by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = if (expression == PetExpression.SPEAKING) -2.5f else -1.2f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (expression == PetExpression.SPEAKING) 320 else 1400),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pet_bob_value"
        )
        bob
    } else {
        0f
    }

    AnimatedVisibility(
        visibleState = transitionState,
        enter = AladMotion.overlayEnter(motionPolicy),
        exit = AladMotion.overlayExit(motionPolicy),
        label = "floating_pet_visibility"
    ) {
        val isCompactWidth = LocalConfiguration.current.screenWidthDp < 320
        val isRightDocked = AppConstants.resolveOverlayDockSide(dockSide) == AppConstants.OVERLAY_DOCK_RIGHT

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.alpha(petAlpha)
        ) {
            if (isRightDocked && isMenuExpanded) {
                PetQuickActionPill(
                    isRunning = isRunning,
                    isMuted = isMuted,
                    isSubtitleVisible = isSubtitleVisible,
                    useTwoByTwoGrid = isCompactWidth,
                    onToggleDubbing = {
                        onToggleDubbing(isRunning)
                        onToggleMenu()
                    },
                    onToggleMute = {
                        val nextMuted = !isMuted
                        DubbingSessionRepository.setDubbingMuted(nextMuted)
                        onToggleMutePersist(nextMuted)
                        onToggleMenu()
                    },
                    onToggleSubtitles = {
                        DubbingSessionRepository.setSubtitleOverlayVisibility(!isSubtitleVisible)
                        onToggleMenu()
                    },
                    onClose = onClose
                )
            }

            PetAvatarBadge(
                expression = expression,
                isRunning = isRunning,
                isMuted = isMuted,
                isMenuExpanded = isMenuExpanded,
                bobOffsetDp = bobOffsetDp,
                onClick = onToggleMenu,
                onSwitchDockSide = onSwitchDockSide,
                onClose = onClose
            )

            if (!isRightDocked && isMenuExpanded) {
                PetQuickActionPill(
                    isRunning = isRunning,
                    isMuted = isMuted,
                    isSubtitleVisible = isSubtitleVisible,
                    useTwoByTwoGrid = isCompactWidth,
                    onToggleDubbing = {
                        onToggleDubbing(isRunning)
                        onToggleMenu()
                    },
                    onToggleMute = {
                        val nextMuted = !isMuted
                        DubbingSessionRepository.setDubbingMuted(nextMuted)
                        onToggleMutePersist(nextMuted)
                        onToggleMenu()
                    },
                    onToggleSubtitles = {
                        DubbingSessionRepository.setSubtitleOverlayVisibility(!isSubtitleVisible)
                        onToggleMenu()
                    },
                    onClose = onClose
                )
            }
        }
    }
}

@Composable
private fun PetAvatarBadge(
    expression: PetExpression,
    isRunning: Boolean,
    isMuted: Boolean,
    isMenuExpanded: Boolean,
    bobOffsetDp: Float,
    onClick: () -> Unit,
    onSwitchDockSide: () -> Unit,
    onClose: () -> Unit
) {
    val editorial = LocalEditorialColors.current
    val haptic = LocalHapticFeedback.current
    val petLabel = stringResource(R.string.cd_floating_pet)
    val openMenuLabel = stringResource(R.string.cd_pet_open_menu)
    val switchSideLabel = stringResource(R.string.cd_pet_switch_side)
    val closeLabel = stringResource(R.string.cd_close_widget)
    val stateDesc = stringResource(if (isRunning) R.string.state_on else R.string.state_off)

    val borderColor = when {
        isMenuExpanded -> MaterialTheme.colorScheme.primary
        isRunning && isMuted -> editorial.dangerStopCta
        isRunning -> editorial.liveEmerald
        else -> editorial.outlineHairline
    }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (isRunning || isMenuExpanded) 2.dp else 1.dp, borderColor),
        shadowElevation = 6.dp,
        modifier = Modifier
            .size(OverlayEdgeSnap.PET_SIZE_DP.dp)
            .clip(CircleShape)
            .semantics {
                contentDescription = petLabel
                stateDescription = stateDesc
                customActions = listOf(
                    CustomAccessibilityAction(openMenuLabel) {
                        onClick()
                        true
                    },
                    CustomAccessibilityAction(switchSideLabel) {
                        onSwitchDockSide()
                        true
                    },
                    CustomAccessibilityAction(closeLabel) {
                        onClose()
                        true
                    }
                )
            }
            .clickable(
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(OverlayEdgeSnap.PET_SIZE_DP.dp)
                .graphicsLayer {
                    translationY = bobOffsetDp * density
                }
        ) {
            PixelChibiFoxCanvas(
                expression = expression,
                headphoneColor = MaterialTheme.colorScheme.primary,
                ledColor = when {
                    isRunning && isMuted -> editorial.dangerStopCta
                    isRunning -> editorial.liveEmerald
                    else -> MaterialTheme.colorScheme.outline
                },
                modifier = Modifier.size(40.dp)
            )
        }
    }
}

/**
 * 100% clean-room 16x16 pixel-art chibi fox wearing mini headphones drawn via Compose Canvas.
 */
@Composable
private fun PixelChibiFoxCanvas(
    expression: PetExpression,
    headphoneColor: Color,
    ledColor: Color,
    modifier: Modifier = Modifier
) {
    val furOrange = Color(0xFFF97316)
    val furLight = Color(0xFFFFB067)
    val cream = Color(0xFFFFF7ED)
    val darkInk = Color(0xFF1C1917)
    val blush = Color(0xFFFDA4AF)

    Canvas(modifier = modifier) {
        val cell = size.width / 16f
        fun px(x: Int, y: Int, color: Color) {
            drawRect(
                color = color,
                topLeft = Offset(x * cell, y * cell),
                size = Size(cell + 0.5f, cell + 0.5f)
            )
        }

        // Headphone headband arch
        for (x in 5..10) px(x, 1, headphoneColor)
        px(4, 2, headphoneColor); px(11, 2, headphoneColor)
        px(3, 3, headphoneColor); px(12, 3, headphoneColor)

        // Fox ears (perked higher when dragging)
        val earTop = if (expression == PetExpression.DRAGGING) 1 else 2
        px(3, earTop, furOrange); px(4, earTop + 1, furOrange); px(3, earTop + 1, furOrange)
        px(4, earTop + 2, cream); px(3, earTop + 2, furOrange)
        px(12, earTop, furOrange); px(11, earTop + 1, furOrange); px(12, earTop + 1, furOrange)
        px(11, earTop + 2, cream); px(12, earTop + 2, furOrange)

        // Head silhouette
        for (x in 4..11) px(x, 4, furOrange)
        for (x in 3..12) px(x, 5, furOrange)
        for (x in 3..12) px(x, 6, furOrange)
        for (x in 3..12) px(x, 7, furOrange)
        for (x in 3..12) px(x, 8, furOrange)
        for (x in 4..11) px(x, 9, furOrange)
        for (x in 5..10) px(x, 10, cream)
        for (x in 6..9) px(x, 11, cream)

        // Forehead highlight
        px(7, 5, furLight); px(8, 5, furLight)

        // White cheeks
        px(4, 8, cream); px(5, 8, cream); px(10, 8, cream); px(11, 8, cream)
        px(4, 9, cream); px(5, 9, cream); px(10, 9, cream); px(11, 9, cream)
        px(5, 9, blush); px(10, 9, blush)

        // Mini headphone earcups + status LED
        for (y in 6..9) {
            px(2, y, headphoneColor)
            px(13, y, headphoneColor)
        }
        px(1, 7, ledColor); px(1, 8, ledColor)
        px(14, 7, ledColor); px(14, 8, ledColor)

        // Eyes by expression
        when (expression) {
            PetExpression.IDLE -> {
                px(5, 7, darkInk); px(6, 7, darkInk)
                px(9, 7, darkInk); px(10, 7, darkInk)
            }
            PetExpression.LISTENING, PetExpression.SPEAKING -> {
                px(5, 6, darkInk); px(5, 7, darkInk); px(6, 7, cream)
                px(10, 6, darkInk); px(10, 7, darkInk); px(9, 7, cream)
            }
            PetExpression.MUTED -> {
                // Closed calm eyes when muted
                px(5, 7, darkInk); px(6, 7, darkInk)
                px(9, 7, darkInk); px(10, 7, darkInk)
            }
            PetExpression.DRAGGING -> {
                // Wide eyes when dragged
                px(5, 6, darkInk); px(6, 6, darkInk); px(5, 7, darkInk)
                px(9, 6, darkInk); px(10, 6, darkInk); px(10, 7, darkInk)
            }
        }

        // Nose & mouth
        px(7, 9, darkInk); px(8, 9, darkInk)
        when (expression) {
            PetExpression.SPEAKING -> {
                px(7, 10, darkInk); px(8, 10, darkInk)
            }
            PetExpression.MUTED -> {
                px(6, 10, ledColor); px(7, 10, ledColor); px(8, 10, ledColor); px(9, 10, ledColor)
            }
            else -> {
                px(7, 10, cream); px(8, 10, cream)
            }
        }

        // Tiny scarf/collar & paws at bottom
        for (x in 5..10) px(x, 12, headphoneColor)
        for (x in 5..10) px(x, 13, furOrange)
        px(6, 14, cream); px(9, 14, cream)
    }
}

@Composable
private fun PetQuickActionPill(
    isRunning: Boolean,
    isMuted: Boolean,
    isSubtitleVisible: Boolean,
    useTwoByTwoGrid: Boolean,
    onToggleDubbing: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSubtitles: () -> Unit,
    onClose: () -> Unit
) {
    val editorial = LocalEditorialColors.current
    val haptic = LocalHapticFeedback.current

    val startStopButton: @Composable () -> Unit = {
        FilledTonalIconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onToggleDubbing()
            },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (isRunning) editorial.dangerStopCta else MaterialTheme.colorScheme.primary,
                contentColor = if (isRunning) editorial.onDangerStopCta else MaterialTheme.colorScheme.onPrimary
            ),
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = if (isRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                contentDescription = stringResource(if (isRunning) R.string.btn_stop else R.string.btn_start),
                modifier = Modifier.size(20.dp)
            )
        }
    }

    val muteButton: @Composable () -> Unit = {
        val muteStateDesc = stringResource(if (isMuted) R.string.state_on else R.string.state_off)
        FilledTonalIconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleMute()
            },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (isMuted) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (isMuted) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
            ),
            modifier = Modifier
                .size(48.dp)
                .semantics {
                    selected = isMuted
                    stateDescription = muteStateDesc
                }
        ) {
            Icon(
                imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = stringResource(if (isMuted) R.string.cd_unmute_dubbing else R.string.cd_mute_dubbing),
                modifier = Modifier.size(20.dp)
            )
        }
    }

    val subtitlesButton: @Composable () -> Unit = {
        val subtitleStateDesc = stringResource(if (isSubtitleVisible) R.string.state_on else R.string.state_off)
        FilledTonalIconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleSubtitles()
            },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (isSubtitleVisible) editorial.liveEmeraldContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (isSubtitleVisible) editorial.liveEmerald else MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier
                .size(48.dp)
                .semantics {
                    selected = isSubtitleVisible
                    stateDescription = subtitleStateDesc
                }
        ) {
            Icon(
                imageVector = if (isSubtitleVisible) Icons.Default.Subtitles else Icons.Default.VisibilityOff,
                contentDescription = stringResource(R.string.cd_toggle_subtitles),
                modifier = Modifier.size(20.dp)
            )
        }
    }

    val closeButton: @Composable () -> Unit = {
        FilledTonalIconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClose()
            },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.cd_close_widget),
                modifier = Modifier.size(20.dp)
            )
        }
    }

    val smooth = LocalSmoothPastelColors.current
    Surface(
        shape = RoundedCornerShape(if (useTwoByTwoGrid) 24.dp else 999.dp),
        color = smooth.card,
        border = BorderStroke(1.dp, smooth.hairline),
        shadowElevation = 6.dp
    ) {
        if (useTwoByTwoGrid) {
            Column(
                modifier = Modifier.padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    startStopButton()
                    muteButton()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    subtitlesButton()
                    closeButton()
                }
            }
        } else {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                startStopButton()
                muteButton()
                subtitlesButton()
                closeButton()
            }
        }
    }
}

@Composable
fun FloatingDismissTarget(
    isHighlighted: Boolean
) {
    val editorial = LocalEditorialColors.current
    val smooth = LocalSmoothPastelColors.current
    val label = stringResource(R.string.cd_pet_dismiss_target)

    Surface(
        shape = CircleShape,
        color = if (isHighlighted) {
            editorial.dangerStopCta
        } else {
            smooth.cardBlush
        },
        border = BorderStroke(
            width = if (isHighlighted) 2.dp else 1.5.dp,
            color = editorial.dangerStopCta
        ),
        shadowElevation = 8.dp,
        modifier = Modifier
            .size(OverlayEdgeSnap.DISMISS_TARGET_SIZE_DP.dp)
            .semantics { contentDescription = label }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = null,
                tint = if (isHighlighted) {
                    editorial.onDangerStopCta
                } else {
                    editorial.dangerStopCta
                },
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
