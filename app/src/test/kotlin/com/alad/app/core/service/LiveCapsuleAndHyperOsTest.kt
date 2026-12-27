package com.alad.app.core.service

import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.ConnectionState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalCoroutinesApi::class)
class LiveCapsuleAndHyperOsTest {

    private fun sampleState(
        connectionState: ConnectionState = ConnectionState.READY,
        isMuted: Boolean = false,
        liveCapsuleEnabled: Boolean = true,
        isLocked: Boolean = false,
        sessionGeneration: Long = 1L,
        canPromoteAndroid16: Boolean = false,
        canShowHyperOsFocus: Boolean = false
    ) = CapsuleState(
        connectionState = connectionState,
        isMuted = isMuted,
        liveCapsuleEnabled = liveCapsuleEnabled,
        isLocked = isLocked,
        appLocale = AppConstants.LOCALE_EN,
        sessionStartTimeMs = 1_700_000_000_000L,
        sessionGeneration = sessionGeneration,
        canPromoteAndroid16 = canPromoteAndroid16,
        canShowHyperOsFocus = canShowHyperOsFocus
    )

    @Test
    fun coalescerPerformsLeadingAndTrailing600msWithoutDroppingFinalState() = runTest {
        val currentGen = AtomicLong(1L)
        val dispatched = mutableListOf<CapsuleState>()
        val coalescer = LiveCapsuleCoalescer(
            scope = backgroundScope,
            minGapMs = AppConstants.LIVE_CAPSULE_MIN_GAP_MS,
            nowMs = { testScheduler.currentTime },
            isGenerationValid = { it == currentGen.get() },
            onDispatch = { dispatched.add(it) }
        )

        // Leading dispatch at t = 0
        coalescer.update(sampleState(connectionState = ConnectionState.CONNECTING))
        assertEquals(1, dispatched.size)
        assertEquals(ConnectionState.CONNECTING, dispatched[0].connectionState)

        // Burst within 600ms window: RECONNECTING at t=100, READY at t=250 -> only final READY should fire at t=600
        advanceTimeBy(100)
        coalescer.update(sampleState(connectionState = ConnectionState.RECONNECTING))
        advanceTimeBy(150)
        coalescer.update(sampleState(connectionState = ConnectionState.READY))
        runCurrent()
        assertEquals(1, dispatched.size)

        advanceTimeBy(350)
        runCurrent()
        assertEquals(2, dispatched.size)
        assertEquals(ConnectionState.READY, dispatched[1].connectionState)

        // Duplicate RenderKey after dispatch is suppressed
        coalescer.update(sampleState(connectionState = ConnectionState.READY))
        assertEquals(2, dispatched.size)
    }

    @Test
    fun immediateBypassCancelsTrailingAndGenerationBlocksZombieNotifications() = runTest {
        val currentGen = AtomicLong(1L)
        val dispatched = mutableListOf<CapsuleState>()
        val coalescer = LiveCapsuleCoalescer(
            scope = backgroundScope,
            minGapMs = AppConstants.LIVE_CAPSULE_MIN_GAP_MS,
            nowMs = { testScheduler.currentTime },
            isGenerationValid = { it == currentGen.get() },
            onDispatch = { dispatched.add(it) }
        )

        coalescer.update(sampleState(connectionState = ConnectionState.READY, isMuted = false))
        assertEquals(1, dispatched.size)

        // Schedule trailing update, then immediately toggle mute -> bypasses 600ms wait
        advanceTimeBy(100)
        coalescer.update(sampleState(connectionState = ConnectionState.RECONNECTING, isMuted = false))
        coalescer.update(sampleState(connectionState = ConnectionState.READY, isMuted = true), immediate = true)
        assertEquals(2, dispatched.size)
        assertTrue(dispatched[1].isMuted)

        // Schedule another trailing update, then stop session (bump generation + cancelPending) -> 0 zombie notifications
        advanceTimeBy(100)
        coalescer.update(sampleState(connectionState = ConnectionState.RECONNECTING, isMuted = true, sessionGeneration = 1L))
        currentGen.incrementAndGet()
        coalescer.cancelPending()
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(2, dispatched.size)
    }

    @Test
    fun shortCriticalTextAndChannelRoutingRespectLimitsAndFallbacks() {
        val live = LiveCapsuleManager.shortCriticalTextFor(ConnectionState.READY, isMuted = false)
        val mute = LiveCapsuleManager.shortCriticalTextFor(ConnectionState.READY, isMuted = true)
        val connecting = LiveCapsuleManager.shortCriticalTextFor(ConnectionState.CONNECTING, isMuted = false)

        assertEquals("LIVE", live)
        assertEquals("MUTE", mute)
        assertEquals("...", connecting)
        assertTrue(live.length <= AppConstants.LIVE_CAPSULE_ISLAND_CHARS)
        assertTrue(mute.length <= AppConstants.LIVE_CAPSULE_ISLAND_CHARS)
        assertTrue(connecting.length <= AppConstants.LIVE_CAPSULE_ISLAND_CHARS)

        // Standard channel when disabled or API < 36 without HyperOS
        assertEquals(AppConstants.CHANNEL_ID_DUBBING, LiveCapsuleManager.resolveChannelId(sampleState()))
        assertEquals(
            AppConstants.CHANNEL_ID_DUBBING,
            LiveCapsuleManager.resolveChannelId(sampleState(liveCapsuleEnabled = false, canPromoteAndroid16 = true))
        )
        // Live capsule channel when enabled + Android 16 or HyperOS
        assertEquals(
            AppConstants.CHANNEL_ID_LIVE_CAPSULE,
            LiveCapsuleManager.resolveChannelId(sampleState(liveCapsuleEnabled = true, canPromoteAndroid16 = true))
        )
        assertEquals(
            AppConstants.CHANNEL_ID_LIVE_CAPSULE,
            LiveCapsuleManager.resolveChannelId(sampleState(liveCapsuleEnabled = true, canShowHyperOsFocus = true))
        )
    }

    @Test
    fun hyperOsParamJsonRespects3072BytesIslandLimitLockRedactionAndNoSubtitles() {
        val unlockedJson = HyperOsFocusAdapter.buildFocusParamJson(
            appTitle = "ALAD",
            statusText = "Live Dubbing Active",
            islandLabel = "LIVE NOW",
            isLocked = false
        )
        val unlockedBytes = unlockedJson.toByteArray(Charsets.UTF_8).size
        assertTrue("Unlocked JSON exceeded 3072B: $unlockedBytes", unlockedBytes <= AppConstants.HYPEROS_PARAM_MAX_BYTES)
        val unlockedV2 = JSONObject(unlockedJson).getJSONObject("param_v2")
        assertEquals("alad_live", unlockedV2.getString("business"))
        assertTrue(unlockedV2.getBoolean("updatable"))
        assertFalse(unlockedV2.getBoolean("enableFloat"))
        assertTrue(unlockedV2.has("actions"))
        val islandTitle = unlockedV2.getJSONObject("param_island")
            .getJSONObject("bigIslandArea")
            .getJSONObject("textInfo")
            .getString("title")
        assertTrue("Island title > 6 chars: $islandTitle", islandTitle.length <= AppConstants.LIVE_CAPSULE_ISLAND_CHARS)

        // Locked screen redacts actions
        val lockedJson = HyperOsFocusAdapter.buildFocusParamJson(
            appTitle = "ALAD",
            statusText = "Live Dubbing Active",
            islandLabel = "MUTE",
            isLocked = true
        )
        val lockedV2 = JSONObject(lockedJson).getJSONObject("param_v2")
        assertFalse("Locked JSON must omit actions", lockedV2.has("actions"))

        // Oversized input still stays <= 3072 UTF-8 bytes
        val hugeJson = HyperOsFocusAdapter.buildFocusParamJson(
            appTitle = "ALAD ".repeat(400),
            statusText = "Đang lồng tiếng trực tiếp ".repeat(400),
            islandLabel = "LỒNG TIẾNG",
            isLocked = false
        )
        assertTrue(hugeJson.toByteArray(Charsets.UTF_8).size <= AppConstants.HYPEROS_PARAM_MAX_BYTES)
    }

    @Test
    fun hyperOsFocusCacheRespects60sTtlInvalidationAndThrowableFallback() {
        HyperOsFocusAdapter.invalidateFocusCache()
        val calls = AtomicInteger(0)

        // First call caches true for 60s
        assertTrue(HyperOsFocusAdapter.checkCanShowFocusWithCache(nowMs = 1_000L) {
            calls.incrementAndGet()
            true
        })
        assertTrue(HyperOsFocusAdapter.checkCanShowFocusWithCache(nowMs = 30_000L) {
            calls.incrementAndGet()
            false
        })
        assertEquals(1, calls.get())

        // Invalidate forces fresh query; Throwable caches false safely
        HyperOsFocusAdapter.invalidateFocusCache()
        assertFalse(HyperOsFocusAdapter.checkCanShowFocusWithCache(nowMs = 31_000L) {
            calls.incrementAndGet()
            throw SecurityException("Provider denied")
        })
        assertEquals(2, calls.get())

        // Cached false reused within TTL, refreshed after 60s
        assertFalse(HyperOsFocusAdapter.checkCanShowFocusWithCache(nowMs = 50_000L) {
            calls.incrementAndGet()
            true
        })
        assertEquals(2, calls.get())

        assertTrue(HyperOsFocusAdapter.checkCanShowFocusWithCache(nowMs = 92_000L) {
            calls.incrementAndGet()
            true
        })
        assertEquals(3, calls.get())
    }
}
