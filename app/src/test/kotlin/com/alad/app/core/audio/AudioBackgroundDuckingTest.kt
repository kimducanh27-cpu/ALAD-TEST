package com.alad.app.core.audio

import com.alad.app.core.config.AppConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioBackgroundDuckingTest {

    private class FakeAudioFocusGateway(private val grantResult: Boolean = true) : AudioFocusGateway {
        var requestCount = 0
        var abandonCount = 0
        var lastRequestTimeMs: Long? = null
        var lastAbandonTimeMs: Long? = null
        var clock: () -> Long = { 0L }

        override fun requestTransientMayDuck(): Boolean {
            requestCount++
            lastRequestTimeMs = clock()
            return grantResult
        }

        override fun abandonFocus() {
            abandonCount++
            lastAbandonTimeMs = clock()
        }
    }

    private fun makePcm16Frame(amplitude: Short, sampleCount: Int = 640): ByteArray {
        val out = ByteArray(sampleCount * 2)
        val low = (amplitude.toInt() and 0xFF).toByte()
        val high = ((amplitude.toInt() shr 8) and 0xFF).toByte()
        for (i in 0 until sampleCount) {
            out[i * 2] = low
            out[i * 2 + 1] = high
        }
        return out
    }

    @Test
    fun ac2_dynamicFocusActivatesWithin50msAndAbandonsAt600msPlusMinus50ms() {
        var nowMs = 1_000L
        val gateway = FakeAudioFocusGateway().apply { clock = { nowMs } }
        val indicatorHistory = mutableListOf<Boolean>()
        val controller = DynamicDuckingController(
            gateway = gateway,
            monoClockMs = { nowMs },
            onDuckingStateChanged = { indicatorHistory.add(it) }
        )
        controller.configure(mode = AppConstants.BG_DUCK_DYNAMIC_FOCUS, muted = false, volume = 1.0f, subtitleOnly = false)

        // Feed voiced AI PCM (amplitude 5000 -> RMS ~0.15 > 0.01) for 1,000ms
        val voiced = makePcm16Frame(5000)
        val startVoiceMs = nowMs
        controller.onAiPcmFrame(voiced, nowMs = nowMs)
        assertEquals(1, gateway.requestCount)
        assertTrue("Focus must activate <= 50ms", (gateway.lastRequestTimeMs!! - startVoiceMs) <= 50L)
        assertTrue(controller.isDuckingIndicatorActive)

        nowMs += 1_000L
        controller.onAiPcmFrame(voiced, nowMs = nowMs)
        assertEquals("Focus remains held without re-request churn", 1, gateway.requestCount)
        val lastSpeechMs = nowMs

        // Silence for 550ms -> still ducking
        val silent = makePcm16Frame(0)
        nowMs = lastSpeechMs + 550L
        controller.onAiPcmFrame(silent, nowMs = nowMs)
        assertEquals(0, gateway.abandonCount)
        assertTrue(controller.isDuckingIndicatorActive)
        assertEquals(50L, controller.remainingReleaseDelayMs(nowMs))

        // At 600ms silence -> abandonAudioFocusRequest() fires cleanly
        nowMs = lastSpeechMs + 600L
        controller.onSilenceTick(nowMs)
        assertEquals(1, gateway.abandonCount)
        assertEquals(600L, gateway.lastAbandonTimeMs!! - lastSpeechMs)
        assertFalse(controller.isDuckingIndicatorActive)
        assertEquals(listOf(true, false), indicatorHistory)
    }

    @Test
    fun ac2_muteSubtitleOnlyAndStaticMixerKeepDuckingIndicatorFalse() {
        var nowMs = 5_000L
        val gateway = FakeAudioFocusGateway().apply { clock = { nowMs } }
        val controller = DynamicDuckingController(gateway = gateway, monoClockMs = { nowMs })
        val voiced = makePcm16Frame(6000)

        controller.onAiPcmFrame(voiced, nowMs = nowMs)
        assertTrue(controller.isDuckingIndicatorActive)

        // Muting AI immediately abandons dynamic focus
        controller.configure(muted = true)
        assertEquals(1, gateway.abandonCount)
        assertFalse(controller.isDuckingIndicatorActive)

        // Unmute -> speak -> enter SUBTITLE_ONLY -> abandons focus immediately
        nowMs += 100L
        controller.configure(muted = false)
        controller.onAiPcmFrame(voiced, nowMs = nowMs)
        assertTrue(controller.isDuckingIndicatorActive)
        controller.configure(subtitleOnly = true)
        assertEquals(2, gateway.abandonCount)
        assertFalse(controller.isDuckingIndicatorActive)

        // Switch to static_mixer -> steady focus held, indicator MUST stay false (§3.2)
        controller.configure(mode = AppConstants.BG_DUCK_STATIC_MIXER, subtitleOnly = false)
        assertTrue(controller.hasAudioFocus)
        assertFalse(controller.isDuckingIndicatorActive)
        controller.onAiPcmFrame(voiced, nowMs = nowMs + 100L)
        assertFalse(controller.isDuckingIndicatorActive)
    }

    @Test
    fun ac2_volumeFloorLocksStreamMusicAtLeast1OnlyWhileCapturingAndRespects150msHardwareDebounce() {
        var nowMs = 10_000L
        val policy = VolumeFloorPolicy(monoClockMs = { nowMs }, selfWriteDebounceMs = 150L)
        policy.initialize(initialVolume = 10, maxVolume = 15)

        // While capturing (S2S): pulling original volume to 0f or muting MUST keep STREAM_MUSIC >= 1
        assertEquals(1, policy.computeTargetVolume(volumeRatio = 0f, isMuted = false, isCapturing = true))
        assertEquals(1, policy.computeTargetVolume(volumeRatio = 0.5f, isMuted = true, isCapturing = true))
        assertEquals(3, policy.computeTargetVolume(volumeRatio = 0.3f, isMuted = false, isCapturing = true))

        // While NOT capturing (Idle): 0 / MUTED is allowed cleanly
        assertEquals(0, policy.computeTargetVolume(volumeRatio = 0f, isMuted = false, isCapturing = false))
        assertEquals(0, policy.computeTargetVolume(volumeRatio = 0.5f, isMuted = true, isCapturing = false))

        // Before ALAD ever writes STREAM_MUSIC, stop() must not rewrite system volume (protects fine OEM steps)
        assertNull(policy.getVolumeToRestore())

        // Self-write inside 150ms debounce does NOT count as user hardware button press
        policy.recordAppWrite(targetVolume = 3, nowMs = nowMs)
        nowMs += 80L
        assertFalse(policy.onObservedSystemVolumeChange(currentVolume = 3, nowMs = nowMs))
        assertEquals(10, policy.getVolumeToRestore())

        // Unrelated Settings.System broadcast (brightness/rotation) after >= 150ms where STREAM_MUSIC is unchanged
        nowMs += 200L
        assertFalse(policy.onObservedSystemVolumeChange(currentVolume = 3, nowMs = nowMs))
        assertFalse(policy.hasUserAdjustedVolume)
        assertEquals(10, policy.getVolumeToRestore())

        // External hardware volume key change after >= 150ms preserves user's choice on stop
        nowMs += 100L
        assertTrue(policy.onObservedSystemVolumeChange(currentVolume = 7, nowMs = nowMs))
        assertTrue(policy.hasUserAdjustedVolume)
        assertNull("Must not overwrite user's hardware volume adjustment on stop", policy.getVolumeToRestore())
    }

    @Test
    fun ac2_drmSilenceDetectorEdgeTriggersAt6000msAndResetsOnFirstNonZeroFrame() {
        val detector = DrmSilenceDetector(thresholdMs = 6_000L, frameDurationMs = 40L)
        val zeroFrame = ByteArray(1280)
        val nonZeroFrame = makePcm16Frame(120)

        // 149 zero frames = 5,960ms -> still false
        repeat(149) {
            assertNull(detector.onPcmFrame(zeroFrame))
        }
        assertFalse(detector.isWarningActive)

        // Frame 150 = 6,000ms -> edge-trigger true ONCE
        assertEquals(true, detector.onPcmFrame(zeroFrame))
        assertTrue(detector.isWarningActive)

        // Frame 151+ -> null (no duplicate edge spam)
        assertNull(detector.onPcmFrame(zeroFrame))
        assertNull(detector.onPcmFrame(zeroFrame))

        // First non-zero frame -> immediately edge-triggers false
        assertEquals(false, detector.onPcmFrame(nonZeroFrame))
        assertFalse(detector.isWarningActive)
        assertNull(detector.onPcmFrame(nonZeroFrame))
    }

    @Test
    fun personaFilterAndGtcrnPcmConversionMatchReferenceBitForBit() {
        val src = ByteArray(128)
        for (i in 0 until 64) {
            val s = ((i - 32) * 700)
            src[i * 2] = (s and 0xFF).toByte()
            src[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }

        val personas = listOf("Charon", "Puck", "Aoede", "Fenrir", "Kore", "Unknown")
        val dst = ByteArray(256) // intentionally larger scratch buffer
        for (persona in personas) {
            val expected = ByteArray(src.size)
            var refPrev = 123.5f
            val gain = 1.15f
            for (i in 0 until 64) {
                val idx = i * 2
                val raw = ((src[idx + 1].toInt() shl 8) or (src[idx].toInt() and 0xFF)).toShort().toFloat()
                val filtered = when (persona) {
                    "Charon" -> ((raw * 0.70f) + (refPrev * 0.30f)) * 1.08f
                    "Puck" -> (raw * 0.85f) + ((raw - refPrev) * 0.28f)
                    "Aoede" -> (raw * 0.82f) + (refPrev * 0.18f)
                    "Fenrir" -> (raw * 0.90f) + ((raw - refPrev) * 0.18f)
                    "Kore" -> (raw * 0.75f) + (refPrev * 0.25f)
                    else -> raw
                }
                refPrev = filtered
                val scaled = (filtered * gain).coerceIn(-32767f, 32767f).toInt()
                expected[idx] = (scaled and 0xFF).toByte()
                expected[idx + 1] = ((scaled shr 8) and 0xFF).toByte()
            }

            val actualPrev = AudioPlayerManager.processPersonaPcm16Le(
                src = src,
                dst = dst,
                length = src.size,
                gain = gain,
                persona = persona,
                prevSampleIn = 123.5f
            )
            assertEquals("prevSample mismatch for $persona", refPrev, actualPrev, 0f)
            assertEquals("output bytes mismatch for $persona", expected.toList(), dst.copyOf(src.size).toList())
        }

        // Verify GTCRN PCM16 <-> Float scratch helpers
        val floats = FloatArray(64)
        val roundTrip = ByteArray(src.size)
        SherpaOnnxGtcrnEngine.pcm16LeToFloatInto(src, floats, 64)
        SherpaOnnxGtcrnEngine.floatToPcm16LeInto(floats, roundTrip, 64)
        for (i in 0 until 64) {
            val orig = ((src[i * 2 + 1].toInt() shl 8) or (src[i * 2].toInt() and 0xFF)).toShort().toInt()
            val rt = ((roundTrip[i * 2 + 1].toInt() shl 8) or (roundTrip[i * 2].toInt() and 0xFF)).toShort().toInt()
            assertTrue("PCM round-trip drift > 1 LSB at $i: $orig vs $rt", kotlin.math.abs(orig - rt) <= 1)
        }
    }
}
