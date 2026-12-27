package com.alad.app.core.service

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import com.alad.app.core.config.AppConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Clean-room adapter for Xiaomi HyperOS Focus notifications (best-effort on older HyperOS ROMs).
 * Queries capability on Dispatchers.IO with a 60s monotonic TTL cache and builds bounded <= 3072B
 * UTF-8 JSON payloads without ever leaking subtitle content.
 */
object HyperOsFocusAdapter {
    private const val FOCUS_PROVIDER_URI = "content://miui.statusbar.notification.public"
    private const val FOCUS_METHOD_CAN_SHOW = "canShowFocus"
    private const val FOCUS_SETTING_PROTOCOL = "notification_focus_protocol"
    private const val BUSINESS_ID = "alad_live"

    private val cacheLock = Any()
    private var cachedResult: Boolean? = null
    private var cachedAtMs: Long = Long.MIN_VALUE

    fun invalidateFocusCache() {
        synchronized(cacheLock) {
            cachedResult = null
            cachedAtMs = Long.MIN_VALUE
        }
    }

    /**
     * Pure TTL cache check (60s monotonic TTL, caches false on Throwable) for JVM unit testing.
     */
    internal fun checkCanShowFocusWithCache(
        nowMs: Long,
        ttlMs: Long = AppConstants.HYPEROS_FOCUS_CHECK_TTL_MS,
        query: () -> Boolean
    ): Boolean {
        synchronized(cacheLock) {
            val existing = cachedResult
            if (existing != null && cachedAtMs != Long.MIN_VALUE && (nowMs - cachedAtMs) in 0 until ttlMs) {
                return existing
            }
        }
        val fresh = try {
            query()
        } catch (_: Throwable) {
            false
        }
        synchronized(cacheLock) {
            cachedResult = fresh
            cachedAtMs = nowMs
        }
        return fresh
    }

    suspend fun canShowFocus(context: Context): Boolean = withContext(Dispatchers.IO) {
        checkCanShowFocusWithCache(nowMs = SystemClock.elapsedRealtime()) {
            val protocol = Settings.System.getInt(context.contentResolver, FOCUS_SETTING_PROTOCOL, 0)
            if (protocol < 1) {
                false
            } else {
                val args = Bundle().apply { putString("package", context.packageName) }
                val response = context.contentResolver.call(
                    Uri.parse(FOCUS_PROVIDER_URI),
                    FOCUS_METHOD_CAN_SHOW,
                    null,
                    args
                )
                response?.getBoolean(FOCUS_METHOD_CAN_SHOW, false) == true
            }
        }
    }

    /**
     * Truncates island label to <= maxChars (default 6) safely on word boundary when possible.
     */
    fun truncateIslandLabel(
        raw: String,
        maxChars: Int = AppConstants.LIVE_CAPSULE_ISLAND_CHARS
    ): String {
        val trimmed = raw.trim()
        if (trimmed.length <= maxChars) return trimmed
        val sliced = trimmed.take(maxChars)
        val lastSpace = sliced.lastIndexOf(' ')
        return if (lastSpace >= 2) sliced.substring(0, lastSpace).trim() else sliced.trim()
    }

    /**
     * Builds the HyperOS `miui.focus.param` JSON payload (`{"param_v2": ...}`) strictly <= 3072 UTF-8 bytes.
     * Omits `actions` when [isLocked] is true and never includes subtitle text.
     */
    fun buildFocusParamJson(
        appTitle: String,
        statusText: String,
        islandLabel: String,
        isLocked: Boolean,
        protocolVersion: Int = 1
    ): String {
        val safeProtocol = protocolVersion.coerceIn(1, 3)
        val safeIsland = truncateIslandLabel(islandLabel, AppConstants.LIVE_CAPSULE_ISLAND_CHARS)
        var title = appTitle.trim().ifEmpty { "ALAD" }
        var content = statusText.trim().ifEmpty { safeIsland }

        fun serialize(t: String, c: String): String {
            val baseInfo = JSONObject()
                .put("type", 1)
                .put("title", t)
                .put("content", c)

            val paramIsland = JSONObject()
                .put("islandProperty", 1)
                .put("bigIslandArea", JSONObject().put("textInfo", JSONObject().put("title", safeIsland)))
                .put("smallIslandArea", JSONObject().put("picInfo", JSONObject().put("pic", AppConstants.EXTRA_MIUI_FOCUS_PIC_ICON)))

            val paramV2 = JSONObject()
                .put("protocol", safeProtocol)
                .put("business", BUSINESS_ID)
                .put("updatable", true)
                .put("enableFloat", false)
                .put("baseInfo", baseInfo)
                .put("param_island", paramIsland)

            if (!isLocked) {
                val actionsArray = JSONArray()
                    .put(JSONObject().put("type", 2).put("action", AppConstants.EXTRA_MIUI_FOCUS_ACTION_0))
                    .put(JSONObject().put("type", 2).put("action", AppConstants.EXTRA_MIUI_FOCUS_ACTION_1))
                paramV2.put("actions", actionsArray)
            }

            return JSONObject().put("param_v2", paramV2).toString()
        }

        var json = serialize(title, content)
        while (json.toByteArray(Charsets.UTF_8).size > AppConstants.HYPEROS_PARAM_MAX_BYTES && (content.length > 8 || title.length > 8)) {
            if (content.length > 8) {
                content = content.take((content.length * 3) / 4)
            } else {
                title = title.take((title.length * 3) / 4)
            }
            json = serialize(title, content)
        }
        return json
    }

    /**
     * Attaches the 3 HyperOS focus extras (`param`, `pics`, and `actions` when unlocked).
     */
    fun applyHyperOsExtras(
        extras: Bundle,
        paramJson: String,
        icon: Icon?,
        actions: List<Notification.Action>,
        isLocked: Boolean
    ) {
        extras.putString(AppConstants.EXTRA_MIUI_FOCUS_PARAM, paramJson)

        if (icon != null) {
            val picsBundle = Bundle().apply {
                putParcelable(AppConstants.EXTRA_MIUI_FOCUS_PIC_ICON, icon)
            }
            extras.putBundle(AppConstants.EXTRA_MIUI_FOCUS_PICS, picsBundle)
        }

        if (!isLocked && actions.isNotEmpty()) {
            val actionsBundle = Bundle().apply {
                actions.getOrNull(0)?.let { putParcelable(AppConstants.EXTRA_MIUI_FOCUS_ACTION_0, it) }
                actions.getOrNull(1)?.let { putParcelable(AppConstants.EXTRA_MIUI_FOCUS_ACTION_1, it) }
            }
            extras.putBundle(AppConstants.EXTRA_MIUI_FOCUS_ACTIONS, actionsBundle)
        } else {
            extras.remove(AppConstants.EXTRA_MIUI_FOCUS_ACTIONS)
        }
    }
}
