package com.alad.app.core.usage

import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.CheckpointResult
import com.alad.app.core.model.DailyUsageStats
import com.alad.app.core.model.ParsedWsFrame
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class UsageCostDisplayMode {
    FREE_TIER,
    PAID_AWAITING_USAGE,
    PAID_ESTIMATED_USD
}

data class TodayUsageDisplaySpec(
    val isPaidTier: Boolean,
    val hasApiUsage: Boolean,
    val promptTokens: Long,
    val responseTokens: Long,
    val costMicros: Long,
    val formattedUsd: String,
    val costDisplayMode: UsageCostDisplayMode,
    val showQuota429Badge: Boolean,
    val externalUrl: String,
    val showVertexHint: Boolean
)

object UsageCalculator {
    const val MAX_TODAY_SECONDS = 90_000L
    const val MAX_TODAY_SESSIONS = 10_000
    const val MAX_TODAY_TOKENS = 1_000_000_000L

    private val DATE_KEY_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val DATE_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE

    fun clampLong(value: Long, max: Long): Long {
        if (value <= 0L) return 0L
        return minOf(value, max)
    }

    fun clampInt(value: Int, max: Int): Int {
        if (value <= 0) return 0
        return minOf(value, max)
    }

    fun getLocalDateKey(wallMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val localDate = Instant.ofEpochMilli(wallMs).atZone(zoneId).toLocalDate()
        return localDate.format(DATE_FORMATTER)
    }

    fun isValidDateKey(value: String?): Boolean {
        if (value == null || !DATE_KEY_REGEX.matches(value)) return false
        return runCatching {
            val parsed = LocalDate.parse(value, DATE_FORMATTER)
            parsed.format(DATE_FORMATTER) == value
        }.getOrDefault(false)
    }

    fun createEmptyDailyStats(todayDateKey: String): DailyUsageStats {
        return DailyUsageStats(usageDateKey = todayDateKey)
    }

    fun applyDateRollover(stats: DailyUsageStats, todayDateKey: String): DailyUsageStats {
        return if (!isValidDateKey(stats.usageDateKey) || stats.usageDateKey != todayDateKey) {
            createEmptyDailyStats(todayDateKey)
        } else {
            stats.copy(
                todaySeconds = clampLong(stats.todaySeconds, MAX_TODAY_SECONDS),
                todaySessions = clampInt(stats.todaySessions, MAX_TODAY_SESSIONS),
                todayPromptTokens = clampLong(stats.todayPromptTokens, MAX_TODAY_TOKENS),
                todayResponseTokens = clampLong(stats.todayResponseTokens, MAX_TODAY_TOKENS),
                lastQuotaHitEpochMs = stats.lastQuotaHitEpochMs?.takeIf { it > 0L }
            )
        }
    }

    fun computeReferenceCostMicros(todayPromptTokens: Long, todayResponseTokens: Long): Long {
        val prompt = clampLong(todayPromptTokens, MAX_TODAY_TOKENS)
        val response = clampLong(todayResponseTokens, MAX_TODAY_TOKENS)
        return (prompt * 7L + response * 42L + 1L) / 2L
    }

    fun formatUsd(costMicros: Long): String {
        if (costMicros <= 0L) return "$0.00"
        if (costMicros < 10_000L) {
            val tenThousandths = (costMicros + 50L) / 100L
            val whole = tenThousandths / 10_000L
            val frac = (tenThousandths % 10_000L).toString().padStart(4, '0')
            return "$$whole.$frac"
        }
        val cents = (costMicros + 5_000L) / 10_000L
        val whole = cents / 100L
        val frac = (cents % 100L).toString().padStart(2, '0')
        return "$$whole.$frac"
    }

    fun formatDuration(seconds: Long, isVietnamese: Boolean): String {
        val sec = seconds.coerceAtLeast(0L)
        if (sec < 60L) {
            return "${sec}s"
        }
        if (sec < 3_600L) {
            val mins = sec / 60L
            val remSec = (sec % 60L).toString().padStart(2, '0')
            return if (isVietnamese) "${mins}p ${remSec}s" else "${mins}m ${remSec}s"
        }
        val hours = sec / 3_600L
        val remMins = ((sec % 3_600L) / 60L).toString().padStart(2, '0')
        return if (isVietnamese) "${hours}g ${remMins}p" else "${hours}h ${remMins}m"
    }

    fun applyDurationCheckpoint(
        stats: DailyUsageStats,
        nowWallMs: Long,
        monoDeltaMs: Long,
        remainderMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): CheckpointResult {
        val zonedNow = Instant.ofEpochMilli(nowWallMs).atZone(zoneId)
        val todayKey = zonedNow.toLocalDate().format(DATE_FORMATTER)
        val clampedDeltaMs = monoDeltaMs.coerceAtLeast(0L)
        val needsRollover = !isValidDateKey(stats.usageDateKey) || stats.usageDateKey != todayKey

        if (needsRollover) {
            val localMidnightMs = zonedNow.toLocalDate().atStartOfDay(zoneId).toInstant().toEpochMilli()
            val elapsedSinceMidnight = (nowWallMs - localMidnightMs).coerceAtLeast(0L)
            val postMidnightMs = minOf(clampedDeltaMs, elapsedSinceMidnight).coerceAtLeast(0L)
            val addSec = postMidnightMs / 1_000L
            val nextRemainder = postMidnightMs % 1_000L
            return CheckpointResult(
                stats = createEmptyDailyStats(todayKey).copy(
                    todaySeconds = clampLong(addSec, MAX_TODAY_SECONDS)
                ),
                remainderMs = nextRemainder,
                rolledOver = true
            )
        }

        val totalMs = remainderMs.coerceAtLeast(0L) + clampedDeltaMs
        val addSec = totalMs / 1_000L
        val nextRemainder = totalMs % 1_000L
        return CheckpointResult(
            stats = stats.copy(
                todaySeconds = clampLong(stats.todaySeconds + addSec, MAX_TODAY_SECONDS)
            ),
            remainderMs = nextRemainder,
            rolledOver = false
        )
    }

    fun applyTokenDelta(
        stats: DailyUsageStats,
        todayDateKey: String,
        promptDelta: Long,
        responseDelta: Long,
        apiUsageSeen: Boolean
    ): DailyUsageStats {
        val base = applyDateRollover(stats, todayDateKey)
        if (!apiUsageSeen && promptDelta <= 0L && responseDelta <= 0L) return base
        val safePromptDelta = clampLong(promptDelta, MAX_TODAY_TOKENS)
        val safeResponseDelta = clampLong(responseDelta, MAX_TODAY_TOKENS)
        return base.copy(
            todayPromptTokens = clampLong(base.todayPromptTokens + safePromptDelta, MAX_TODAY_TOKENS),
            todayResponseTokens = clampLong(base.todayResponseTokens + safeResponseDelta, MAX_TODAY_TOKENS),
            todayApiUsageSeen = true
        )
    }

    fun resolveUsageDisplay(
        accountTier: String,
        stats: DailyUsageStats,
        isVertexExpressKey: Boolean
    ): TodayUsageDisplaySpec {
        val isPaid = AppConstants.resolveAccountTier(accountTier) == AppConstants.TIER_PAID
        val hasApiUsage = stats.todayApiUsageSeen
        val costMicros = computeReferenceCostMicros(stats.todayPromptTokens, stats.todayResponseTokens)
        val mode = when {
            !isPaid -> UsageCostDisplayMode.FREE_TIER
            hasApiUsage -> UsageCostDisplayMode.PAID_ESTIMATED_USD
            else -> UsageCostDisplayMode.PAID_AWAITING_USAGE
        }
        return TodayUsageDisplaySpec(
            isPaidTier = isPaid,
            hasApiUsage = hasApiUsage,
            promptTokens = stats.todayPromptTokens,
            responseTokens = stats.todayResponseTokens,
            costMicros = costMicros,
            formattedUsd = formatUsd(costMicros),
            costDisplayMode = mode,
            showQuota429Badge = stats.lastQuotaHitEpochMs != null,
            externalUrl = if (isPaid) AppConstants.CLOUD_BILLING_URL else AppConstants.AI_STUDIO_APIKEY_URL,
            showVertexHint = isVertexExpressKey
        )
    }

    fun applyWsUsageFrame(
        stats: DailyUsageStats,
        frame: ParsedWsFrame,
        todayDateKey: String
    ): DailyUsageStats {
        return applyTokenDelta(
            stats = stats,
            todayDateKey = todayDateKey,
            promptDelta = frame.promptTokensDelta,
            responseDelta = frame.responseTokensDelta,
            apiUsageSeen = frame.hasUsageMetadata
        )
    }

    fun applySetupCompleteToStats(
        stats: DailyUsageStats,
        todayDateKey: String,
        isFirstReadyInSession: Boolean
    ): DailyUsageStats {
        val base = applyDateRollover(stats, todayDateKey)
        if (!isFirstReadyInSession) return base
        return base.copy(
            todaySessions = clampInt(base.todaySessions + 1, MAX_TODAY_SESSIONS),
            lastQuotaHitEpochMs = null
        )
    }

    fun applyQuota429ToStats(
        stats: DailyUsageStats,
        todayDateKey: String,
        nowEpochMs: Long
    ): DailyUsageStats {
        val base = applyDateRollover(stats, todayDateKey)
        val safeEpoch = if (nowEpochMs > 0L) nowEpochMs else System.currentTimeMillis()
        return base.copy(lastQuotaHitEpochMs = safeEpoch)
    }
}
