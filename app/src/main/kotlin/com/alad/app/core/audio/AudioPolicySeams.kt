package com.alad.app.core.audio

import com.alad.app.core.config.AppConstants
import kotlin.math.sqrt

/**
 * Pure Kotlin gateway for Android AudioFocus operations so DynamicDuckingController
 * is deterministically testable on Windows JVM without Robolectric/Mockito.
 */
interface AudioFocusGateway {
    fun requestTransientMayDuck(): Boolean
    fun abandonFocus()
}

/**
 * G1 Dynamic speech-triggered AudioFocus controller:
 * - In dynamic_focus mode: requests AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK synchronously (<= 50ms)
 *   when AI PCM RMS exceeds [rmsThreshold] and abandons focus after [releaseDelayMs] (600ms +- 50ms)
 *   of silence, or immediately on mute / SUBTITLE_ONLY / stop.
 * - In static_mixer mode: holds steady focus while unmuted/non-subtitle-only and keeps
 *   isAiSpeakingDucking = false (contract §3.2).
 */
class DynamicDuckingController(
    private val gateway: AudioFocusGateway,
    private val monoClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val rmsThreshold: Float = DEFAULT_RMS_THRESHOLD,
    private val releaseDelayMs: Long = DEFAULT_RELEASE_DELAY_MS,
    private val onDuckingStateChanged: (Boolean) -> Unit = {}
) {
    private val lock = Any()

    private var duckingMode: String = AppConstants.BG_DUCK_DYNAMIC_FOCUS
    private var isDubbingMuted: Boolean = false
    private var dubbingVolume: Float = 1.0f
    private var isSubtitleOnly: Boolean = false
    private var isHoldingFocus: Boolean = false
    private var isDynamicDuckingActive: Boolean = false
    private var lastSpeechMonoMs: Long = Long.MIN_VALUE

    companion object {
        const val DEFAULT_RMS_THRESHOLD = 0.01f
        const val DEFAULT_RELEASE_DELAY_MS = 600L

        fun computePcm16LeRms(pcm: ByteArray, length: Int = pcm.size): Float {
            val safeLen = length.coerceIn(0, pcm.size)
            val samples = safeLen / 2
            if (samples <= 0) return 0f
            var sumSq = 0.0
            for (i in 0 until samples) {
                val idx = i * 2
                val low = pcm[idx].toInt() and 0xFF
                val high = pcm[idx + 1].toInt()
                val s = ((high shl 8) or low).toShort().toDouble() / 32768.0
                sumSq += s * s
            }
            return sqrt(sumSq / samples).toFloat()
        }
    }

    val isDuckingIndicatorActive: Boolean
        get() = synchronized(lock) { isDynamicDuckingActive }

    val hasAudioFocus: Boolean
        get() = synchronized(lock) { isHoldingFocus }

    fun configure(
        mode: String = duckingMode,
        muted: Boolean = isDubbingMuted,
        volume: Float = dubbingVolume,
        subtitleOnly: Boolean = isSubtitleOnly
    ) {
        val resolvedMode = AppConstants.resolveBgDuckingMode(mode)
        synchronized(lock) {
            val modeChanged = resolvedMode != duckingMode
            duckingMode = resolvedMode
            isDubbingMuted = muted
            dubbingVolume = volume.coerceIn(0f, 1f)
            isSubtitleOnly = subtitleOnly

            val silenced = isDubbingMuted || dubbingVolume <= 0.01f || isSubtitleOnly
            if (resolvedMode == AppConstants.BG_DUCK_STATIC_MIXER) {
                setDynamicDuckingLocked(false)
                if (isSubtitleOnly) {
                    abandonFocusLocked()
                } else if (!isHoldingFocus) {
                    if (gateway.requestTransientMayDuck()) {
                        isHoldingFocus = true
                    }
                }
            } else {
                // dynamic_focus
                if (modeChanged && isHoldingFocus && !isDynamicDuckingActive) {
                    abandonFocusLocked()
                }
                if (silenced) {
                    abandonFocusLocked()
                    setDynamicDuckingLocked(false)
                }
            }
        }
    }

    fun onAiPcmFrame(pcm: ByteArray, length: Int = pcm.size, nowMs: Long = monoClockMs()) {
        val rms = computePcm16LeRms(pcm, length)
        onAiRmsSample(rms, nowMs)
    }

    fun onAiRmsSample(rms: Float, nowMs: Long = monoClockMs()) {
        synchronized(lock) {
            if (isSubtitleOnly) {
                abandonFocusLocked()
                setDynamicDuckingLocked(false)
                return
            }
            if (duckingMode == AppConstants.BG_DUCK_STATIC_MIXER) {
                setDynamicDuckingLocked(false)
                if (!isHoldingFocus && gateway.requestTransientMayDuck()) {
                    isHoldingFocus = true
                }
                return
            }

            // dynamic_focus mode
            if (isDubbingMuted || dubbingVolume <= 0.01f) {
                abandonFocusLocked()
                setDynamicDuckingLocked(false)
                return
            }

            if (rms > rmsThreshold) {
                lastSpeechMonoMs = nowMs
                if (!isHoldingFocus) {
                    isHoldingFocus = gateway.requestTransientMayDuck()
                }
                setDynamicDuckingLocked(isHoldingFocus)
            } else {
                checkSilenceLocked(nowMs)
            }
        }
    }

    fun onSilenceTick(nowMs: Long = monoClockMs()) {
        synchronized(lock) {
            if (duckingMode == AppConstants.BG_DUCK_DYNAMIC_FOCUS) {
                checkSilenceLocked(nowMs)
            }
        }
    }

    fun remainingReleaseDelayMs(nowMs: Long = monoClockMs()): Long? {
        synchronized(lock) {
            if (duckingMode != AppConstants.BG_DUCK_DYNAMIC_FOCUS || !isHoldingFocus) return null
            if (lastSpeechMonoMs == Long.MIN_VALUE) return 0L
            val elapsed = (nowMs - lastSpeechMonoMs).coerceAtLeast(0L)
            return (releaseDelayMs - elapsed).coerceAtLeast(0L)
        }
    }

    fun stop() {
        synchronized(lock) {
            abandonFocusLocked()
            setDynamicDuckingLocked(false)
            lastSpeechMonoMs = Long.MIN_VALUE
        }
    }

    private fun checkSilenceLocked(nowMs: Long) {
        if (!isHoldingFocus) return
        if (lastSpeechMonoMs == Long.MIN_VALUE || (nowMs - lastSpeechMonoMs) >= releaseDelayMs) {
            abandonFocusLocked()
            setDynamicDuckingLocked(false)
        }
    }

    private fun abandonFocusLocked() {
        if (isHoldingFocus) {
            runCatching { gateway.abandonFocus() }
            isHoldingFocus = false
        }
    }

    private fun setDynamicDuckingLocked(active: Boolean) {
        if (isDynamicDuckingActive != active) {
            isDynamicDuckingActive = active
            onDuckingStateChanged(active)
        }
    }
}

/**
 * G1 STREAM_MUSIC floor & hardware-button guard:
 * - Enforces STREAM_MUSIC >= 1 strictly when isCapturing == true (AOSP post-volume capture).
 * - Allows 0 / MUTED cleanly when Idle (non-capturing).
 * - Filters ALAD's own setStreamVolume() writes with a 150ms debounce window so hardware volume
 *   button changes by the user are detected and preserved on stop().
 */
class VolumeFloorPolicy(
    private val monoClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val selfWriteDebounceMs: Long = DEFAULT_SELF_WRITE_DEBOUNCE_MS
) {
    private val lock = Any()
    private var initialMusicVolume: Int = -1
    private var maxMusicVolume: Int = 15
    private var lastAppWriteMonoMs: Long = Long.MIN_VALUE
    private var lastWrittenVolume: Int = -1
    private var appWroteVolume: Boolean = false
    private var userAdjustedVolume: Boolean = false

    companion object {
        const val DEFAULT_SELF_WRITE_DEBOUNCE_MS = 150L
    }

    fun initialize(initialVolume: Int, maxVolume: Int) {
        synchronized(lock) {
            initialMusicVolume = initialVolume
            maxMusicVolume = maxVolume.coerceAtLeast(1)
            lastAppWriteMonoMs = Long.MIN_VALUE
            lastWrittenVolume = initialVolume
            appWroteVolume = false
            userAdjustedVolume = false
        }
    }

    fun computeTargetVolume(volumeRatio: Float, isMuted: Boolean, isCapturing: Boolean): Int? {
        synchronized(lock) {
            val baseVol = initialMusicVolume
            if (baseVol < 0) return null
            if (baseVol == 0) return 0
            val raw = if (isMuted) {
                0
            } else {
                (baseVol * volumeRatio.coerceIn(0f, 1f)).toInt().coerceIn(0, maxMusicVolume)
            }
            return if (isCapturing) raw.coerceAtLeast(1) else raw
        }
    }

    fun recordAppWrite(targetVolume: Int, nowMs: Long = monoClockMs()) {
        synchronized(lock) {
            lastAppWriteMonoMs = nowMs
            lastWrittenVolume = targetVolume
            appWroteVolume = true
        }
    }

    fun onObservedSystemVolumeChange(currentVolume: Int, nowMs: Long = monoClockMs()): Boolean {
        synchronized(lock) {
            val elapsed = if (lastAppWriteMonoMs == Long.MIN_VALUE) {
                Long.MAX_VALUE
            } else {
                (nowMs - lastAppWriteMonoMs).coerceAtLeast(0L)
            }
            if (elapsed < selfWriteDebounceMs) {
                // Still inside debounce window after ALAD's write
                return false
            }
            if (currentVolume == lastWrittenVolume) {
                // Unrelated Settings.System broadcast (brightness, rotation, etc.) where STREAM_MUSIC did not change
                return false
            }
            userAdjustedVolume = true
            lastWrittenVolume = currentVolume
            return true
        }
    }

    fun getVolumeToRestore(): Int? {
        synchronized(lock) {
            if (initialMusicVolume < 0 || !appWroteVolume || userAdjustedVolume) return null
            return initialMusicVolume
        }
    }

    val hasUserAdjustedVolume: Boolean
        get() = synchronized(lock) { userAdjustedVolume }
}

/**
 * Edge-triggered DRM / ALLOW_CAPTURE_BY_NONE silence detector.
 * Triggers true once consecutive all-zero PCM reaches >= [thresholdMs] (6,000ms),
 * resets immediately to false on the first non-zero sample.
 */
class DrmSilenceDetector(
    private val thresholdMs: Long = DEFAULT_THRESHOLD_MS,
    private val frameDurationMs: Long = DEFAULT_FRAME_DURATION_MS
) {
    private var consecutiveZeroMs: Long = 0L
    private var warningActive: Boolean = false

    companion object {
        const val DEFAULT_THRESHOLD_MS = 6_000L
        const val DEFAULT_FRAME_DURATION_MS = 40L
    }

    val isWarningActive: Boolean
        get() = warningActive

    /**
     * Returns new warning state ONLY on edge transition (false->true or true->false), else null.
     */
    fun onPcmFrame(pcm: ByteArray, length: Int = pcm.size): Boolean? {
        val safeLen = length.coerceIn(0, pcm.size)
        var allZero = true
        for (i in 0 until safeLen) {
            if (pcm[i] != 0.toByte()) {
                allZero = false
                break
            }
        }
        return if (allZero) {
            consecutiveZeroMs += frameDurationMs
            if (!warningActive && consecutiveZeroMs >= thresholdMs) {
                warningActive = true
                true
            } else {
                null
            }
        } else {
            consecutiveZeroMs = 0L
            if (warningActive) {
                warningActive = false
                false
            } else {
                null
            }
        }
    }

    fun reset(): Boolean? {
        consecutiveZeroMs = 0L
        if (warningActive) {
            warningActive = false
            return false
        }
        return null
    }
}
