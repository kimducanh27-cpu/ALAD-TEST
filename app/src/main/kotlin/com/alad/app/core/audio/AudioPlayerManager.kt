package com.alad.app.core.audio

import android.content.Context
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.alad.app.core.config.AppConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

class AudioPlayerManager(
    private val context: Context,
    private val onDuckingStateChanged: (Boolean) -> Unit = {}
) {
    private val trackLock = Any()
    private val effectLock = Any()
    private val silenceJobLock = Any()

    @Volatile private var audioTrack: AudioTrack? = null
    @Volatile private var audioManager: AudioManager? = null
    @Volatile private var focusRequest: AudioFocusRequest? = null
    @Volatile private var dynamicsProcessing: DynamicsProcessing? = null
    @Volatile private var volumeObserver: ContentObserver? = null

    private val playerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val audioChannel = Channel<ByteArray>(
        capacity = 20,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    @Volatile private var playbackJob: Job? = null
    private var silenceReleaseJob: Job? = null
    private val stopped = AtomicBoolean(false)

    private val monoClockMs: () -> Long = {
        val elapsed = runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L)
        if (elapsed > 0L) elapsed else System.nanoTime() / 1_000_000L
    }

    private val volumeFloorPolicy = VolumeFloorPolicy(monoClockMs = monoClockMs)

    private val focusGateway = object : AudioFocusGateway {
        override fun requestTransientMayDuck(): Boolean {
            val mgr = audioManager ?: return false
            val req = focusRequest ?: return false
            return runCatching {
                val res = mgr.requestAudioFocus(req)
                val granted = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ||
                    res == AudioManager.AUDIOFOCUS_REQUEST_DELAYED
                Log.i(TAG, "requestAudioFocus(MAY_DUCK) result=$res granted=$granted")
                granted
            }.getOrDefault(false)
        }

        override fun abandonFocus() {
            val mgr = audioManager ?: return
            val req = focusRequest ?: return
            runCatching {
                mgr.abandonAudioFocusRequest(req)
                Log.i(TAG, "abandonAudioFocusRequest()")
            }
        }
    }

    private val duckingController = DynamicDuckingController(
        gateway = focusGateway,
        monoClockMs = monoClockMs,
        onDuckingStateChanged = { active ->
            Log.i(TAG, "isAiSpeakingDucking=$active")
            onDuckingStateChanged(active)
        }
    )

    companion object {
        private const val TAG = "AladAudio"
        private const val SAMPLE_RATE = 24000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_OUT_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        private const val JOIN_TIMEOUT_MS = 400L

        /**
         * Applies the persona tone filter and output gain to 16-bit signed LE PCM audio,
         * writing directly into [dst] to avoid per-chunk allocations and hoisting persona dispatch
         * outside the sample loop. Returns the updated filter state (prevSample).
         */
        internal fun processPersonaPcm16Le(
            src: ByteArray,
            dst: ByteArray,
            length: Int,
            gain: Float,
            persona: String,
            prevSampleIn: Float
        ): Float {
            val numSamples = minOf(length, src.size, dst.size) / 2
            var prevSample = prevSampleIn
            when (persona) {
                "Charon" -> {
                    for (i in 0 until numSamples) {
                        val byteIndex = i * 2
                        val low = src[byteIndex].toInt() and 0xFF
                        val high = src[byteIndex + 1].toInt()
                        val raw = ((high shl 8) or low).toShort().toFloat()
                        val sample = ((raw * 0.70f) + (prevSample * 0.30f)) * 1.08f
                        prevSample = sample
                        val scaled = (sample * gain).coerceIn(-32767f, 32767f).toInt()
                        dst[byteIndex] = (scaled and 0xFF).toByte()
                        dst[byteIndex + 1] = ((scaled shr 8) and 0xFF).toByte()
                    }
                }
                "Puck" -> {
                    for (i in 0 until numSamples) {
                        val byteIndex = i * 2
                        val low = src[byteIndex].toInt() and 0xFF
                        val high = src[byteIndex + 1].toInt()
                        val raw = ((high shl 8) or low).toShort().toFloat()
                        val sample = (raw * 0.85f) + ((raw - prevSample) * 0.28f)
                        prevSample = sample
                        val scaled = (sample * gain).coerceIn(-32767f, 32767f).toInt()
                        dst[byteIndex] = (scaled and 0xFF).toByte()
                        dst[byteIndex + 1] = ((scaled shr 8) and 0xFF).toByte()
                    }
                }
                "Aoede" -> {
                    for (i in 0 until numSamples) {
                        val byteIndex = i * 2
                        val low = src[byteIndex].toInt() and 0xFF
                        val high = src[byteIndex + 1].toInt()
                        val raw = ((high shl 8) or low).toShort().toFloat()
                        val sample = (raw * 0.82f) + (prevSample * 0.18f)
                        prevSample = sample
                        val scaled = (sample * gain).coerceIn(-32767f, 32767f).toInt()
                        dst[byteIndex] = (scaled and 0xFF).toByte()
                        dst[byteIndex + 1] = ((scaled shr 8) and 0xFF).toByte()
                    }
                }
                "Fenrir" -> {
                    for (i in 0 until numSamples) {
                        val byteIndex = i * 2
                        val low = src[byteIndex].toInt() and 0xFF
                        val high = src[byteIndex + 1].toInt()
                        val raw = ((high shl 8) or low).toShort().toFloat()
                        val sample = (raw * 0.90f) + ((raw - prevSample) * 0.18f)
                        prevSample = sample
                        val scaled = (sample * gain).coerceIn(-32767f, 32767f).toInt()
                        dst[byteIndex] = (scaled and 0xFF).toByte()
                        dst[byteIndex + 1] = ((scaled shr 8) and 0xFF).toByte()
                    }
                }
                "Kore" -> {
                    for (i in 0 until numSamples) {
                        val byteIndex = i * 2
                        val low = src[byteIndex].toInt() and 0xFF
                        val high = src[byteIndex + 1].toInt()
                        val raw = ((high shl 8) or low).toShort().toFloat()
                        val sample = (raw * 0.75f) + (prevSample * 0.25f)
                        prevSample = sample
                        val scaled = (sample * gain).coerceIn(-32767f, 32767f).toInt()
                        dst[byteIndex] = (scaled and 0xFF).toByte()
                        dst[byteIndex + 1] = ((scaled shr 8) and 0xFF).toByte()
                    }
                }
                else -> {
                    for (i in 0 until numSamples) {
                        val byteIndex = i * 2
                        val low = src[byteIndex].toInt() and 0xFF
                        val high = src[byteIndex + 1].toInt()
                        val sample = ((high shl 8) or low).toShort().toFloat()
                        prevSample = sample
                        val scaled = (sample * gain).coerceIn(-32767f, 32767f).toInt()
                        dst[byteIndex] = (scaled and 0xFF).toByte()
                        dst[byteIndex + 1] = ((scaled shr 8) and 0xFF).toByte()
                    }
                }
            }
            return prevSample
        }
    }

    @Volatile private var currentVolume: Float = 1.0f
    @Volatile private var isDubbingMuted: Boolean = false
    @Volatile private var currentVoicePersona: String = AppConstants.DEFAULT_VOICE_PERSONA
    @Volatile private var bgDuckingMode: String = AppConstants.DEFAULT_BG_DUCKING_MODE
    @Volatile private var voiceClarityEqEnabled: Boolean = true
    @Volatile private var isCapturing: Boolean = false
    @Volatile private var isSubtitleOnly: Boolean = false
    @Volatile private var lastOriginalVolumeRatio: Float = 0.30f
    @Volatile private var lastOriginalMuted: Boolean = false

    private val speechAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun setVoicePersona(persona: String) {
        currentVoicePersona = persona
    }

    fun start() {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager = manager

        try {
            val initVol = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maxVol = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            volumeFloorPolicy.initialize(initVol, maxVol)
        } catch (e: Exception) {
            Log.w(TAG, "Could not query STREAM_MUSIC volume", e)
        }

        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(speechAudioAttributes)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener { }
            .build()
        focusRequest = request

        val track = createAudioTrack()
        synchronized(trackLock) {
            audioTrack = track
        }
        attachDynamicsProcessing(track)
        runCatching { track.setVolume(if (isDubbingMuted) 0f else 1f) }
        track.play()

        registerVolumeObserver(manager)
        duckingController.configure(
            mode = bgDuckingMode,
            muted = isDubbingMuted,
            volume = currentVolume,
            subtitleOnly = isSubtitleOnly
        )

        playbackJob = playerScope.launch {
            var prevSample = 0f
            var scratchChunk = ByteArray(0)
            for (chunk in audioChannel) {
                if (stopped.get()) break
                if (isSubtitleOnly || isDubbingMuted || currentVolume <= 0.01f) {
                    duckingController.onSilenceTick()
                    continue
                }

                try {
                    val vol = currentVolume.coerceIn(0f, 1f)
                    val gain = (vol * vol * 1.35f)
                    val persona = currentVoicePersona

                    if (scratchChunk.size < chunk.size) {
                        scratchChunk = ByteArray(chunk.size)
                    }
                    prevSample = processPersonaPcm16Le(
                        src = chunk,
                        dst = scratchChunk,
                        length = chunk.size,
                        gain = gain,
                        persona = persona,
                        prevSampleIn = prevSample
                    )

                    if (stopped.get()) break
                    duckingController.onAiPcmFrame(scratchChunk, chunk.size)
                    scheduleSilenceWatchdogIfNeeded()

                    val activeTrack = synchronized(trackLock) { audioTrack }
                    if (activeTrack != null && !stopped.get()) {
                        activeTrack.write(scratchChunk, 0, chunk.size)
                    }
                } catch (e: IllegalStateException) {
                    if (!stopped.get()) {
                        Log.w(TAG, "AudioTrack write stopped unexpectedly", e)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error writing audio chunk", e)
                }
            }
        }
    }

    private fun createAudioTrack(): AudioTrack {
        val minBufferSize = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        val bufferSize = maxOf(minBufferSize, 4096 * 2)

        val audioFormat = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(CHANNEL_CONFIG)
            .setEncoding(AUDIO_FORMAT)
            .build()

        val track = AudioTrack.Builder()
            .setAudioAttributes(speechAudioAttributes)
            .setAudioFormat(audioFormat)
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            throw IllegalStateException("AudioTrack failed to initialize (state=${track.state})")
        }
        return track
    }

    private fun attachDynamicsProcessing(track: AudioTrack) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val sessionId = runCatching { track.audioSessionId }.getOrDefault(0)
        if (sessionId == 0) {
            Log.w(TAG, "Skipping DynamicsProcessing because audioSessionId == 0")
            return
        }
        synchronized(effectLock) {
            releaseDynamicsProcessingLocked()
            runCatching {
                val config = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    1,
                    true,
                    4,
                    true,
                    2,
                    false,
                    0,
                    true
                ).build()
                val preEq = config.getPreEqByChannelIndex(0)
                preEq.isEnabled = true
                // Band 0: cut rumble < 180 Hz
                preEq.getBand(0).apply {
                    isEnabled = true
                    cutoffFrequency = 180f
                    gain = -6.0f
                }
                // Band 1: neutral mid-low body
                preEq.getBand(1).apply {
                    isEnabled = true
                    cutoffFrequency = 1200f
                    gain = 0.0f
                }
                // Band 2: clarity lift 2-4 kHz
                preEq.getBand(2).apply {
                    isEnabled = true
                    cutoffFrequency = 3200f
                    gain = 3.5f
                }
                // Band 3: gentle presence top
                preEq.getBand(3).apply {
                    isEnabled = true
                    cutoffFrequency = 8000f
                    gain = 1.5f
                }
                config.setPreEqByChannelIndex(0, preEq)

                val limiter = config.getLimiterByChannelIndex(0)
                limiter.isEnabled = true
                limiter.threshold = -1.5f
                limiter.ratio = 10.0f
                limiter.attackTime = 1.0f
                limiter.releaseTime = 60.0f
                config.setLimiterByChannelIndex(0, limiter)

                val effect = DynamicsProcessing(0, sessionId, config)
                effect.enabled = voiceClarityEqEnabled
                dynamicsProcessing = effect
                Log.i(TAG, "DynamicsProcessing attached sessionId=$sessionId enabled=$voiceClarityEqEnabled")
            }.onFailure { e ->
                Log.w(TAG, "DynamicsProcessing unavailable on device", e)
            }
        }
    }

    private fun releaseDynamicsProcessingLocked() {
        val old = dynamicsProcessing
        dynamicsProcessing = null
        if (old != null) {
            runCatching { old.enabled = false }
            runCatching { old.release() }
        }
    }

    private fun registerVolumeObserver(manager: AudioManager) {
        unregisterVolumeObserver()
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (stopped.get()) return
                val current = runCatching { manager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull() ?: return
                val userChanged = volumeFloorPolicy.onObservedSystemVolumeChange(current)
                if (userChanged) {
                    Log.i(TAG, "Detected hardware STREAM_MUSIC adjustment -> preserving user volume=$current")
                }
            }
        }
        runCatching {
            context.contentResolver.registerContentObserver(
                Settings.System.CONTENT_URI,
                true,
                observer
            )
            volumeObserver = observer
        }.onFailure { e ->
            Log.w(TAG, "Could not register VolumeObserver", e)
        }
    }

    private fun unregisterVolumeObserver() {
        val obs = volumeObserver
        volumeObserver = null
        if (obs != null) {
            runCatching { context.contentResolver.unregisterContentObserver(obs) }
        }
    }

    private fun scheduleSilenceWatchdogIfNeeded() {
        val delayMs = duckingController.remainingReleaseDelayMs() ?: return
        synchronized(silenceJobLock) {
            silenceReleaseJob?.cancel()
            silenceReleaseJob = playerScope.launch {
                delay(delayMs.coerceAtLeast(10L))
                if (!stopped.get()) {
                    duckingController.onSilenceTick()
                }
            }
        }
    }

    private fun cancelSilenceWatchdog() {
        synchronized(silenceJobLock) {
            silenceReleaseJob?.cancel()
            silenceReleaseJob = null
        }
    }

    fun playAudioData(data: ByteArray) {
        if (stopped.get() || isSubtitleOnly) return
        audioChannel.trySend(data)
    }

    fun setDubbingAudio(volume: Float, isMuted: Boolean) {
        currentVolume = volume.coerceIn(0f, 1f)
        isDubbingMuted = isMuted
        if (stopped.get()) return
        duckingController.configure(
            mode = bgDuckingMode,
            muted = isDubbingMuted,
            volume = currentVolume,
            subtitleOnly = isSubtitleOnly
        )
        if (isDubbingMuted || currentVolume <= 0.01f) {
            cancelSilenceWatchdog()
        }
        val targetHardwareVolume = if (isMuted || isSubtitleOnly) 0f else 1f
        synchronized(trackLock) {
            runCatching { audioTrack?.setVolume(targetHardwareVolume) }
        }
    }

    fun setBgDuckingMode(mode: String) {
        bgDuckingMode = AppConstants.resolveBgDuckingMode(mode)
        if (stopped.get()) return
        duckingController.configure(
            mode = bgDuckingMode,
            muted = isDubbingMuted,
            volume = currentVolume,
            subtitleOnly = isSubtitleOnly
        )
        if (bgDuckingMode == AppConstants.BG_DUCK_STATIC_MIXER) {
            cancelSilenceWatchdog()
        }
    }

    fun setVoiceClarityEqEnabled(enabled: Boolean) {
        voiceClarityEqEnabled = enabled
        if (stopped.get()) return
        synchronized(effectLock) {
            runCatching {
                dynamicsProcessing?.enabled = enabled
                Log.i(TAG, "DynamicsProcessing hot-toggle enabled=$enabled")
            }.onFailure { e ->
                Log.w(TAG, "Failed to toggle DynamicsProcessing", e)
            }
        }
    }

    fun setCapturingMode(capturing: Boolean) {
        val changed = isCapturing != capturing
        isCapturing = capturing
        if (changed && !stopped.get()) {
            setOriginalMediaAudio(lastOriginalVolumeRatio, lastOriginalMuted)
        }
    }

    fun setSubtitleOnlyMode(subtitleOnly: Boolean) {
        isSubtitleOnly = subtitleOnly
        if (stopped.get()) return
        if (subtitleOnly) {
            flushPendingAudio()
        }
        duckingController.configure(
            mode = bgDuckingMode,
            muted = isDubbingMuted,
            volume = currentVolume,
            subtitleOnly = isSubtitleOnly
        )
        synchronized(trackLock) {
            runCatching { audioTrack?.setVolume(if (isDubbingMuted || subtitleOnly) 0f else 1f) }
        }
    }

    fun setOriginalMediaAudio(volumeRatio: Float, isMuted: Boolean) {
        lastOriginalVolumeRatio = volumeRatio.coerceIn(0f, 1f)
        lastOriginalMuted = isMuted
        if (stopped.get()) return
        val targetVolume = volumeFloorPolicy.computeTargetVolume(
            volumeRatio = lastOriginalVolumeRatio,
            isMuted = isMuted,
            isCapturing = isCapturing
        ) ?: return
        try {
            volumeFloorPolicy.recordAppWrite(targetVolume)
            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetVolume, 0)
        } catch (e: Exception) {
            Log.w(TAG, "Error adjusting STREAM_MUSIC volume", e)
        }
    }

    fun flushPendingAudio() {
        while (audioChannel.tryReceive().isSuccess) {
            // drain queued PCM chunks
        }
        cancelSilenceWatchdog()
        duckingController.stop()
        synchronized(trackLock) {
            val t = audioTrack ?: return
            if (!stopped.get()) {
                runCatching {
                    t.pause()
                    t.flush()
                    t.play()
                }
            }
        }
    }

    /**
     * Teardown Steps 6-7:
     * 1. Unregister VolumeObserver BEFORE touching STREAM_MUSIC.
     * 2. Cancel focus timer, abandon AudioFocus, restore STREAM_MUSIC if user didn't adjust hardware keys.
     * 3. Close channel, join playbackJob, stop track.
     * 4. Release DynamicsProcessing BEFORE AudioTrack.release().
     */
    suspend fun stopAndJoin() {
        if (!stopped.compareAndSet(false, true)) return
        unregisterVolumeObserver()
        cancelSilenceWatchdog()
        duckingController.stop()
        restoreMusicVolume()

        val track = synchronized(trackLock) { audioTrack }
        val job = playbackJob
        playbackJob = null

        audioChannel.close()
        job?.cancel()
        unblockTrack(track)

        if (job != null) {
            withTimeoutOrNull(JOIN_TIMEOUT_MS) {
                job.join()
            }
        }

        finalizeRelease(track)
    }

    /**
     * Blocking off-Main stop used from Service.onDestroy() teardown thread.
     */
    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        unregisterVolumeObserver()
        cancelSilenceWatchdog()
        duckingController.stop()
        restoreMusicVolume()

        val track = synchronized(trackLock) { audioTrack }
        val job = playbackJob
        playbackJob = null

        audioChannel.close()
        job?.cancel()
        unblockTrack(track)

        if (job != null) {
            runCatching {
                runBlocking {
                    withTimeoutOrNull(JOIN_TIMEOUT_MS) {
                        job.join()
                    }
                }
            }
        }

        finalizeRelease(track)
    }

    private fun restoreMusicVolume() {
        val restoreVol = volumeFloorPolicy.getVolumeToRestore() ?: return
        try {
            volumeFloorPolicy.recordAppWrite(restoreVol)
            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, restoreVol, 0)
        } catch (e: Exception) {
            Log.w(TAG, "Error restoring STREAM_MUSIC volume", e)
        }
    }

    private fun unblockTrack(track: AudioTrack?) {
        if (track == null) return
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.stop() }
    }

    private fun finalizeRelease(track: AudioTrack?) {
        synchronized(effectLock) {
            releaseDynamicsProcessingLocked()
        }
        synchronized(trackLock) {
            audioTrack = null
        }
        playerScope.cancel()
        focusRequest = null
        if (track != null) {
            runCatching { track.release() }
        }
    }
}
