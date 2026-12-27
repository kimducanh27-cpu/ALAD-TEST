package com.alad.app.core.diagnostics

import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.DiagnosticEvent
import com.alad.app.core.model.ErrorCategory
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class SupportEmailSpec(
    val supportEmail: String,
    val subject: String,
    val body: String,
    val copyFallbackText: String,
    val canLaunchMailClient: Boolean
)

class DiagnosticRingBuffer {
    private val lock = Any()
    private val items = ArrayDeque<DiagnosticEvent>(MAX_DIAGNOSTIC_EVENTS)

    fun append(event: DiagnosticEvent, activeApiKey: String = "") {
        val cleanMsg = truncateCodePoints(
            redactSecrets(event.message, activeApiKey).replace(NEWLINE_RE, " ").trim(),
            MAX_DIAGNOSTIC_MESSAGE_CHARS
        )
        val cleanEvent = event.copy(message = cleanMsg)
        synchronized(lock) {
            items.addLast(cleanEvent)
            while (items.size > MAX_DIAGNOSTIC_EVENTS) {
                items.removeFirst()
            }
        }
    }

    fun append(
        level: String,
        category: String,
        message: String,
        activeApiKey: String = "",
        epochMs: Long = System.currentTimeMillis()
    ) {
        append(
            DiagnosticEvent(
                epochMs = epochMs,
                level = level,
                category = category,
                message = message
            ),
            activeApiKey = activeApiKey
        )
    }

    fun snapshot(): List<DiagnosticEvent> {
        synchronized(lock) {
            return items.toList()
        }
    }

    val size: Int
        get() = synchronized(lock) { items.size }

    fun clear() {
        synchronized(lock) {
            items.clear()
        }
    }

    companion object {
        const val MAX_DIAGNOSTIC_EVENTS = 20
        const val MAX_DIAGNOSTIC_MESSAGE_CHARS = 200
        const val MAX_ANDROID_REPORT_BYTES = 4_096
        const val ANDROID_REPORT_MAX_EVENTS = 10
        const val REDACTED = "[REDACTED]"

        private val NEWLINE_RE = Regex("[\\r\\n]+")
        private val HANDLE_RE = Regex("(\"newHandle\"\\s*:\\s*\")[^\"]+(\")", RegexOption.IGNORE_CASE)
        private val QUERY_KEY_RE = Regex(
            "((?:api[_-]?key|key|access_token|x-goog-api-key)\\s*(?:=|:|%3D)\\s*)[^&\\s\"'>),;]+",
            RegexOption.IGNORE_CASE
        )
        private val BEARER_RE = Regex("(Bearer\\s+)[^\\s\"'>),;]+", RegexOption.IGNORE_CASE)
        private val AIZA_RE = Regex("AIza[0-9A-Za-z_-]+", RegexOption.IGNORE_CASE)
        private val AQ_RE = Regex("AQ\\.[0-9A-Za-z._-]+", RegexOption.IGNORE_CASE)
        private val AQ_ENC_RE = Regex("AQ%2E[0-9A-Za-z._%-]+", RegexOption.IGNORE_CASE)
        private val YA29_RE = Regex("ya29\\.[0-9A-Za-z._-]+", RegexOption.IGNORE_CASE)
        private val HMS_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss")

        fun encodeRfc3986(text: String): String = AppConstants.encodeRfc3986(text)

        fun truncateCodePoints(text: String, maxCodePoints: Int): String {
            val limit = maxCodePoints.coerceAtLeast(0)
            val total = text.codePointCount(0, text.length)
            if (total <= limit) return text
            val endOffset = text.offsetByCodePoints(0, limit)
            return text.substring(0, endOffset)
        }

        fun redactSecrets(text: String, activeApiKey: String = ""): String {
            var out = text
            val trimmedKey = activeApiKey.trim()
            if (trimmedKey.isNotEmpty()) {
                out = Regex(Regex.escape(trimmedKey), RegexOption.IGNORE_CASE).replace(out, REDACTED)
                val encodedKey = encodeRfc3986(trimmedKey)
                if (encodedKey != trimmedKey) {
                    out = Regex(Regex.escape(encodedKey), RegexOption.IGNORE_CASE).replace(out, REDACTED)
                }
            }

            out = HANDLE_RE.replace(out) { m -> "${m.groupValues[1]}$REDACTED${m.groupValues[2]}" }
            out = QUERY_KEY_RE.replace(out) { m -> "${m.groupValues[1]}$REDACTED" }
            out = BEARER_RE.replace(out) { m -> "${m.groupValues[1]}$REDACTED" }
            out = AIZA_RE.replace(out, REDACTED)
            out = AQ_RE.replace(out, REDACTED)
            out = AQ_ENC_RE.replace(out, REDACTED)
            out = YA29_RE.replace(out, REDACTED)
            return out
        }

        fun mapErrorCategory(
            httpCode: Int? = null,
            wsCode: Int? = null,
            jsonStatus: String? = null,
            isAudioError: Boolean = false,
            isNetworkError: Boolean = false
        ): ErrorCategory {
            if (httpCode == 429 || jsonStatus.equals("RESOURCE_EXHAUSTED", ignoreCase = true)) {
                return ErrorCategory.QUOTA_429
            }
            if (wsCode == 1007 || wsCode == 1008 || httpCode == 400 || httpCode == 404) {
                return ErrorCategory.PROTOCOL_1007
            }
            if (httpCode == 401 || httpCode == 403) {
                return ErrorCategory.AUTH
            }
            if (isAudioError) {
                return ErrorCategory.AUDIO
            }
            if (isNetworkError) {
                return ErrorCategory.NETWORK
            }
            return ErrorCategory.NONE
        }

        fun formatEventLine(
            event: DiagnosticEvent,
            activeApiKey: String = "",
            zoneId: ZoneId = ZoneId.systemDefault()
        ): String {
            val hms = Instant.ofEpochMilli(event.epochMs).atZone(zoneId).format(HMS_FORMATTER)
            val cleanMsg = truncateCodePoints(
                redactSecrets(event.message, activeApiKey).replace(NEWLINE_RE, " ").trim(),
                MAX_DIAGNOSTIC_MESSAGE_CHARS
            )
            return "$hms ${event.level} ${event.category} $cleanMsg"
        }

        fun buildFeedbackSubject(appVersion: String, isVietnamese: Boolean): String {
            return if (isVietnamese) "[ALAD Góp ý] v$appVersion" else "[ALAD Feedback] v$appVersion"
        }

        fun buildFeedbackBody(isVietnamese: Boolean): String {
            return if (isVietnamese) {
                "Nhập góp ý của bạn bên dưới:\n"
            } else {
                "Share your feedback below:\n"
            }
        }

        fun buildBugReportSubject(
            appVersion: String,
            errorCategory: ErrorCategory,
            isVietnamese: Boolean
        ): String {
            return if (isVietnamese) {
                "[ALAD Báo lỗi] v$appVersion (${errorCategory.wireName})"
            } else {
                "[ALAD Bug] v$appVersion (${errorCategory.wireName})"
            }
        }

        fun buildAndroidBugReportBody(
            appVersion: String,
            platform: String,
            selectedModel: String,
            dubbingMode: String,
            targetLang: String,
            accountTier: String,
            appLocale: String,
            errorCategory: ErrorCategory,
            lastQuotaHitEpochMs: Long?,
            events: List<DiagnosticEvent>,
            activeApiKey: String = "",
            isVietnamese: Boolean = false,
            zoneId: ZoneId = ZoneId.systemDefault()
        ): String {
            val promptLine = if (isVietnamese) {
                "Mô tả lỗi (tùy chọn):"
            } else {
                "Describe what happened (optional):"
            }
            val quotaVal = lastQuotaHitEpochMs?.toString() ?: "none"
            val diagLine = listOf(
                "ver=$appVersion",
                "platform=$platform",
                "model=$selectedModel",
                "mode=$dubbingMode",
                "lang=$targetLang",
                "tier=$accountTier",
                "ui=$appLocale",
                "err=${errorCategory.wireName}",
                "quotaAt=$quotaVal"
            ).joinToString(" ")

            val kept = events
                .takeLast(ANDROID_REPORT_MAX_EVENTS)
                .map { formatEventLine(it, activeApiKey, zoneId) }
                .toMutableList()

            fun assemble(): String {
                val lines = buildList {
                    add(promptLine)
                    add("")
                    add("--- Diagnostics ---")
                    add(diagLine)
                    addAll(kept)
                }
                return redactSecrets(lines.joinToString("\n"), activeApiKey)
            }

            var body = assemble()
            while (body.toByteArray(Charsets.UTF_8).size > MAX_ANDROID_REPORT_BYTES && kept.isNotEmpty()) {
                kept.removeAt(0)
                body = assemble()
            }

            if (body.toByteArray(Charsets.UTF_8).size > MAX_ANDROID_REPORT_BYTES) {
                val totalCodePoints = body.codePointCount(0, body.length)
                var lo = 0
                var hi = totalCodePoints
                while (lo < hi) {
                    val mid = (lo + hi + 1) / 2
                    val candidate = truncateCodePoints(body, mid)
                    if (candidate.toByteArray(Charsets.UTF_8).size <= MAX_ANDROID_REPORT_BYTES) {
                        lo = mid
                    } else {
                        hi = mid - 1
                    }
                }
                body = truncateCodePoints(body, lo)
            }

            return body
        }

        fun buildCopyFallbackText(supportEmail: String, subject: String, body: String): String {
            val header = if (supportEmail.isNotBlank()) "To: $supportEmail\n" else ""
            return "${header}Subject: $subject\n\n$body"
        }

        fun buildFeedbackEmailSpec(
            supportEmail: String = AppConstants.SUPPORT_EMAIL,
            appVersion: String = AppConstants.APP_VERSION,
            isVietnamese: Boolean
        ): SupportEmailSpec {
            val trimmedEmail = supportEmail.trim()
            val subject = buildFeedbackSubject(appVersion, isVietnamese)
            val body = buildFeedbackBody(isVietnamese)
            return SupportEmailSpec(
                supportEmail = trimmedEmail,
                subject = subject,
                body = body,
                copyFallbackText = buildCopyFallbackText(trimmedEmail, subject, body),
                canLaunchMailClient = trimmedEmail.isNotEmpty()
            )
        }

        fun buildBugReportEmailSpec(
            supportEmail: String = AppConstants.SUPPORT_EMAIL,
            appVersion: String = AppConstants.APP_VERSION,
            platform: String,
            selectedModel: String,
            dubbingMode: String,
            targetLang: String,
            accountTier: String,
            appLocale: String,
            errorCategory: ErrorCategory,
            lastQuotaHitEpochMs: Long?,
            events: List<DiagnosticEvent>,
            activeApiKey: String = "",
            isVietnamese: Boolean = false,
            zoneId: ZoneId = ZoneId.systemDefault()
        ): SupportEmailSpec {
            val trimmedEmail = supportEmail.trim()
            val subject = buildBugReportSubject(appVersion, errorCategory, isVietnamese)
            val body = buildAndroidBugReportBody(
                appVersion = appVersion,
                platform = platform,
                selectedModel = selectedModel,
                dubbingMode = dubbingMode,
                targetLang = targetLang,
                accountTier = accountTier,
                appLocale = appLocale,
                errorCategory = errorCategory,
                lastQuotaHitEpochMs = lastQuotaHitEpochMs,
                events = events,
                activeApiKey = activeApiKey,
                isVietnamese = isVietnamese,
                zoneId = zoneId
            )
            return SupportEmailSpec(
                supportEmail = trimmedEmail,
                subject = subject,
                body = body,
                copyFallbackText = buildCopyFallbackText(trimmedEmail, subject, body),
                canLaunchMailClient = trimmedEmail.isNotEmpty()
            )
        }
    }
}

object GlobalDiagnosticBuffer {
    private val buffer = DiagnosticRingBuffer()

    fun append(event: DiagnosticEvent, activeApiKey: String = "") = buffer.append(event, activeApiKey)

    fun append(
        level: String,
        category: String,
        message: String,
        activeApiKey: String = "",
        epochMs: Long = System.currentTimeMillis()
    ) = buffer.append(level, category, message, activeApiKey, epochMs)

    fun snapshot(): List<DiagnosticEvent> = buffer.snapshot()

    val size: Int get() = buffer.size

    fun clear() = buffer.clear()
}
