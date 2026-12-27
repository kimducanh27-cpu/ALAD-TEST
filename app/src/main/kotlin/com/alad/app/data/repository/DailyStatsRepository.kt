package com.alad.app.data.repository

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.alad.app.core.model.DailyUsageStats
import com.alad.app.core.usage.UsageCalculator
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

val Context.dailyStatsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "alad_daily_stats",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

interface DailyStatsStore {
    suspend fun read(): DailyUsageStats?
    suspend fun write(stats: DailyUsageStats)
}

class DataStoreDailyStatsStore internal constructor(
    private val store: DataStore<Preferences>
) : DailyStatsStore {
    constructor(context: Context) : this(context.dailyStatsDataStore)

    companion object {
        val USAGE_DATE_KEY = stringPreferencesKey("usage_date_key")
        val TODAY_TRANSLATION_SECONDS = longPreferencesKey("today_translation_seconds")
        val TODAY_SESSION_COUNT = intPreferencesKey("today_session_count")
        val TODAY_PROMPT_TOKENS = longPreferencesKey("today_prompt_tokens")
        val TODAY_RESPONSE_TOKENS = longPreferencesKey("today_response_tokens")
        val TODAY_API_USAGE_SEEN = booleanPreferencesKey("today_api_usage_seen")
        val LAST_QUOTA_HIT_EPOCH_MS = longPreferencesKey("last_quota_hit_epoch_ms")
    }

    private fun fromPrefs(prefs: Preferences): DailyUsageStats? {
        val dateKey = prefs[USAGE_DATE_KEY] ?: return null
        val quotaRaw = prefs[LAST_QUOTA_HIT_EPOCH_MS]
        return DailyUsageStats(
            usageDateKey = dateKey,
            todaySeconds = UsageCalculator.clampLong(prefs[TODAY_TRANSLATION_SECONDS] ?: 0L, UsageCalculator.MAX_TODAY_SECONDS),
            todaySessions = UsageCalculator.clampInt(prefs[TODAY_SESSION_COUNT] ?: 0, UsageCalculator.MAX_TODAY_SESSIONS),
            todayPromptTokens = UsageCalculator.clampLong(prefs[TODAY_PROMPT_TOKENS] ?: 0L, UsageCalculator.MAX_TODAY_TOKENS),
            todayResponseTokens = UsageCalculator.clampLong(prefs[TODAY_RESPONSE_TOKENS] ?: 0L, UsageCalculator.MAX_TODAY_TOKENS),
            todayApiUsageSeen = prefs[TODAY_API_USAGE_SEEN] ?: false,
            lastQuotaHitEpochMs = quotaRaw?.takeIf { it > 0L }
        )
    }

    override suspend fun read(): DailyUsageStats? {
        return store.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .map { fromPrefs(it) }
            .first()
    }

    override suspend fun write(stats: DailyUsageStats) {
        store.edit { prefs ->
            prefs[USAGE_DATE_KEY] = stats.usageDateKey
            prefs[TODAY_TRANSLATION_SECONDS] = UsageCalculator.clampLong(stats.todaySeconds, UsageCalculator.MAX_TODAY_SECONDS)
            prefs[TODAY_SESSION_COUNT] = UsageCalculator.clampInt(stats.todaySessions, UsageCalculator.MAX_TODAY_SESSIONS)
            prefs[TODAY_PROMPT_TOKENS] = UsageCalculator.clampLong(stats.todayPromptTokens, UsageCalculator.MAX_TODAY_TOKENS)
            prefs[TODAY_RESPONSE_TOKENS] = UsageCalculator.clampLong(stats.todayResponseTokens, UsageCalculator.MAX_TODAY_TOKENS)
            prefs[TODAY_API_USAGE_SEEN] = stats.todayApiUsageSeen
            val quota = stats.lastQuotaHitEpochMs
            if (quota != null && quota > 0L) {
                prefs[LAST_QUOTA_HIT_EPOCH_MS] = quota
            } else {
                prefs.remove(LAST_QUOTA_HIT_EPOCH_MS)
            }
        }
    }
}

class DailyStatsManager(
    private val store: DailyStatsStore,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private val monoClockMs: () -> Long = {
        val elapsed = runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L)
        if (elapsed > 0L) elapsed else System.nanoTime() / 1_000_000L
    },
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val onDayRolledOver: () -> Unit = {},
    private val onStatsUpdated: (DailyUsageStats) -> Unit = {}
) {
    private val statsMutex = Mutex()
    private val clockLock = Any()
    private val pendingPromptTokens = AtomicLong(0L)
    private val pendingResponseTokens = AtomicLong(0L)
    private val pendingApiUsageSeen = AtomicBoolean(false)

    private var readySinceMonoMs: Long? = null
    private var pendingCapturedDeltaMs: Long = 0L
    private var remainderMs: Long = 0L

    private val _stats = MutableStateFlow(
        UsageCalculator.createEmptyDailyStats(UsageCalculator.getLocalDateKey(wallClockMs(), zoneId))
    )
    val stats: StateFlow<DailyUsageStats> = _stats.asStateFlow()

    private fun publish(updated: DailyUsageStats) {
        _stats.value = updated
        onStatsUpdated(updated)
    }

    /**
     * Lock-free token accumulation called directly from OkHttp WebSocket callback thread (Domain 2).
     */
    fun onUsageMetadata(promptDelta: Long, responseDelta: Long) {
        if (promptDelta > 0L) pendingPromptTokens.addAndGet(promptDelta)
        if (responseDelta > 0L) pendingResponseTokens.addAndGet(responseDelta)
        pendingApiUsageSeen.set(true)
    }

    fun onReadyStarted(nowMonoMs: Long = monoClockMs()) {
        synchronized(clockLock) {
            if (readySinceMonoMs == null) {
                readySinceMonoMs = nowMonoMs
            }
        }
    }

    /**
     * Synchronously captures active elapsed delta and clears readySinceMonoMs before
     * launching an asynchronous onDestroy persistence flush, preventing a subsequent
     * session's timer from being overwritten.
     */
    fun pauseClockSync(nowMonoMs: Long = monoClockMs()) {
        synchronized(clockLock) {
            val start = readySinceMonoMs
            if (start != null) {
                pendingCapturedDeltaMs += (nowMonoMs - start).coerceAtLeast(0L)
                readySinceMonoMs = null
            }
        }
    }

    suspend fun ensureCurrentDay(): DailyUsageStats {
        val hasActiveOrCapturedClock = synchronized(clockLock) {
            readySinceMonoMs != null || pendingCapturedDeltaMs > 0L
        }
        if (hasActiveOrCapturedClock) {
            // Preserve exact cross-midnight proportional split if a session is actively running
            return checkpoint(pauseClock = false)
        }
        return statsMutex.withLock {
            val nowWall = wallClockMs()
            val todayKey = UsageCalculator.getLocalDateKey(nowWall, zoneId)
            val stored = store.read()
            val rolled = if (stored == null) {
                UsageCalculator.createEmptyDailyStats(todayKey)
            } else {
                UsageCalculator.applyDateRollover(stored, todayKey)
            }
            val didRollOver = stored != null && stored.usageDateKey != todayKey
            if (stored == null || didRollOver || rolled != stored) {
                store.write(rolled)
            }
            publish(rolled)
            if (didRollOver) {
                synchronized(clockLock) { remainderMs = 0L }
                onDayRolledOver()
            }
            rolled
        }
    }

    suspend fun recordFirstReady(): DailyUsageStats = statsMutex.withLock {
        val nowWall = wallClockMs()
        val todayKey = UsageCalculator.getLocalDateKey(nowWall, zoneId)
        val current = loadCurrentLocked(todayKey)
        val updated = UsageCalculator.applySetupCompleteToStats(
            stats = current.first,
            todayDateKey = todayKey,
            isFirstReadyInSession = true
        )
        store.write(updated)
        publish(updated)
        if (current.second) onDayRolledOver()
        updated
    }

    suspend fun recordQuota429(nowEpochMs: Long = wallClockMs()): DailyUsageStats = statsMutex.withLock {
        val todayKey = UsageCalculator.getLocalDateKey(nowEpochMs, zoneId)
        val current = loadCurrentLocked(todayKey)
        val updated = UsageCalculator.applyQuota429ToStats(
            stats = current.first,
            todayDateKey = todayKey,
            nowEpochMs = nowEpochMs
        )
        store.write(updated)
        publish(updated)
        if (current.second) onDayRolledOver()
        updated
    }

    /**
     * Serialized 60s checkpoint or pause/stop flush under statsMutex.
     * Drains lock-free AtomicLong tokens and persists monotonic elapsed seconds with cross-midnight split.
     */
    suspend fun checkpoint(pauseClock: Boolean = false): DailyUsageStats = statsMutex.withLock {
        val nowWall = wallClockMs()
        val nowMono = monoClockMs()
        val todayKey = UsageCalculator.getLocalDateKey(nowWall, zoneId)

        val stored = store.read() ?: _stats.value
        val (monoDelta, currentRemainder) = synchronized(clockLock) {
            val activeStart = readySinceMonoMs
            val activeDelta = if (activeStart != null) (nowMono - activeStart).coerceAtLeast(0L) else 0L
            val totalDelta = pendingCapturedDeltaMs + activeDelta
            pendingCapturedDeltaMs = 0L
            if (activeStart != null) {
                readySinceMonoMs = if (pauseClock) null else nowMono
            }
            totalDelta to remainderMs
        }

        val cp = UsageCalculator.applyDurationCheckpoint(
            stats = stored,
            nowWallMs = nowWall,
            monoDeltaMs = monoDelta,
            remainderMs = currentRemainder,
            zoneId = zoneId
        )

        synchronized(clockLock) {
            remainderMs = cp.remainderMs
        }

        val drainedPrompt = pendingPromptTokens.getAndSet(0L)
        val drainedResponse = pendingResponseTokens.getAndSet(0L)
        val drainedSeen = pendingApiUsageSeen.getAndSet(false)

        val finalStats = UsageCalculator.applyTokenDelta(
            stats = cp.stats,
            todayDateKey = todayKey,
            promptDelta = drainedPrompt,
            responseDelta = drainedResponse,
            apiUsageSeen = drainedSeen
        )

        store.write(finalStats)
        publish(finalStats)
        if (cp.rolledOver) {
            onDayRolledOver()
        }
        finalStats
    }

    /**
     * Live display helper for TodaySummarySheet: persistedSeconds + live uncheckpointed delta.
     */
    fun getLiveSnapshot(
        nowWallMs: Long = wallClockMs(),
        nowMonoMs: Long = monoClockMs()
    ): DailyUsageStats {
        val base = _stats.value
        val (monoDelta, currentRemainder) = synchronized(clockLock) {
            val activeStart = readySinceMonoMs
            val activeDelta = if (activeStart != null) (nowMonoMs - activeStart).coerceAtLeast(0L) else 0L
            (pendingCapturedDeltaMs + activeDelta) to remainderMs
        }

        val cp = UsageCalculator.applyDurationCheckpoint(
            stats = base,
            nowWallMs = nowWallMs,
            monoDeltaMs = monoDelta,
            remainderMs = currentRemainder,
            zoneId = zoneId
        )
        val todayKey = UsageCalculator.getLocalDateKey(nowWallMs, zoneId)
        val livePrompt = pendingPromptTokens.get()
        val liveResponse = pendingResponseTokens.get()
        val liveSeen = pendingApiUsageSeen.get()
        return UsageCalculator.applyTokenDelta(
            stats = cp.stats,
            todayDateKey = todayKey,
            promptDelta = livePrompt,
            responseDelta = liveResponse,
            apiUsageSeen = liveSeen
        )
    }

    private suspend fun loadCurrentLocked(todayKey: String): Pair<DailyUsageStats, Boolean> {
        val stored = store.read()
        val rolledOver = stored != null && stored.usageDateKey != todayKey
        val base = if (stored == null) {
            UsageCalculator.createEmptyDailyStats(todayKey)
        } else {
            UsageCalculator.applyDateRollover(stored, todayKey)
        }
        return base to rolledOver
    }
}

/**
 * Process-singleton DailyStatsRepository with dedicated IO scope so final flushes on
 * Service.onDestroy() never block Main or get cancelled by serviceScope teardown.
 */
object DailyStatsRepository {
    private const val TAG = "DailyStatsRepository"

    private val exceptionHandler = CoroutineExceptionHandler { _, t ->
        Log.e(TAG, "Unhandled error in DailyStatsRepository", t)
    }

    private val repoScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + exceptionHandler)
    private val initLock = Any()

    @Volatile private var manager: DailyStatsManager? = null

    private val _stats = MutableStateFlow(
        UsageCalculator.createEmptyDailyStats(UsageCalculator.getLocalDateKey(System.currentTimeMillis()))
    )
    val stats: StateFlow<DailyUsageStats> = _stats.asStateFlow()

    fun init(context: Context) {
        synchronized(initLock) {
            if (manager != null) return
            val appCtx = context.applicationContext
            val created = DailyStatsManager(
                store = DataStoreDailyStatsStore(appCtx),
                onDayRolledOver = { DubbingSessionRepository.clearError() },
                onStatsUpdated = { updated -> _stats.value = updated }
            )
            manager = created
            repoScope.launch {
                created.ensureCurrentDay()
            }
        }
    }

    fun onUsageMetadata(promptDelta: Long, responseDelta: Long) {
        manager?.onUsageMetadata(promptDelta, responseDelta)
    }

    fun onReadyStarted() {
        manager?.onReadyStarted()
    }

    suspend fun ensureCurrentDay(): DailyUsageStats {
        val m = manager ?: return _stats.value
        return m.ensureCurrentDay()
    }

    fun refreshCurrentDayAsync() {
        repoScope.launch {
            manager?.ensureCurrentDay()
        }
    }

    suspend fun recordFirstReady(): DailyUsageStats {
        val m = manager ?: return _stats.value
        return m.recordFirstReady()
    }

    suspend fun recordQuota429(nowEpochMs: Long = System.currentTimeMillis()): DailyUsageStats {
        val m = manager ?: return _stats.value
        return m.recordQuota429(nowEpochMs)
    }

    suspend fun checkpoint(pauseClock: Boolean = false): DailyUsageStats {
        val m = manager ?: return _stats.value
        return m.checkpoint(pauseClock = pauseClock)
    }

    /**
     * Non-blocking flush for Service.onDestroy() on Main thread:
     * captures elapsed delta and pauses clock synchronously before dispatching IO write.
     */
    fun flushOnStopAsync() {
        val m = manager ?: return
        m.pauseClockSync()
        repoScope.launch {
            m.checkpoint(pauseClock = false)
        }
    }

    fun getLiveSnapshot(): DailyUsageStats {
        return manager?.getLiveSnapshot() ?: _stats.value
    }
}
