package com.alad.app.core.audio

import android.content.Context
import android.util.Log
import com.alad.app.core.config.AppConstants
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserGtcrnModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig
import com.k2fsa.sherpa.onnx.OnlineSpeechDenoiser
import com.k2fsa.sherpa.onnx.OnlineSpeechDenoiserConfig
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure Kotlin seam for 16 kHz mono PCM16 speech enhancement engines (GTCRN).
 * Allows deterministic JVM unit tests of pin/unpin lifetime, frame invariants, and bypass behavior.
 */
interface GtcrnEngine {
    /**
     * Processes one 16 kHz mono PCM16 LE frame (nominally 1,280 bytes = 40ms)
     * and returns a denoised frame of the exact same length.
     */
    fun denoiseFrame(pcm16Le: ByteArray): ByteArray

    /** Releases underlying native resources. Guaranteed to be called at most once when refCount == 0. */
    fun release()
}

/**
 * G2 Input BGM / Noise Suppressor with Pin/Unpin Reference Guard
 * (STATE_CONCURRENCY_CONTRACT_TTS_S2S.md §2.2 & §2.4):
 * - Model creation runs strictly off AudioCaptureThread (Domain 3).
 * - AudioCaptureThread (Domain 1) pins the current Holder before running native inference and
 *   unpins in finally.
 * - Closing / disabling sets CLOSING_BIT atomically; native release() executes ONLY when
 *   closing && refCount == 0, eliminating use-after-free / SIGSEGV even if AudioCaptureThread
 *   exceeds the 350ms join cap on slow OEMs.
 */
class GtcrnNoiseSuppressor(
    private val engineFactory: () -> GtcrnEngine?
) {
    private class EngineHolder(val engine: GtcrnEngine) {
        private val state = AtomicInteger(0)
        private val released = AtomicBoolean(false)

        fun tryPin(): Boolean {
            while (true) {
                val cur = state.get()
                if ((cur and CLOSING_BIT) != 0) return false
                if (state.compareAndSet(cur, cur + 1)) return true
            }
        }

        fun unpin() {
            val next = state.decrementAndGet()
            if ((next and CLOSING_BIT) != 0 && (next and REF_MASK) == 0) {
                releaseOnce()
            }
        }

        fun markClosingAndReleaseIfIdle() {
            while (true) {
                val cur = state.get()
                if ((cur and CLOSING_BIT) != 0) return
                val next = cur or CLOSING_BIT
                if (state.compareAndSet(cur, next)) {
                    if ((cur and REF_MASK) == 0) {
                        releaseOnce()
                    }
                    return
                }
            }
        }

        fun activePins(): Int = state.get() and REF_MASK

        fun isClosing(): Boolean = (state.get() and CLOSING_BIT) != 0

        private fun releaseOnce() {
            if (released.compareAndSet(false, true)) {
                runCatching { engine.release() }
                    .onFailure { e -> Log.w(TAG, "GTCRN engine release failed", e) }
            }
        }

        companion object {
            private const val CLOSING_BIT = 1 shl 30
            private const val REF_MASK = CLOSING_BIT - 1
        }
    }

    private val activeHolder = AtomicReference<EngineHolder?>(null)
    private val loadLock = Any()

    @Volatile
    private var enabled: Boolean = false

    val isEnabled: Boolean
        get() = enabled

    val isLoaded: Boolean
        get() = activeHolder.get()?.let { !it.isClosing() } == true

    /**
     * Must be invoked on Domain 3 IO (never on Domain 1 AudioCaptureThread).
     * Toggling live causes zero WebSocket/SSE disconnect.
     */
    fun setEnabled(enable: Boolean): Boolean {
        synchronized(loadLock) {
            if (!enable) {
                enabled = false
                activeHolder.getAndSet(null)?.markClosingAndReleaseIfIdle()
                return true
            }

            if (activeHolder.get() != null) {
                enabled = true
                return true
            }

            val engine = try {
                engineFactory()
            } catch (t: Throwable) {
                Log.w(TAG, "GTCRN model load failed; staying in safe bypass", t)
                null
            }

            if (engine == null) {
                enabled = false
                return false
            }

            val holder = EngineHolder(engine)
            val previous = activeHolder.getAndSet(holder)
            previous?.markClosingAndReleaseIfIdle()
            enabled = true
            return true
        }
    }

    /**
     * Invoked on Domain 1 AudioCaptureThread for each 1,280-byte (40ms) 16 kHz PCM16 frame.
     * Always returns a frame of identical byte length (safe bypass on disabled/closing/error).
     */
    fun processFrame(pcm16Le: ByteArray): ByteArray {
        if (!enabled) return pcm16Le
        val holder = activeHolder.get() ?: return pcm16Le
        if (!holder.tryPin()) return pcm16Le
        return try {
            val denoised = holder.engine.denoiseFrame(pcm16Le)
            if (denoised.size == pcm16Le.size) denoised else pcm16Le
        } catch (t: Throwable) {
            Log.w(TAG, "GTCRN frame inference error; bypassing frame", t)
            pcm16Le
        } finally {
            holder.unpin()
        }
    }

    /**
     * Teardown Step 5 (STATE_CONCURRENCY_CONTRACT_TTS_S2S.md §2.4):
     * marks active holder closing and releases immediately if idle, or defers release to
     * AudioCaptureThread's finally block if a frame is still in-flight.
     */
    fun markClosingAndReleaseIfIdle() {
        synchronized(loadLock) {
            enabled = false
            activeHolder.getAndSet(null)?.markClosingAndReleaseIfIdle()
        }
    }

    companion object {
        private const val TAG = "AladAudio"
        const val EXPECTED_FRAME_BYTES = AudioCaptureManager.CHUNK_SIZE

        fun createForAndroid(
            context: Context,
            assetName: String = AppConstants.GTCRN_MODEL_ASSET_NAME
        ): GtcrnNoiseSuppressor {
            val appCtx = context.applicationContext
            return GtcrnNoiseSuppressor {
                SherpaOnnxGtcrnEngine(appCtx, assetName)
            }
        }
    }
}

/**
 * Production Android GTCRN engine backed by Sherpa-ONNX OnlineSpeechDenoiser (16 kHz mono).
 * Uses a bounded sample FIFO to absorb STFT hop shift (e.g. 256 samples) so every 1,280-byte
 * (640-sample) input frame yields an exact 1,280-byte continuous denoised frame with zero drift.
 */
class SherpaOnnxGtcrnEngine(
    context: Context,
    assetName: String = AppConstants.GTCRN_MODEL_ASSET_NAME,
    numThreads: Int = 2
) : GtcrnEngine {

    private val denoiser: OnlineSpeechDenoiser
    private val sampleRate: Int = AudioCaptureManager.SAMPLE_RATE
    private val fifoLock = Any()
    private var fifo = FloatArray(2048)
    private var fifoSize = 0
    private var inputScratch = FloatArray(AudioCaptureManager.CHUNK_SIZE / 2)
    private var outputScratch = FloatArray(AudioCaptureManager.CHUNK_SIZE / 2)

    init {
        val modelConfig = OfflineSpeechDenoiserModelConfig(
            gtcrn = OfflineSpeechDenoiserGtcrnModelConfig(model = assetName),
            numThreads = numThreads,
            debug = false,
            provider = "cpu"
        )
        val config = OnlineSpeechDenoiserConfig(model = modelConfig)
        denoiser = OnlineSpeechDenoiser(
            assetManager = context.assets,
            config = config
        )
    }

    override fun denoiseFrame(pcm16Le: ByteArray): ByteArray {
        val numSamples = pcm16Le.size / 2
        if (numSamples <= 0) return pcm16Le

        val outBytes = ByteArray(pcm16Le.size)
        synchronized(fifoLock) {
            val inputFloats = if (inputScratch.size == numSamples) {
                inputScratch
            } else {
                FloatArray(numSamples).also { inputScratch = it }
            }
            val outFloats = if (outputScratch.size == numSamples) {
                outputScratch
            } else {
                FloatArray(numSamples).also { outputScratch = it }
            }

            pcm16LeToFloatInto(pcm16Le, inputFloats, numSamples)

            val denoisedAudio = denoiser.run(inputFloats, sampleRate)
            val produced = denoisedAudio.samples

            appendToFifo(produced)
            if (fifoSize >= numSamples) {
                System.arraycopy(fifo, 0, outFloats, 0, numSamples)
                val remaining = fifoSize - numSamples
                if (remaining > 0) {
                    System.arraycopy(fifo, numSamples, fifo, 0, remaining)
                }
                fifoSize = remaining
            } else {
                // Initial STFT hop primer (<16ms): pad leading zeros once so FIFO remains bounded.
                val pad = numSamples - fifoSize
                for (i in 0 until pad) {
                    outFloats[i] = 0f
                }
                if (fifoSize > 0) {
                    System.arraycopy(fifo, 0, outFloats, pad, fifoSize)
                    fifoSize = 0
                }
            }

            floatToPcm16LeInto(outFloats, outBytes, numSamples)
        }
        return outBytes
    }

    private fun appendToFifo(samples: FloatArray) {
        if (samples.isEmpty()) return
        val needed = fifoSize + samples.size
        if (needed > fifo.size) {
            val grown = FloatArray(maxOf(fifo.size * 2, needed))
            System.arraycopy(fifo, 0, grown, 0, fifoSize)
            fifo = grown
        }
        System.arraycopy(samples, 0, fifo, fifoSize, samples.size)
        fifoSize = needed
    }

    override fun release() {
        runCatching { denoiser.release() }
    }

    companion object {
        internal fun pcm16LeToFloatInto(pcm16Le: ByteArray, out: FloatArray, numSamples: Int) {
            for (i in 0 until numSamples) {
                val idx = i * 2
                val low = pcm16Le[idx].toInt() and 0xFF
                val high = pcm16Le[idx + 1].toInt()
                val sample = ((high shl 8) or low).toShort()
                out[i] = sample / 32768.0f
            }
        }

        internal fun floatToPcm16LeInto(samples: FloatArray, outBytes: ByteArray, numSamples: Int) {
            for (i in 0 until numSamples) {
                val scaled = (samples[i] * 32767.0f).coerceIn(-32768.0f, 32767.0f).toInt()
                val idx = i * 2
                outBytes[idx] = (scaled and 0xFF).toByte()
                outBytes[idx + 1] = ((scaled shr 8) and 0xFF).toByte()
            }
        }
    }
}
