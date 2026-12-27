package com.alad.app.core.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.util.Log

fun interface PcmCaptureSink {
    fun onPcmFrame(pcm16Le: ByteArray)
}

class S2sWebSocketSink(
    private val sendAudio: (ByteArray) -> Unit
) : PcmCaptureSink {
    override fun onPcmFrame(pcm16Le: ByteArray) {
        sendAudio(pcm16Le)
    }
}

class AudioCaptureManager {
    private val lock = Any()
    private var audioRecord: AudioRecord? = null
    private var captureThread: Thread? = null

    @Volatile
    private var isRecording: Boolean = false

    @Volatile
    private var activeSink: PcmCaptureSink? = null

    @Volatile
    private var activeNoiseSuppressor: GtcrnNoiseSuppressor? = null

    companion object {
        private const val TAG = "AladAudio"
        const val SAMPLE_RATE = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        const val CHUNK_SIZE = 1280 // 40ms of 16kHz 16-bit mono PCM
    }

    fun setNoiseSuppressor(suppressor: GtcrnNoiseSuppressor?) {
        activeNoiseSuppressor = suppressor
    }

    fun setSink(sink: PcmCaptureSink?) {
        activeSink = sink
    }

    @SuppressLint("MissingPermission")
    fun startCapture(
        mediaProjection: MediaProjection,
        appUid: Int,
        onAudioData: (ByteArray) -> Unit,
        onError: ((String) -> Unit)? = null
    ) {
        startCapture(
            mediaProjection = mediaProjection,
            appUid = appUid,
            sink = PcmCaptureSink { pcm -> onAudioData(pcm) },
            noiseSuppressor = activeNoiseSuppressor,
            onAmplitudeSample = null,
            onSilenceWarningChanged = null,
            onError = onError
        )
    }

    @SuppressLint("MissingPermission")
    fun startCapture(
        mediaProjection: MediaProjection,
        appUid: Int,
        sink: PcmCaptureSink,
        noiseSuppressor: GtcrnNoiseSuppressor? = activeNoiseSuppressor,
        onAmplitudeSample: ((ByteArray) -> Unit)? = null,
        onSilenceWarningChanged: ((Boolean) -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ) {
        synchronized(lock) {
            if (isRecording) return
            activeSink = sink
            activeNoiseSuppressor = noiseSuppressor

            try {
                val configBuilder = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)

                if (appUid > 0) {
                    configBuilder.excludeUid(appUid)
                }

                val config = configBuilder.build()
                val format = AudioFormat.Builder()
                    .setEncoding(AUDIO_FORMAT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(CHANNEL_CONFIG)
                    .build()

                val minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
                val bufferSize = maxOf(minBufferSize, CHUNK_SIZE * 4)

                val record = AudioRecord.Builder()
                    .setAudioFormat(format)
                    .setAudioPlaybackCaptureConfig(config)
                    .setBufferSizeInBytes(bufferSize)
                    .build()

                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    val msg = "AudioRecord failed to initialize (state=${record.state})"
                    Log.e(TAG, msg)
                    runCatching { record.release() }
                    throw IllegalStateException(msg)
                }

                try {
                    record.startRecording()
                } catch (startErr: Exception) {
                    runCatching { record.release() }
                    throw startErr
                }

                audioRecord = record
                isRecording = true

                val thread = Thread({
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
                    val buffer = ByteArray(CHUNK_SIZE)
                    val silenceDetector = DrmSilenceDetector()
                    while (isRecording) {
                        val read = try {
                            record.read(buffer, 0, buffer.size)
                        } catch (e: Exception) {
                            if (isRecording) {
                                Log.w(TAG, "AudioRecord read interrupted", e)
                            }
                            -1
                        }
                        if (read > 0 && isRecording) {
                            val rawFrame = buffer.copyOf(read)
                            silenceDetector.onPcmFrame(rawFrame, read)?.let { warn ->
                                onSilenceWarningChanged?.invoke(warn)
                            }
                            val processedFrame = activeNoiseSuppressor?.processFrame(rawFrame) ?: rawFrame
                            onAmplitudeSample?.invoke(processedFrame)
                            activeSink?.onPcmFrame(processedFrame)
                        } else if (read < 0) {
                            val wasActive = isRecording
                            isRecording = false
                            if (wasActive) {
                                onError?.invoke("AudioRecord read failed (code=$read)")
                            }
                            break
                        }
                    }
                    silenceDetector.reset()?.let { warn ->
                        onSilenceWarningChanged?.invoke(warn)
                    }
                }, "AudioCaptureThread")
                captureThread = thread
                thread.start()
            } catch (e: Exception) {
                isRecording = false
                audioRecord = null
                captureThread = null
                activeSink = null
                val msg = "Error starting capture: ${e.message ?: e::class.java.simpleName}"
                Log.e(TAG, msg, e)
                throw e
            }
        }
    }

    /**
     * Must be invoked off the Main thread (Domain 3).
     * Stops AudioRecord first to unblock AudioRecord.read(), joins capture thread with a short cap, then releases.
     */
    fun stopCapture() {
        val recordToStop: AudioRecord?
        val threadToJoin: Thread?
        synchronized(lock) {
            isRecording = false
            activeSink = null
            recordToStop = audioRecord
            threadToJoin = captureThread
            audioRecord = null
            captureThread = null
        }

        try {
            recordToStop?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping audioRecord", e)
        }

        if (threadToJoin != null && threadToJoin !== Thread.currentThread()) {
            try {
                threadToJoin.join(350L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        try {
            recordToStop?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing audioRecord", e)
        }
    }
}
