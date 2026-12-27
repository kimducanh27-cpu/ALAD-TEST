package com.alad.app.core.network

import android.util.Log
import com.alad.app.core.diagnostics.DiagnosticRingBuffer
import com.alad.app.core.model.WebSocketEvent
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class ALADWebSocketManager(private val client: OkHttpClient) {
    private val connectionTokenCounter = AtomicLong(0L)
    private val activeConnectionToken = AtomicLong(0L)

    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var readySocket: WebSocket? = null
    @Volatile private var activeApiKey: String = ""

    var onBinaryMessageReceived: ((ByteArray) -> Unit)? = null
    var onTextMessageReceived: ((String) -> Unit)? = null
    var onSourceTextReceived: ((String) -> Unit)? = null
    var onUsageMetadataReceived: ((Long, Long) -> Unit)? = null
    var onEvent: ((WebSocketEvent) -> Unit)? = null

    companion object {
        private const val TAG = "ALADWebSocketManager"
    }

    fun connect(
        sessionId: Long,
        attempt: Int,
        apiKey: String,
        activeSessionModel: String,
        targetLang: String,
        targetDialect: String = "",
        voicePersona: String = "Puck"
    ) {
        val myToken = connectionTokenCounter.incrementAndGet()
        activeConnectionToken.set(myToken)
        readySocket = null
        val previous = webSocket
        webSocket = null
        previous?.close(1000, "Superseded by new connection")

        activeApiKey = apiKey.trim()
        val finalUrl = GeminiProtocol.buildWebSocketUrl(activeApiKey)
        val request = Request.Builder().url(finalUrl).build()
        val terminalNotified = AtomicBoolean(false)

        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (activeConnectionToken.get() != myToken) {
                    runCatching { webSocket.close(1000, "Stale socket") }
                    return
                }
                this@ALADWebSocketManager.webSocket = webSocket
                onEvent?.invoke(WebSocketEvent.Connected(sessionId, attempt))
                val setupPayload = GeminiProtocol.buildSetupPayload(
                    activeSessionModel = activeSessionModel,
                    voicePersona = voicePersona,
                    targetLang = targetLang,
                    targetDialect = targetDialect
                )
                webSocket.send(setupPayload.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (activeConnectionToken.get() != myToken) return
                try {
                    val frame = GeminiProtocol.parseServerMessage(text)

                    if (frame.hasUsageMetadata) {
                        onUsageMetadataReceived?.invoke(frame.promptTokensDelta, frame.responseTokensDelta)
                    }

                    frame.outputText?.let { onTextMessageReceived?.invoke(it) }
                    frame.inputText?.let { onSourceTextReceived?.invoke(it) }
                    for (chunk in frame.audioChunks) {
                        onBinaryMessageReceived?.invoke(chunk)
                    }

                    if (frame.isSetupComplete) {
                        if (activeConnectionToken.get() == myToken) {
                            readySocket = webSocket
                        }
                        onEvent?.invoke(WebSocketEvent.SetupComplete(sessionId, attempt))
                    }

                    if (frame.errorMessage != null || frame.errorCode != null || frame.errorStatus != null) {
                        val safeMessage = DiagnosticRingBuffer.redactSecrets(
                            frame.errorMessage ?: "API error",
                            activeApiKey
                        )
                        onEvent?.invoke(
                            WebSocketEvent.ApiError(
                                sessionId = sessionId,
                                attempt = attempt,
                                httpCode = frame.errorCode,
                                jsonStatus = frame.errorStatus,
                                message = safeMessage
                            )
                        )
                    }

                    if (frame.goAwayTimeLeft != null) {
                        onEvent?.invoke(WebSocketEvent.GoAway(sessionId, attempt, frame.goAwayTimeLeft))
                    }
                } catch (e: Exception) {
                    val safeMsg = DiagnosticRingBuffer.redactSecrets(e.message ?: "Parse error", activeApiKey)
                    Log.e(TAG, "Error parsing WS frame: $safeMsg")
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (activeConnectionToken.get() != myToken) return
                onMessage(webSocket, bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (activeConnectionToken.get() != myToken) return
                if (readySocket === webSocket) readySocket = null
                runCatching { webSocket.close(code, null) }
                if (terminalNotified.compareAndSet(false, true)) {
                    val safeReason = DiagnosticRingBuffer.redactSecrets(reason, activeApiKey)
                    onEvent?.invoke(WebSocketEvent.Closing(sessionId, attempt, code, safeReason))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (activeConnectionToken.get() != myToken) return
                if (readySocket === webSocket) readySocket = null
                if (this@ALADWebSocketManager.webSocket === webSocket) {
                    this@ALADWebSocketManager.webSocket = null
                }
                if (terminalNotified.compareAndSet(false, true)) {
                    val safeReason = DiagnosticRingBuffer.redactSecrets(reason, activeApiKey)
                    onEvent?.invoke(WebSocketEvent.Closing(sessionId, attempt, code, safeReason))
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (activeConnectionToken.get() != myToken) return
                if (readySocket === webSocket) readySocket = null
                if (this@ALADWebSocketManager.webSocket === webSocket) {
                    this@ALADWebSocketManager.webSocket = null
                }
                if (!terminalNotified.compareAndSet(false, true)) return
                val safeMsg = DiagnosticRingBuffer.redactSecrets(
                    t.message ?: t::class.java.simpleName,
                    activeApiKey
                )
                Log.e(TAG, "WebSocket failure (http=${response?.code}): $safeMsg")
                onEvent?.invoke(
                    WebSocketEvent.Failure(
                        sessionId = sessionId,
                        attempt = attempt,
                        httpCode = response?.code,
                        wsCode = null,
                        jsonStatus = null,
                        message = safeMsg,
                        isNetworkError = true
                    )
                )
            }
        })

        if (activeConnectionToken.get() == myToken) {
            webSocket = socket
        } else {
            runCatching { socket.close(1000, "Cancelled before open") }
        }
    }

    fun sendAudioData(pcmData: ByteArray) {
        val current = readySocket ?: return
        val payload = GeminiProtocol.buildRealtimeAudioPayload(pcmData)
        current.send(payload.toString())
    }

    fun disconnect(code: Int = 1000, reason: String = "User requested stop") {
        activeConnectionToken.set(0L)
        readySocket = null
        val oldSocket = webSocket
        webSocket = null
        oldSocket?.close(code, reason)
    }
}
