package com.alad.app.core.model

enum class ConnectionState {
    IDLE,
    CONNECTING,
    READY,
    RECONNECTING,
    ERROR;

    val isRunning: Boolean
        get() = this == CONNECTING || this == READY || this == RECONNECTING

    val isReady: Boolean
        get() = this == READY
}

enum class ErrorCategory(val wireName: String) {
    NONE("NONE"),
    QUOTA_429("429_QUOTA"),
    PROTOCOL_1007("1007_PROTOCOL"),
    AUTH("AUTH"),
    NETWORK("NETWORK"),
    AUDIO("AUDIO")
}

sealed class WebSocketEvent {
    abstract val sessionId: Long
    abstract val attempt: Int

    data class Connected(
        override val sessionId: Long,
        override val attempt: Int
    ) : WebSocketEvent()

    data class SetupComplete(
        override val sessionId: Long,
        override val attempt: Int
    ) : WebSocketEvent()

    data class Closing(
        override val sessionId: Long,
        override val attempt: Int,
        val wsCode: Int,
        val reason: String
    ) : WebSocketEvent()

    data class ApiError(
        override val sessionId: Long,
        override val attempt: Int,
        val httpCode: Int?,
        val jsonStatus: String?,
        val message: String
    ) : WebSocketEvent()

    data class Failure(
        override val sessionId: Long,
        override val attempt: Int,
        val httpCode: Int?,
        val wsCode: Int?,
        val jsonStatus: String?,
        val message: String,
        val isNetworkError: Boolean
    ) : WebSocketEvent()

    // Reserved extension seam for Wave 3 (E1) GoAway dual-socket cutover
    data class GoAway(
        override val sessionId: Long,
        override val attempt: Int,
        val timeLeft: String?
    ) : WebSocketEvent()
}

data class DiagnosticEvent(
    val epochMs: Long,
    val level: String,
    val category: String,
    val message: String
)

data class DailyUsageStats(
    val usageDateKey: String,
    val todaySeconds: Long = 0L,
    val todaySessions: Int = 0,
    val todayPromptTokens: Long = 0L,
    val todayResponseTokens: Long = 0L,
    val todayApiUsageSeen: Boolean = false,
    val lastQuotaHitEpochMs: Long? = null
)

data class CheckpointResult(
    val stats: DailyUsageStats,
    val remainderMs: Long,
    val rolledOver: Boolean
)

data class ParsedWsFrame(
    val outputText: String? = null,
    val inputText: String? = null,
    val audioChunks: List<ByteArray> = emptyList(),
    val promptTokensDelta: Long = 0L,
    val responseTokensDelta: Long = 0L,
    val hasUsageMetadata: Boolean = false,
    val isSetupComplete: Boolean = false,
    val errorCode: Int? = null,
    val errorStatus: String? = null,
    val errorMessage: String? = null,
    val goAwayTimeLeft: String? = null
)
