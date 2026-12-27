package com.alad.app.core.audio

import android.app.Instrumentation
import android.os.Bundle
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.alad.app.core.config.AppConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class DeviceAudioVerificationTest {

    companion object {
        private const val TAG = "AladAudio"
        private const val WARMUP_FRAMES = 15
        private const val BENCHMARK_FRAMES = 200
        private const val P95_LIMIT_MS = 15.0
    }

    @Test
    fun gtcrnNativeArm64LatencyAndInvariantVerification() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = SherpaOnnxGtcrnEngine(
            context = context,
            assetName = AppConstants.GTCRN_MODEL_ASSET_NAME,
            numThreads = 2
        )

        try {
            val frames = List(WARMUP_FRAMES + BENCHMARK_FRAMES) { idx ->
                generateSyntheticSpeechPlusNoise16kFrame(
                    frameIndex = idx,
                    numBytes = AudioCaptureManager.CHUNK_SIZE
                )
            }

            // Warm up ONNX Runtime CPU threads & STFT buffers
            for (i in 0 until WARMUP_FRAMES) {
                val out = engine.denoiseFrame(frames[i])
                assertEquals(
                    "Warmup frame $i byte length changed",
                    AudioCaptureManager.CHUNK_SIZE,
                    out.size
                )
            }

            val latenciesMs = DoubleArray(BENCHMARK_FRAMES)
            var rmsSum = 0.0
            for (i in 0 until BENCHMARK_FRAMES) {
                val input = frames[WARMUP_FRAMES + i]
                val t0 = System.nanoTime()
                val out = engine.denoiseFrame(input)
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0

                assertEquals(
                    "Benchmark frame $i byte length changed",
                    AudioCaptureManager.CHUNK_SIZE,
                    out.size
                )
                latenciesMs[i] = elapsedMs
                rmsSum += computePcm16Rms(out)
            }

            val sorted = latenciesMs.sortedArray()
            val minMs = sorted.first()
            val maxMs = sorted.last()
            val meanMs = latenciesMs.average()
            val p50Ms = percentile(sorted, 0.50)
            val p95Ms = percentile(sorted, 0.95)
            val p99Ms = percentile(sorted, 0.99)
            val meanOutRms = rmsSum / BENCHMARK_FRAMES

            reportMetric(
                "GTCRN_BENCHMARK frames=$BENCHMARK_FRAMES minMs=${"%.3f".format(minMs)} " +
                    "meanMs=${"%.3f".format(meanMs)} p50Ms=${"%.3f".format(p50Ms)} " +
                    "p95Ms=${"%.3f".format(p95Ms)} p99Ms=${"%.3f".format(p99Ms)} " +
                    "maxMs=${"%.3f".format(maxMs)} meanOutRms=${"%.4f".format(meanOutRms)}"
            )

            assertTrue(
                "GTCRN denoised output collapsed to silence (meanOutRms=$meanOutRms)",
                meanOutRms > 0.001
            )
            assertTrue(
                "GTCRN ARM64 p95 (${"%.3f".format(p95Ms)} ms) exceeded budget $P95_LIMIT_MS ms",
                p95Ms <= P95_LIMIT_MS
            )
        } finally {
            engine.release()
        }
    }

    @Test
    fun gtcrnPinUnpinConcurrentTeardownOnRealNativeEngine() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val suppressor = GtcrnNoiseSuppressor.createForAndroid(context)
        val inputFrame = generateSyntheticSpeechPlusNoise16kFrame(0, AudioCaptureManager.CHUNK_SIZE)
        val running = AtomicBoolean(true)
        val workerError = AtomicReference<Throwable?>(null)
        val framesProcessed = java.util.concurrent.atomic.AtomicInteger(0)

        assertTrue("GTCRN native load failed", suppressor.setEnabled(true))
        assertTrue(suppressor.isLoaded)

        val worker = Thread({
            try {
                while (running.get()) {
                    val out = suppressor.processFrame(inputFrame)
                    if (out.size != inputFrame.size) {
                        throw AssertionError("Frame size mismatch: ${out.size}")
                    }
                    framesProcessed.incrementAndGet()
                }
            } catch (t: Throwable) {
                workerError.compareAndSet(null, t)
            }
        }, "GtcrnStressCaptureThread")
        worker.start()

        try {
            repeat(3) {
                Thread.sleep(60)
                assertTrue(suppressor.setEnabled(false))
                Thread.sleep(30)
                assertTrue(suppressor.setEnabled(true))
            }
            Thread.sleep(60)
            suppressor.markClosingAndReleaseIfIdle()
        } finally {
            running.set(false)
            worker.join(2_000)
            suppressor.markClosingAndReleaseIfIdle()
        }

        val err = workerError.get()
        assertEquals("Unexpected concurrent GTCRN worker error: $err", null, err)
        assertTrue("Worker should have processed frames", framesProcessed.get() > 10)
        reportMetric("GTCRN_PIN_UNPIN_STRESS passed framesProcessed=${framesProcessed.get()}")
    }

    @Test
    fun audioPlayerDynamicsProcessingAndDynamicDuckingOnHardware() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val events = CopyOnWriteArrayList<Pair<Boolean, Long>>()
        val duckedLatch = CountDownLatch(1)
        val unduckedLatch = CountDownLatch(1)
        val tStart = System.nanoTime()

        val player = AudioPlayerManager(
            context = context,
            onDuckingStateChanged = { active ->
                val elapsedMs = (System.nanoTime() - tStart) / 1_000_000L
                events.add(active to elapsedMs)
                if (active) {
                    duckedLatch.countDown()
                } else if (duckedLatch.count == 0L) {
                    unduckedLatch.countDown()
                }
            }
        )

        try {
            player.setBgDuckingMode(AppConstants.BG_DUCK_DYNAMIC_FOCUS)
            player.setVoiceClarityEqEnabled(true)
            player.start()

            // Verify DynamicsProcessing hot-toggle on real device
            val dpField = AudioPlayerManager::class.java.getDeclaredField("dynamicsProcessing").apply { isAccessible = true }
            val dpObj = dpField.get(player)
            player.setVoiceClarityEqEnabled(false)
            player.setVoiceClarityEqEnabled(true)

            reportMetric("AUDIO_FX dynamicsProcessingAttached=${dpObj != null}")

            // Feed gentle 24 kHz mono speech-level tone (~800ms total)
            val speechChunk = generateSoftTone24kChunk(durationMs = 50, amplitude = 0.14)
            val firstChunkSentMs = (System.nanoTime() - tStart) / 1_000_000L
            repeat(16) {
                player.playAudioData(speechChunk)
                Thread.sleep(45)
            }
            val lastChunkSentMs = (System.nanoTime() - tStart) / 1_000_000L

            assertTrue(
                "Expected isAiSpeakingDucking=true during AI speech",
                duckedLatch.await(1_500, TimeUnit.MILLISECONDS)
            )
            assertTrue(
                "Expected isAiSpeakingDucking=false after 600ms silence",
                unduckedLatch.await(2_500, TimeUnit.MILLISECONDS)
            )

            val firstDuckMs = events.first { it.first }.second - firstChunkSentMs
            val unduckDeltaMs = events.last { !it.first }.second - lastChunkSentMs
            reportMetric(
                "DUCKING_HW_CHECK duckTriggerDeltaMs=$firstDuckMs unduckAfterLastChunkMs=$unduckDeltaMs events=$events"
            )
            assertTrue("Duck should release after silence (>=350ms), was $unduckDeltaMs", unduckDeltaMs >= 350L)
            assertFalse("Final ducking state must be false", events.last().first)
        } finally {
            player.stop()
        }
    }

    /**
     * Focused 2.4s speech + 1.2s silence burst intended to run while background media plays,
     * allowing external verification via `dumpsys media_session` + `adb logcat -s AladAudio`.
     */
    @Test
    fun liveDuckUnduckBurstForMediaSessionCheck() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val duckedLatch = CountDownLatch(1)
        val unduckedLatch = CountDownLatch(1)

        val player = AudioPlayerManager(
            context = context,
            onDuckingStateChanged = { active ->
                if (active) {
                    duckedLatch.countDown()
                } else if (duckedLatch.count == 0L) {
                    unduckedLatch.countDown()
                }
            }
        )

        try {
            player.setBgDuckingMode(AppConstants.BG_DUCK_DYNAMIC_FOCUS)
            player.setVoiceClarityEqEnabled(true)
            player.start()

            Log.i(TAG, "LIVE_MEDIA_DUCK_TEST_BEGIN")
            val speechChunk = generateSoftTone24kChunk(durationMs = 50, amplitude = 0.12)
            repeat(45) {
                player.playAudioData(speechChunk)
                Thread.sleep(50)
            }

            assertTrue("Expected duck active during burst", duckedLatch.await(1_000, TimeUnit.MILLISECONDS))
            assertTrue("Expected duck release after burst", unduckedLatch.await(2_500, TimeUnit.MILLISECONDS))
            Thread.sleep(500)
            Log.i(TAG, "LIVE_MEDIA_DUCK_TEST_END")
        } finally {
            player.stop()
        }
    }

    private fun generateSyntheticSpeechPlusNoise16kFrame(frameIndex: Int, numBytes: Int): ByteArray {
        val samples = numBytes / 2
        val out = ByteArray(numBytes)
        val baseSample = frameIndex * samples
        var lcg = 1234567 + frameIndex * 7919
        for (i in 0 until samples) {
            val t = (baseSample + i) / 16000.0
            // Speech-like harmonics (220Hz + 440Hz + 880Hz) + pseudo-random noise floor
            val speech = 0.30 * sin(2.0 * PI * 220.0 * t) +
                0.18 * sin(2.0 * PI * 440.0 * t) +
                0.10 * sin(2.0 * PI * 880.0 * t)
            lcg = lcg * 1103515245 + 12345
            val noise = (((lcg ushr 16) and 0x7FFF) / 32767.0 - 0.5) * 0.16
            val pcm = ((speech + noise) * 32767.0).coerceIn(-32768.0, 32767.0).toInt()
            val idx = i * 2
            out[idx] = (pcm and 0xFF).toByte()
            out[idx + 1] = ((pcm shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun generateSoftTone24kChunk(durationMs: Int, amplitude: Double): ByteArray {
        val samples = (24000 * durationMs) / 1000
        val out = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val t = i / 24000.0
            val sample = (sin(2.0 * PI * 440.0 * t) * amplitude * 32767.0)
                .coerceIn(-32768.0, 32767.0)
                .toInt()
            val idx = i * 2
            out[idx] = (sample and 0xFF).toByte()
            out[idx + 1] = ((sample shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun computePcm16Rms(pcm16Le: ByteArray): Double {
        val samples = pcm16Le.size / 2
        if (samples <= 0) return 0.0
        var sumSq = 0.0
        for (i in 0 until samples) {
            val idx = i * 2
            val low = pcm16Le[idx].toInt() and 0xFF
            val high = pcm16Le[idx + 1].toInt()
            val s = ((high shl 8) or low).toShort() / 32768.0
            sumSq += s * s
        }
        return sqrt(sumSq / samples)
    }

    private fun reportMetric(line: String) {
        Log.i(TAG, line)
        val bundle = Bundle().apply {
            putString(Instrumentation.REPORT_KEY_STREAMRESULT, "\n[ALAD_METRIC] $line\n")
        }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, bundle)
    }

    private fun percentile(sorted: DoubleArray, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val index = kotlin.math.ceil(p * sorted.size).toInt().coerceIn(1, sorted.size) - 1
        return sorted[index]
    }
}
