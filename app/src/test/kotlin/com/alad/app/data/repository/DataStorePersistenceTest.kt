package com.alad.app.data.repository

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.ConnectionState
import com.alad.app.core.model.DailyUsageStats
import com.alad.app.core.model.ErrorCategory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class InMemoryDailyStatsStore(initial: DailyUsageStats? = null) : DailyStatsStore {
    private val state = MutableStateFlow(initial)
    override suspend fun read(): DailyUsageStats? = state.value
    override suspend fun write(stats: DailyUsageStats) {
        state.value = stats
    }
}

/**
 * Cross-platform in-memory DataStore<Preferences> avoiding Windows NTFS File.renameTo()
 * restriction in androidx.datastore:1.0.0 while exercising atomic edit transactions
 * and Flow emission semantics.
 */
private class FakePreferencesDataStore(
    initial: Preferences = emptyPreferences(),
    private val failReadsWithIo: Boolean = false
) : DataStore<Preferences> {
    private val mutex = Mutex()
    private val state = MutableStateFlow(initial)

    override val data: Flow<Preferences> = if (failReadsWithIo) {
        flow { throw IOException("Simulated disk read error") }
    } else {
        state
    }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        return mutex.withLock {
            val updated = transform(state.value).toPreferences()
            state.value = updated
            updated
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DataStorePersistenceTest {

    @Test
    fun settingsDataStoreAtomicTargetLangAndDialectEmitsSingleTupleWithoutTornState() = runTest {
        val dataStore = FakePreferencesDataStore()
        val repo = UserPreferencesRepository(dataStore)

        // Seed initial (en, en-US)
        repo.updateTargetLangAndDialect("en", "en-US")
        assertEquals("en" to "en-US", repo.targetLangAndDialectFlow.take(1).toList().first())

        val emissions = mutableListOf<Pair<String, String>>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repo.targetLangAndDialectFlow.collect { emissions.add(it) }
        }

        // Single atomic switch from (en, en-US) -> (es, "") must NEVER emit torn ("es", "en-US")
        repo.updateTargetLangAndDialect("es", "")
        testScheduler.advanceUntilIdle()
        collector.cancel()

        assertFalse("Torn intermediate tuple (es, en-US) emitted!", emissions.contains("es" to "en-US"))
        assertEquals("es" to "", emissions.last())

        val snap = repo.readSnapshot()
        assertEquals("es", snap.targetLang)
        assertEquals("", snap.targetDialect)
        assertEquals(AppConstants.DEFAULT_GEMINI_LIVE_MODEL, snap.selectedModel)
        assertEquals(AppConstants.TIER_FREE, snap.accountTier)
        assertEquals(AppConstants.THEME_DARK, snap.themeMode)
    }

    @Test
    fun settingsAndDailyStatsDataStoresRoundTripAndRecoverFromCorruptionAndIoErrors() = runTest {
        // 1. Verify ReplaceFileCorruptionHandler recovers cleanly to emptyPreferences()
        val corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
        val recoveredPrefs = corruptionHandler.handleCorruption(
            CorruptionException("Unable to parse preferences proto.")
        )
        assertEquals(emptyPreferences(), recoveredPrefs)

        // 2. Verify IOException on read falls back cleanly to safe defaults
        val failingSettingsRepo = UserPreferencesRepository(FakePreferencesDataStore(failReadsWithIo = true))
        val fallbackSnap = failingSettingsRepo.readSnapshot()
        assertEquals(AppConstants.DEFAULT_GEMINI_LIVE_MODEL, fallbackSnap.selectedModel)
        assertEquals(AppConstants.DEFAULT_TARGET_LANG, fallbackSnap.targetLang)
        assertEquals(AppConstants.LOCALE_SYSTEM, fallbackSnap.appLocale)

        // 3. Verify DataStoreDailyStatsStore round-trip & quota removal
        val dailyStore = DataStoreDailyStatsStore(FakePreferencesDataStore())
        assertNull(dailyStore.read())

        val sample = DailyUsageStats(
            usageDateKey = "2026-12-26",
            todaySeconds = 125L,
            todaySessions = 2,
            todayPromptTokens = 400L,
            todayResponseTokens = 250L,
            todayApiUsageSeen = true,
            lastQuotaHitEpochMs = 1_766_666_000_000L
        )
        dailyStore.write(sample)
        assertEquals(sample, dailyStore.read())

        val clearedQuota = sample.copy(lastQuotaHitEpochMs = null)
        dailyStore.write(clearedQuota)
        assertNull(dailyStore.read()!!.lastQuotaHitEpochMs)
    }

    @Test
    fun s2sG2SettingsRoundTripAndSessionCapturingStateFlows() = runTest {
        val dataStore = FakePreferencesDataStore()
        val repo = UserPreferencesRepository(dataStore)

        // Defaults for S2S G2 keys
        val defaults = repo.readSnapshot()
        assertEquals(AppConstants.BG_DUCK_DYNAMIC_FOCUS, defaults.bgDuckingMode)
        assertTrue(defaults.voiceClarityEqEnabled)
        assertFalse(defaults.inputBgmFilterEnabled)

        // Persist valid values & verify round-trip
        repo.updateBgDuckingMode(AppConstants.BG_DUCK_STATIC_MIXER)
        repo.updateVoiceClarityEqEnabled(false)
        repo.updateInputBgmFilterEnabled(true)

        val updated = repo.readSnapshot()
        assertEquals(AppConstants.BG_DUCK_STATIC_MIXER, updated.bgDuckingMode)
        assertFalse(updated.voiceClarityEqEnabled)
        assertTrue(updated.inputBgmFilterEnabled)

        // RAM StateFlows for S2S capture & silence warning
        DubbingSessionRepository.resetSession()
        assertFalse(DubbingSessionRepository.isCapturingFlow.first())

        DubbingSessionRepository.updateSessionState(
            state = ConnectionState.READY,
            errorCategory = ErrorCategory.NONE,
            activeModel = AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE
        )
        assertTrue(DubbingSessionRepository.isCapturingFlow.first())
        DubbingSessionRepository.setCaptureSilenceWarning(true)
        assertTrue(DubbingSessionRepository.captureSilenceWarning.value)

        // Stop resets live RAM fields cleanly
        DubbingSessionRepository.resetSession()
        assertFalse(DubbingSessionRepository.isCapturingFlow.first())
        assertFalse(DubbingSessionRepository.captureSilenceWarning.value)
    }

    @Test
    fun legacyUpgradePreferencesWithRemovedKeysReadCleanlyAndPreserveS2sG2() = runTest {
        // Simulate an upgraded device whose DataStore still holds legacy keys from prior versions
        val legacyPrefs = mutablePreferencesOf(
            stringPreferencesKey("translation_engine") to "tts",
            stringPreferencesKey("tts_model") to "gemini-3.8-flash-tts",
            booleanPreferencesKey("tts_caption_screen_enabled") to true,
            floatPreferencesKey("tts_speech_rate") to 1.25f,
            stringPreferencesKey("bg_ducking_mode") to AppConstants.BG_DUCK_STATIC_MIXER,
            booleanPreferencesKey("voice_clarity_eq_enabled") to false,
            booleanPreferencesKey("input_bgm_filter_enabled") to true,
            stringPreferencesKey("target_lang") to "ja",
            stringPreferencesKey("selected_model") to AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE
        )
        val repo = UserPreferencesRepository(FakePreferencesDataStore(initial = legacyPrefs))

        val snap = repo.readSnapshot()
        assertEquals(AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE, snap.selectedModel)
        assertEquals("ja", snap.targetLang)
        assertEquals(AppConstants.BG_DUCK_STATIC_MIXER, snap.bgDuckingMode)
        assertFalse(snap.voiceClarityEqEnabled)
        assertTrue(snap.inputBgmFilterEnabled)
        assertEquals(AppConstants.THEME_DARK, snap.themeMode)
        assertEquals(AppConstants.ACCENT_QUIET_INK, snap.accentPalette)
        assertEquals(AppConstants.ICON_STYLE_TONAL, snap.iconStyle)
    }

    @Test
    fun themeCardsPreferencesRoundTripSanitizeAndNoWriteBackOnRead() = runTest {
        // 1. Corrupt/legacy values on disk fallback cleanly without mutating persisted keys on read
        val legacyDataStore = FakePreferencesDataStore(
            initial = mutablePreferencesOf(
                UserPreferencesRepository.THEME_MODE to "invalid_theme",
                UserPreferencesRepository.ACCENT_PALETTE to "emerald",
                UserPreferencesRepository.ICON_STYLE to "legacy_grid"
            )
        )
        val legacyRepo = UserPreferencesRepository(legacyDataStore)
        val fallbackSnap = legacyRepo.readSnapshot()
        assertEquals(AppConstants.THEME_DARK, fallbackSnap.themeMode)
        assertEquals(AppConstants.ACCENT_QUIET_INK, fallbackSnap.accentPalette)
        assertEquals(AppConstants.ICON_STYLE_TONAL, fallbackSnap.iconStyle)

        // Verify no write-back occurred during read
        val rawAfterRead = legacyDataStore.data.first()
        assertEquals("emerald", rawAfterRead[UserPreferencesRepository.ACCENT_PALETTE])
        assertEquals("legacy_grid", rawAfterRead[UserPreferencesRepository.ICON_STYLE])

        // 2. Stored "dynamic" is preserved in DataStore; runtime fallback happens at API < 31 consumer
        val dynamicDataStore = FakePreferencesDataStore(
            initial = mutablePreferencesOf(
                UserPreferencesRepository.THEME_MODE to AppConstants.THEME_SYSTEM,
                UserPreferencesRepository.ACCENT_PALETTE to AppConstants.ACCENT_DYNAMIC,
                UserPreferencesRepository.ICON_STYLE to AppConstants.ICON_STYLE_MINIMAL
            )
        )
        val dynamicRepo = UserPreferencesRepository(dynamicDataStore)
        val dynamicSnap = dynamicRepo.readSnapshot()
        assertEquals(AppConstants.THEME_SYSTEM, dynamicSnap.themeMode)
        assertEquals(AppConstants.ACCENT_DYNAMIC, dynamicSnap.accentPalette)
        assertEquals(AppConstants.ICON_STYLE_MINIMAL, dynamicSnap.iconStyle)
        assertEquals(
            AppConstants.ACCENT_QUIET_INK,
            AppConstants.resolveAccentPalette(dynamicSnap.accentPalette, isDynamicSupported = false)
        )

        // 3. Round-trip updates sanitize invalid values and persist valid transitions
        val repo = UserPreferencesRepository(FakePreferencesDataStore())
        repo.updateThemeMode(AppConstants.THEME_SYSTEM)
        repo.updateAccentPalette(AppConstants.ACCENT_TEAL)
        repo.updateIconStyle(AppConstants.ICON_STYLE_OUTLINED)

        val updated = repo.readSnapshot()
        assertEquals(AppConstants.THEME_SYSTEM, updated.themeMode)
        assertEquals(AppConstants.ACCENT_TEAL, updated.accentPalette)
        assertEquals(AppConstants.ICON_STYLE_OUTLINED, updated.iconStyle)

        repo.updateAccentPalette("emerald")
        repo.updateIconStyle("unknown")
        val sanitized = repo.readSnapshot()
        assertEquals(AppConstants.ACCENT_QUIET_INK, sanitized.accentPalette)
        assertEquals(AppConstants.ICON_STYLE_TONAL, sanitized.iconStyle)
    }

    @Test
    fun overlayDockPreferencesAtomicRoundTripAndLegacyNaNFallback() = runTest {
        // 1. Missing keys / NaN / Infinity / invalid side fallback safely without write-back on read
        val corruptDataStore = FakePreferencesDataStore(
            initial = mutablePreferencesOf(
                UserPreferencesRepository.OVERLAY_DOCK_SIDE to "center",
                UserPreferencesRepository.OVERLAY_DOCK_Y_FRACTION to Float.NaN
            )
        )
        val corruptRepo = UserPreferencesRepository(corruptDataStore)
        val fallbackSnap = corruptRepo.readSnapshot()
        assertEquals(AppConstants.DEFAULT_OVERLAY_DOCK_SIDE, fallbackSnap.overlayDockSide)
        assertEquals(AppConstants.DEFAULT_OVERLAY_DOCK_Y_FRACTION, fallbackSnap.overlayDockYFraction, 0.0001f)

        val rawAfterRead = corruptDataStore.data.first()
        assertEquals("center", rawAfterRead[UserPreferencesRepository.OVERLAY_DOCK_SIDE])
        assertTrue(rawAfterRead[UserPreferencesRepository.OVERLAY_DOCK_Y_FRACTION]!!.isNaN())

        // 2. Atomic write sanitizes side and clamps/guards yFraction
        val repo = UserPreferencesRepository(FakePreferencesDataStore())
        val defaultSnap = repo.readSnapshot()
        assertEquals(AppConstants.OVERLAY_DOCK_RIGHT, defaultSnap.overlayDockSide)
        assertEquals(0.62f, defaultSnap.overlayDockYFraction, 0.0001f)

        repo.updateOverlayDock(AppConstants.OVERLAY_DOCK_LEFT, 0.25f)
        val updated = repo.readSnapshot()
        assertEquals(AppConstants.OVERLAY_DOCK_LEFT, updated.overlayDockSide)
        assertEquals(0.25f, updated.overlayDockYFraction, 0.0001f)

        repo.updateOverlayDock("unknown", Float.POSITIVE_INFINITY)
        val sanitizedInf = repo.readSnapshot()
        assertEquals(AppConstants.OVERLAY_DOCK_RIGHT, sanitizedInf.overlayDockSide)
        assertEquals(0.62f, sanitizedInf.overlayDockYFraction, 0.0001f)

        repo.updateOverlayDock(AppConstants.OVERLAY_DOCK_LEFT, 1.75f)
        assertEquals(1.0f, repo.readSnapshot().overlayDockYFraction, 0.0001f)
    }

    @Test
    fun liveCapsuleEnabledDefaultsToTrueOnLegacyUpgradeAndRoundTrips() = runTest {
        val repo = UserPreferencesRepository(FakePreferencesDataStore())
        assertTrue(repo.readSnapshot().liveCapsuleEnabled)
        assertTrue(repo.liveCapsuleEnabledFlow.first())

        repo.updateLiveCapsuleEnabled(false)
        assertFalse(repo.readSnapshot().liveCapsuleEnabled)
        assertFalse(repo.liveCapsuleEnabledFlow.first())

        repo.updateLiveCapsuleEnabled(true)
        assertTrue(repo.readSnapshot().liveCapsuleEnabled)
    }
}
