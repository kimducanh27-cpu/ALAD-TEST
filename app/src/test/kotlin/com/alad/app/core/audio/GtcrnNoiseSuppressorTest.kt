package com.alad.app.core.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * JVM seam tests for GtcrnNoiseSuppressor (Pin/Unpin Reference Guard, 1,280-byte frame invariant,
 * safe bypass). Native Sherpa-ONNX p95 inference timing is verified on Android hardware/emulator
 * via ADB, never faked on Windows JVM.
 */
class GtcrnNoiseSuppressorTest {

    @Test
    fun bypassesSafelyWhenDisabledOrWhenFactoryOrInferenceFails() {
        var calls = 0
        val suppressor = GtcrnNoiseSuppressor {
            object : GtcrnEngine {
                override fun denoiseFrame(pcm16Le: ByteArray): ByteArray {
                    calls++
                    return pcm16Le.copyOf()
                }
                override fun release() {}
            }
        }

        val frame = ByteArray(GtcrnNoiseSuppressor.EXPECTED_FRAME_BYTES) { (it % 127).toByte() }
        // Disabled by default -> zero engine calls, exact passthrough
        assertArrayEquals(frame, suppressor.processFrame(frame))
        assertEquals(0, calls)

        // Factory throwing exception -> safe bypass without crashing
        val failingLoad = GtcrnNoiseSuppressor { throw UnsatisfiedLinkError("No JNI on JVM") }
        assertFalse(failingLoad.setEnabled(true))
        assertFalse(failingLoad.isEnabled)
        assertArrayEquals(frame, failingLoad.processFrame(frame))

        // Inference throwing exception -> safe bypass for that frame
        val throwingEngine = GtcrnNoiseSuppressor {
            object : GtcrnEngine {
                override fun denoiseFrame(pcm16Le: ByteArray): ByteArray = throw RuntimeException("Inference error")
                override fun release() {}
            }
        }
        assertTrue(throwingEngine.setEnabled(true))
        assertArrayEquals(frame, throwingEngine.processFrame(frame))
        throwingEngine.markClosingAndReleaseIfIdle()
    }

    @Test
    fun processes250ConsecutiveFramesAtExact1280BytesWithZeroDrops() {
        val processedCount = AtomicInteger(0)
        val released = AtomicBoolean(false)

        val suppressor = GtcrnNoiseSuppressor {
            object : GtcrnEngine {
                override fun denoiseFrame(pcm16Le: ByteArray): ByteArray {
                    processedCount.incrementAndGet()
                    // Attenuate background by half on fake engine to verify output path
                    return ByteArray(pcm16Le.size) { i -> (pcm16Le[i].toInt() / 2).toByte() }
                }
                override fun release() {
                    released.set(true)
                }
            }
        }

        assertTrue(suppressor.setEnabled(true))
        val frame = ByteArray(1280) { 40 }
        repeat(250) {
            val out = suppressor.processFrame(frame)
            assertEquals("Output must preserve exact 1,280 B (40ms @ 16kHz)", 1280, out.size)
            assertEquals(20.toByte(), out[0])
        }
        assertEquals(250, processedCount.get())

        suppressor.markClosingAndReleaseIfIdle()
        assertTrue(released.get())
        assertFalse(suppressor.isLoaded)
    }

    @Test
    fun pinUnpinGuardPreventsUseAfterFreeWhenCloseRacesWithInFlightCaptureFrame() {
        val enteredInference = CountDownLatch(1)
        val allowInferenceFinish = CountDownLatch(1)
        val workerFinished = CountDownLatch(1)
        val releaseCount = AtomicInteger(0)
        val sawReleasedDuringInference = AtomicBoolean(false)

        val suppressor = GtcrnNoiseSuppressor {
            object : GtcrnEngine {
                override fun denoiseFrame(pcm16Le: ByteArray): ByteArray {
                    enteredInference.countDown()
                    assertTrue(allowInferenceFinish.await(3, TimeUnit.SECONDS))
                    if (releaseCount.get() > 0) {
                        sawReleasedDuringInference.set(true)
                    }
                    return pcm16Le.copyOf()
                }
                override fun release() {
                    releaseCount.incrementAndGet()
                }
            }
        }

        assertTrue(suppressor.setEnabled(true))
        val frame = ByteArray(1280) { 12 }

        val captureThread = Thread({
            suppressor.processFrame(frame)
            workerFinished.countDown()
        }, "FakeAudioCaptureThread")
        captureThread.start()

        assertTrue("Worker must enter denoiseFrame", enteredInference.await(3, TimeUnit.SECONDS))

        // Simulate Domain 3 teardown closing GTCRN while AudioCaptureThread is still inside native run()
        suppressor.markClosingAndReleaseIfIdle()
        assertEquals(
            "native release() MUST NOT run while refCount > 0 (use-after-free prevention)",
            0,
            releaseCount.get()
        )

        // Allow in-flight frame to finish -> finally { unpin() } must trigger release() exactly once
        allowInferenceFinish.countDown()
        assertTrue(workerFinished.await(3, TimeUnit.SECONDS))
        assertFalse("Engine was released while inference was still active!", sawReleasedDuringInference.get())
        assertEquals("Engine must be released exactly once after unpin", 1, releaseCount.get())

        // Subsequent frames bypass safely without touching released engine
        assertArrayEquals(frame, suppressor.processFrame(frame))
        assertEquals(1, releaseCount.get())
    }
}
