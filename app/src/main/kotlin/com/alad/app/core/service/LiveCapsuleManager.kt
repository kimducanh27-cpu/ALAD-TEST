package com.alad.app.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import com.alad.app.R
import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.coroutineContext

data class CapsuleState(
    val connectionState: ConnectionState,
    val isMuted: Boolean,
    val liveCapsuleEnabled: Boolean,
    val isLocked: Boolean,
    val appLocale: String,
    val sessionStartTimeMs: Long,
    val sessionGeneration: Long,
    val canPromoteAndroid16: Boolean = false,
    val canShowHyperOsFocus: Boolean = false
) {
    fun toRenderKey(): CapsuleRenderKey = CapsuleRenderKey(
        connectionState = connectionState,
        isMuted = isMuted,
        liveCapsuleEnabled = liveCapsuleEnabled,
        isLocked = isLocked,
        appLocale = appLocale,
        canPromoteAndroid16 = canPromoteAndroid16,
        canShowHyperOsFocus = canShowHyperOsFocus
    )
}

data class CapsuleRenderKey(
    val connectionState: ConnectionState,
    val isMuted: Boolean,
    val liveCapsuleEnabled: Boolean,
    val isLocked: Boolean,
    val appLocale: String,
    val canPromoteAndroid16: Boolean,
    val canShowHyperOsFocus: Boolean
)

/**
 * Pure coroutine/Mutex coalescer enforcing leading + trailing 600ms throttle,
 * immediate bypass for user actions, CapsuleRenderKey deduplication, and
 * sessionGeneration zombie-notification protection.
 */
class LiveCapsuleCoalescer(
    private val scope: CoroutineScope,
    private val minGapMs: Long = AppConstants.LIVE_CAPSULE_MIN_GAP_MS,
    private val nowMs: () -> Long,
    private val isGenerationValid: (Long) -> Boolean,
    private val onDispatch: suspend (CapsuleState) -> Unit
) {
    private val mutex = Mutex()
    private var lastDispatchAtMs: Long = -1L
    private var lastDispatchedKey: CapsuleRenderKey? = null
    private var pendingState: CapsuleState? = null
    private var trailingJob: Job? = null

    suspend fun update(state: CapsuleState, immediate: Boolean = false) {
        mutex.withLock {
            if (!isGenerationValid(state.sessionGeneration)) return

            val key = state.toRenderKey()
            if (!immediate && key == lastDispatchedKey && trailingJob == null) {
                return
            }

            if (immediate) {
                trailingJob?.cancel()
                trailingJob = null
                pendingState = null
                if (key == lastDispatchedKey) return
                dispatchLocked(state)
                return
            }

            val now = nowMs()
            val elapsed = if (lastDispatchAtMs < 0L) minGapMs else (now - lastDispatchAtMs)
            if (elapsed >= minGapMs) {
                trailingJob?.cancel()
                trailingJob = null
                pendingState = null
                dispatchLocked(state)
            } else {
                pendingState = state
                if (trailingJob == null) {
                    val waitMs = (minGapMs - elapsed).coerceAtLeast(1L)
                    trailingJob = scope.launch {
                        delay(waitMs)
                        mutex.withLock {
                            coroutineContext.ensureActive()
                            trailingJob = null
                            val latest = pendingState
                            pendingState = null
                            if (latest != null &&
                                isGenerationValid(latest.sessionGeneration) &&
                                latest.toRenderKey() != lastDispatchedKey
                            ) {
                                dispatchLocked(latest)
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun cancelPending() {
        mutex.withLock {
            trailingJob?.cancel()
            trailingJob = null
            pendingState = null
            lastDispatchedKey = null
            lastDispatchAtMs = -1L
        }
    }

    private suspend fun dispatchLocked(state: CapsuleState) {
        if (!isGenerationValid(state.sessionGeneration)) return
        lastDispatchedKey = state.toRenderKey()
        lastDispatchAtMs = nowMs()
        onDispatch(state)
    }
}

object LiveCapsuleManager {
    const val REQUEST_CODE_CONTENT = 0
    const val REQUEST_CODE_STOP = 1
    const val REQUEST_CODE_TOGGLE_MUTE = 2

    fun shortCriticalTextFor(connectionState: ConnectionState, isMuted: Boolean): String {
        val raw = when {
            isMuted -> "MUTE"
            connectionState == ConnectionState.READY -> "LIVE"
            else -> "..."
        }
        return raw.take(AppConstants.LIVE_CAPSULE_ISLAND_CHARS)
    }

    fun resolveChannelId(state: CapsuleState): String {
        return if (state.liveCapsuleEnabled && (state.canPromoteAndroid16 || state.canShowHyperOsFocus)) {
            AppConstants.CHANNEL_ID_LIVE_CAPSULE
        } else {
            AppConstants.CHANNEL_ID_DUBBING
        }
    }

    fun canPostPromotedNotifications(
        notificationManager: NotificationManager,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        if (sdkInt < 36) return false
        return runCatching {
            val method = notificationManager.javaClass.getMethod("canPostPromotedNotifications")
            (method.invoke(notificationManager) as? Boolean) == true
        }.getOrDefault(false)
    }

    fun ensureNotificationChannels(ctx: Context, notificationManager: NotificationManager) {
        val standardChannel = NotificationChannel(
            AppConstants.CHANNEL_ID_DUBBING,
            ctx.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = ctx.getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }

        val capsuleChannel = NotificationChannel(
            AppConstants.CHANNEL_ID_LIVE_CAPSULE,
            ctx.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = ctx.getString(R.string.notification_channel_desc)
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
        }

        notificationManager.createNotificationChannel(standardChannel)
        notificationManager.createNotificationChannel(capsuleChannel)
    }

    fun buildNotification(
        ctx: Context,
        state: CapsuleState,
        contentIntent: PendingIntent,
        toggleMuteIntent: PendingIntent,
        stopIntent: PendingIntent,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Pair<String, Notification> {
        val channelId = resolveChannelId(state)
        val iconRes = if (state.isMuted) R.drawable.ic_stat_live_capsule_muted else R.drawable.ic_stat_live_capsule
        val shortText = shortCriticalTextFor(state.connectionState, state.isMuted)

        val statusTextRes = when (state.connectionState) {
            ConnectionState.READY -> R.string.notification_text_ready
            ConnectionState.RECONNECTING -> R.string.notification_text_reconnecting
            else -> R.string.notification_text_connecting
        }
        val title = ctx.getString(R.string.notification_title).ifBlank { "ALAD" }
        val statusText = ctx.getString(statusTextRes)
        val muteLabel = if (state.isMuted) {
            ctx.getString(R.string.cd_unmute_dubbing)
        } else {
            ctx.getString(R.string.cd_mute_dubbing)
        }
        val stopLabel = ctx.getString(R.string.notification_action_disconnect)

        val muteAction = Notification.Action.Builder(
            Icon.createWithResource(ctx, iconRes),
            muteLabel,
            toggleMuteIntent
        ).build()
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(ctx, android.R.drawable.ic_menu_close_clear_cancel),
            stopLabel,
            stopIntent
        ).build()

        // Minimal public version on lockscreen — never leaks subtitle content
        val publicVersion = Notification.Builder(ctx, channelId)
            .setContentTitle(title)
            .setContentText(shortText)
            .setSmallIcon(iconRes)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

        val extras = Bundle()
        val builder = Notification.Builder(ctx, channelId)
            .setContentTitle(title)
            .setContentText(statusText)
            .setSmallIcon(iconRes)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setWhen(state.sessionStartTimeMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .addAction(muteAction)
            .addAction(stopAction)

        if (state.liveCapsuleEnabled && state.canPromoteAndroid16 && sdkInt >= 36) {
            extras.putBoolean(AppConstants.EXTRA_REQUEST_PROMOTED_ONGOING, true)
            runCatching {
                val method = builder.javaClass.getMethod("setShortCriticalText", CharSequence::class.java)
                method.invoke(builder, shortText)
            }
        } else if (state.liveCapsuleEnabled && state.canShowHyperOsFocus) {
            val paramJson = HyperOsFocusAdapter.buildFocusParamJson(
                appTitle = title,
                statusText = statusText,
                islandLabel = shortText,
                isLocked = state.isLocked
            )
            HyperOsFocusAdapter.applyHyperOsExtras(
                extras = extras,
                paramJson = paramJson,
                icon = Icon.createWithResource(ctx, iconRes),
                actions = listOf(muteAction, stopAction),
                isLocked = state.isLocked
            )
        }

        builder.addExtras(extras)
        return channelId to builder.build()
    }
}
