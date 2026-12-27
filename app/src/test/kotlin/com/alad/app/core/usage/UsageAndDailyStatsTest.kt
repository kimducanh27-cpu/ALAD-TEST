package com.alad.app.core.usage

import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.DailyUsageStats
import com.alad.app.core.network.GeminiProtocol
import com.alad.app.data.repository.DailyStatsManager
import com.alad.app.data.repository.InMemoryDailyStatsStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class UsageAndDailyStatsTest {

    @Test
    fun h2_01_to_h2_03_microdollarMathUsdBoundariesAndTierDisplayMatrix() {
        var stats = UsageCalculator.createEmptyDailyStats("2026-12-25")
        assertFalse(stats.todayApiUsageSeen)

        // H2-03: Paid Tier with todayApiUsageSeen == false -> PAID_AWAITING_USAGE (never fake $0.00)
        val paidAwaiting = UsageCalculator.resolveUsageDisplay(
            accountTier = AppConstants.TIER_PAID,
            stats = stats,
            isVertexExpressKey = false
        )
        assertTrue(paidAwaiting.isPaidTier)
        assertFalse(paidAwaiting.hasApiUsage)
        assertEquals(UsageCostDisplayMode.PAID_AWAITING_USAGE, paidAwaiting.costDisplayMode)
        assertEquals(AppConstants.CLOUD_BILLING_URL, paidAwaiting.externalUrl)

        val frames = listOf(
            """{"serverContent":{"outputTranscription":{"text":"Chào bạn,"}},"usageMetadata":{"promptTokenCount":25,"responseTokenCount":25}}""",
            """{"usageMetadata":{"promptTokenCount":25,"responseTokenCount":25}}""",
            """{"usageMetadata":{"promptTokenCount":25,"responseTokenCount":25}}""",
            """{"usageMetadata":{"promptTokenCount":25,"candidatesTokenCount":25}}"""
        )

        var parsedText = ""
        for (raw in frames) {
            val parsed = GeminiProtocol.parseServerMessage(raw)
            if (parsed.outputText != null) parsedText += parsed.outputText
            stats = UsageCalculator.applyWsUsageFrame(stats, parsed, "2026-12-25")
        }

        assertEquals("Chào bạn,", parsedText)
        assertTrue(stats.todayApiUsageSeen)
        assertEquals(100L, stats.todayPromptTokens)
        assertEquals(100L, stats.todayResponseTokens)

        // H2-01: Paid Tier with measured API tokens -> $0.0025 + Billing URL + Vertex AQ. hint
        val paidWithUsage = UsageCalculator.resolveUsageDisplay(
            accountTier = AppConstants.TIER_PAID,
            stats = stats,
            isVertexExpressKey = true
        )
        assertEquals(2450L, paidWithUsage.costMicros)
        assertEquals("$0.0025", paidWithUsage.formattedUsd)
        assertEquals(UsageCostDisplayMode.PAID_ESTIMATED_USD, paidWithUsage.costDisplayMode)
        assertEquals(AppConstants.CLOUD_BILLING_URL, paidWithUsage.externalUrl)
        assertTrue(paidWithUsage.showVertexHint)

        // H2-02: Free Tier with measured API tokens -> FREE_TIER + Rate Limits URL
        val freeWithUsage = UsageCalculator.resolveUsageDisplay(
            accountTier = AppConstants.TIER_FREE,
            stats = stats,
            isVertexExpressKey = false
        )
        assertFalse(freeWithUsage.isPaidTier)
        assertTrue(freeWithUsage.hasApiUsage)
        assertEquals(UsageCostDisplayMode.FREE_TIER, freeWithUsage.costDisplayMode)
        assertEquals(AppConstants.AI_STUDIO_APIKEY_URL, freeWithUsage.externalUrl)

        // formatUsd rounding boundaries
        assertEquals("$0.00", UsageCalculator.formatUsd(-10L))
        assertEquals("$0.00", UsageCalculator.formatUsd(0L))
        assertEquals("$0.0000", UsageCalculator.formatUsd(1L))
        assertEquals("$0.0001", UsageCalculator.formatUsd(50L))
        assertEquals("$0.0099", UsageCalculator.formatUsd(9_949L))
        assertEquals("$0.0100", UsageCalculator.formatUsd(9_950L))
        assertEquals("$0.0100", UsageCalculator.formatUsd(9_999L))
        assertEquals("$0.01", UsageCalculator.formatUsd(10_000L))
        assertEquals("$0.30", UsageCalculator.formatUsd(304_500L))
    }

    @Test
    fun saturationCapsOverflowGuardsAndCorruptOrFutureDateRollover() {
        val saturated = UsageCalculator.applyTokenDelta(
            stats = DailyUsageStats(
                usageDateKey = "2026-12-25",
                todaySeconds = 120_000L,
                todaySessions = 50_000,
                todayPromptTokens = 900_000_000L,
                todayResponseTokens = 900_000_000L
            ),
            todayDateKey = "2026-12-25",
            promptDelta = Long.MAX_VALUE,
            responseDelta = Long.MAX_VALUE,
            apiUsageSeen = true
        )
        assertEquals(UsageCalculator.MAX_TODAY_SECONDS, saturated.todaySeconds)
        assertEquals(UsageCalculator.MAX_TODAY_SESSIONS, saturated.todaySessions)
        assertEquals(UsageCalculator.MAX_TODAY_TOKENS, saturated.todayPromptTokens)
        assertEquals(UsageCalculator.MAX_TODAY_TOKENS, saturated.todayResponseTokens)

        // Invalid / future date keys reset cleanly
        assertFalse(UsageCalculator.isValidDateKey("2026-02-30"))
        assertFalse(UsageCalculator.isValidDateKey("bad"))
        assertFalse(UsageCalculator.isValidDateKey(""))
        for (badDate in listOf("2099-01-01", "2026-02-30", "bad", "")) {
            val reset = UsageCalculator.applyDateRollover(
                saturated.copy(usageDateKey = badDate),
                todayDateKey = "2026-12-25"
            )
            assertEquals("2026-12-25", reset.usageDateKey)
            assertEquals(0L, reset.todaySeconds)
            assertEquals(0, reset.todaySessions)
            assertFalse(reset.todayApiUsageSeen)
        }
    }

    @Test
    fun h6_01_sessionsIncrementOnlyOnFirstReadyAndQuota429ClearsOnNextReady() {
        var stats = UsageCalculator.createEmptyDailyStats("2026-12-25")
        assertEquals(0, stats.todaySessions)
        assertNull(stats.lastQuotaHitEpochMs)

        stats = UsageCalculator.applySetupCompleteToStats(stats, "2026-12-25", isFirstReadyInSession = true)
        assertEquals(1, stats.todaySessions)
        assertNull(stats.lastQuotaHitEpochMs)

        stats = UsageCalculator.applySetupCompleteToStats(stats, "2026-12-25", isFirstReadyInSession = false)
        assertEquals(1, stats.todaySessions)

        stats = UsageCalculator.applyQuota429ToStats(stats, "2026-12-25", 1_766_666_000_000L)
        assertEquals(1, stats.todaySessions)
        assertEquals(1_766_666_000_000L, stats.lastQuotaHitEpochMs)

        stats = UsageCalculator.applySetupCompleteToStats(stats, "2026-12-25", isFirstReadyInSession = true)
        assertEquals(2, stats.todaySessions)
        assertNull(stats.lastQuotaHitEpochMs)

        val rolled = UsageCalculator.applyDateRollover(stats, "2026-12-26")
        assertEquals(0, rolled.todaySessions)
        assertEquals("2026-12-26", rolled.usageDateKey)
    }

    @Test
    fun h7_01_durationFormattingEnAndVi() {
        assertEquals("45s", UsageCalculator.formatDuration(45L, isVietnamese = false))
        assertEquals("45s", UsageCalculator.formatDuration(45L, isVietnamese = true))
        assertEquals("1m 15s", UsageCalculator.formatDuration(75L, isVietnamese = false))
        assertEquals("1p 15s", UsageCalculator.formatDuration(75L, isVietnamese = true))
        assertEquals("1h 05m", UsageCalculator.formatDuration(3_900L, isVietnamese = false))
        assertEquals("1g 05p", UsageCalculator.formatDuration(3_900L, isVietnamese = true))
    }

    @Test
    fun h7_02_periodic60sCheckpointsBoundLossAndPreserveSubsecondRemainder() = runTest {
        val zone = ZoneId.of("UTC")
        var wallMs = LocalDateTime.of(2026, 12, 25, 10, 0, 0).atZone(zone).toInstant().toEpochMilli()
        var monoMs = 10_000L

        val store = InMemoryDailyStatsStore()
        val mgr = DailyStatsManager(
            store = store,
            wallClockMs = { wallMs },
            monoClockMs = { monoMs },
            zoneId = zone
        )

        mgr.ensureCurrentDay()
        mgr.recordFirstReady()
        mgr.onReadyStarted(monoMs)

        wallMs += 60_400L
        monoMs += 60_400L
        mgr.onUsageMetadata(50L, 50L)
        mgr.checkpoint(pauseClock = false)
        assertEquals(60L, store.read()!!.todaySeconds)
        assertEquals(50L, store.read()!!.todayPromptTokens)

        wallMs += 60_700L
        monoMs += 60_700L
        mgr.onUsageMetadata(50L, 50L)
        mgr.checkpoint(pauseClock = false)
        assertEquals(121L, store.read()!!.todaySeconds)
        assertEquals(100L, store.read()!!.todayPromptTokens)

        wallMs += 4_000L
        monoMs += 4_000L
        assertEquals(125L, mgr.getLiveSnapshot().todaySeconds)
        assertTrue(store.read()!!.todaySeconds >= 120L)
    }

    @Test
    fun h7_03_crossMidnightProportionalSplitAndEnsureCurrentDayMidSession() = runTest {
        val zone = ZoneId.of("UTC")
        val day1Stats = DailyUsageStats(
            usageDateKey = "2026-12-25",
            todaySeconds = 300L,
            todaySessions = 4,
            todayPromptTokens = 500L,
            todayResponseTokens = 200L,
            todayApiUsageSeen = true,
            lastQuotaHitEpochMs = 1_766_666_000_000L
        )
        // Session running from 23:59:10 to 00:01:20 -> monoDelta = 130s, post-midnight = 80s
        val startWallMs = LocalDateTime.of(2026, 12, 25, 23, 59, 10).atZone(zone).toInstant().toEpochMilli()
        val endWallMs = LocalDateTime.of(2026, 12, 26, 0, 1, 20).atZone(zone).toInstant().toEpochMilli()
        var wallMs = startWallMs
        var monoMs = 50_000L
        var rolloverNotified = 0

        val store = InMemoryDailyStatsStore(day1Stats)
        val mgr = DailyStatsManager(
            store = store,
            wallClockMs = { wallMs },
            monoClockMs = { monoMs },
            zoneId = zone,
            onDayRolledOver = { rolloverNotified++ }
        )

        mgr.onReadyStarted(monoMs)
        wallMs = endWallMs
        monoMs += 130_000L

        // Opening TodaySummarySheet triggers ensureCurrentDay() mid-session -> MUST split proportionally to 80s!
        val result = mgr.ensureCurrentDay()
        assertEquals("2026-12-26", result.usageDateKey)
        assertEquals(0, result.todaySessions)
        assertEquals(0L, result.todayPromptTokens)
        assertEquals(0L, result.todayResponseTokens)
        assertFalse(result.todayApiUsageSeen)
        assertNull(result.lastQuotaHitEpochMs)
        assertEquals(80L, result.todaySeconds)
        assertEquals(1, rolloverNotified)

        // 10s later, live snapshot must show 90s (NOT 140s!)
        wallMs += 10_000L
        monoMs += 10_000L
        assertEquals(90L, mgr.getLiveSnapshot().todaySeconds)
        assertEquals("1m 20s", UsageCalculator.formatDuration(result.todaySeconds, isVietnamese = false))
        assertEquals("1p 20s", UsageCalculator.formatDuration(result.todaySeconds, isVietnamese = true))
    }

    @Test
    fun rapidStopSyncPauseThenImmediateSession2StartPreservesSession2Clock() = runTest {
        val zone = ZoneId.of("UTC")
        var wallMs = LocalDateTime.of(2026, 12, 25, 12, 0, 0).atZone(zone).toInstant().toEpochMilli()
        var monoMs = 1_000L

        val store = InMemoryDailyStatsStore()
        val mgr = DailyStatsManager(
            store = store,
            wallClockMs = { wallMs },
            monoClockMs = { monoMs },
            zoneId = zone
        )

        // Session 1 runs 15s, then onDestroy synchronously pauses clock
        mgr.onReadyStarted(monoMs)
        wallMs += 15_000L
        monoMs += 15_000L
        mgr.pauseClockSync(monoMs)

        // 5s idle gap, then Session 2 starts BEFORE Session 1's async checkpoint runs
        wallMs += 5_000L
        monoMs += 5_000L
        mgr.onReadyStarted(monoMs)

        // Session 1's async flush runs with pauseClock = false -> must persist 15s AND keep Session 2 timer running
        mgr.checkpoint(pauseClock = false)
        assertEquals(15L, store.read()!!.todaySeconds)

        // Session 2 runs 20s -> must record 15 + 20 = 35s (idle 5s excluded, timer intact!)
        wallMs += 20_000L
        monoMs += 20_000L
        mgr.checkpoint(pauseClock = true)
        assertEquals(35L, store.read()!!.todaySeconds)
    }
}
