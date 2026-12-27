package com.alad.app.core.diagnostics

import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.DiagnosticEvent
import com.alad.app.core.model.ErrorCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class DiagnosticRingBufferTest {

    @Test
    fun h3_01_localizedFeedbackEmailSpecAndBlankEmailFallback() {
        val viSpec = DiagnosticRingBuffer.buildFeedbackEmailSpec(
            supportEmail = AppConstants.SUPPORT_EMAIL,
            appVersion = "1.3.0",
            isVietnamese = true
        )
        assertEquals("[ALAD Góp ý] v1.3.0", viSpec.subject)
        assertTrue(viSpec.body.contains("góp ý"))
        assertTrue(viSpec.canLaunchMailClient)
        assertTrue(viSpec.copyFallbackText.contains(AppConstants.SUPPORT_EMAIL))

        val enSpec = DiagnosticRingBuffer.buildFeedbackEmailSpec(
            supportEmail = "  ",
            appVersion = "1.3.0",
            isVietnamese = false
        )
        assertEquals("[ALAD Feedback] v1.3.0", enSpec.subject)
        assertTrue(enSpec.body.contains("feedback"))
        assertFalse("Blank SUPPORT_EMAIL must fall back to Copy-only", enSpec.canLaunchMailClient)
        assertFalse(enSpec.copyFallbackText.startsWith("To:"))
    }

    @Test
    fun h4_01_redactSecretsScrubsAllEightPatternsAndPreservesTrailingPunctuation() {
        val activeKey = "CustomKey+XYZ/1"
        val encodedActiveKey = AppConstants.encodeRfc3986(activeKey)
        val samples = listOf(
            "wss://host?key=AIzaSySecret12345",
            """err("AQ.FakeSecret999");""",
            "url=AQ%2EFakeEnc888)",
            "Authorization: Bearer ya29.SecretTok;",
            """{"newHandle":"hdl-secret-1"}""",
            "failed($activeKey);",
            "encoded=$encodedActiveKey&ok=1",
            "x-goog-api-key: SecretHeaderVal; access_token=tok_abc api_key=raw_secret_9"
        )

        val rb = DiagnosticRingBuffer()
        samples.forEachIndexed { idx, msg ->
            rb.append(
                DiagnosticEvent(
                    epochMs = 1_766_666_000_000L + idx * 1_000L,
                    level = "E",
                    category = ErrorCategory.AUTH.wireName,
                    message = msg
                ),
                activeApiKey = activeKey
            )
        }

        val body = DiagnosticRingBuffer.buildAndroidBugReportBody(
            appVersion = AppConstants.APP_VERSION,
            platform = "android-sdk-34",
            selectedModel = AppConstants.DEFAULT_GEMINI_LIVE_MODEL,
            dubbingMode = "HYBRID",
            targetLang = "vi",
            accountTier = "paid",
            appLocale = "en",
            errorCategory = ErrorCategory.AUTH,
            lastQuotaHitEpochMs = null,
            events = rb.snapshot(),
            activeApiKey = activeKey,
            isVietnamese = false,
            zoneId = ZoneId.of("UTC")
        )

        for (secret in listOf(
            "AIzaSySecret12345",
            "AQ.FakeSecret999",
            "AQ%2EFakeEnc888",
            "ya29.SecretTok",
            "hdl-secret-1",
            activeKey,
            encodedActiveKey,
            "SecretHeaderVal",
            "tok_abc",
            "raw_secret_9"
        )) {
            assertFalse("Secret leaked into report: $secret", body.contains(secret))
        }

        assertEquals("""err("[REDACTED]");""", DiagnosticRingBuffer.redactSecrets("""err("AQ.FakeSecret999");""", activeKey))
        assertEquals("failed([REDACTED]);", DiagnosticRingBuffer.redactSecrets("failed($activeKey);", activeKey))
        assertEquals(
            """{"newHandle":"[REDACTED]"}""",
            DiagnosticRingBuffer.redactSecrets("""{"newHandle":"hdl-secret-1"}""", activeKey)
        )
    }

    @Test
    fun h4_02_capsRingAt20EventsAndroidReportAt10EventsDropsOldestFirstWithin4096Bytes() {
        val rb = DiagnosticRingBuffer()
        for (i in 1..25) {
            rb.append(
                DiagnosticEvent(
                    epochMs = 1_766_666_000_000L + i * 1_000L,
                    level = "E",
                    category = ErrorCategory.QUOTA_429.wireName,
                    message = "EV_$i " + "đ".repeat(220)
                )
            )
        }
        assertEquals(20, rb.size)
        for (ev in rb.snapshot()) {
            assertTrue(ev.message.codePointCount(0, ev.message.length) <= 200)
        }

        val body = DiagnosticRingBuffer.buildAndroidBugReportBody(
            appVersion = AppConstants.APP_VERSION,
            platform = "android-sdk-34",
            selectedModel = AppConstants.DEFAULT_GEMINI_LIVE_MODEL,
            dubbingMode = "HYBRID",
            targetLang = "vi",
            accountTier = "free",
            appLocale = "vi",
            errorCategory = ErrorCategory.QUOTA_429,
            lastQuotaHitEpochMs = 1_766_666_000_000L,
            events = rb.snapshot(),
            isVietnamese = true,
            zoneId = ZoneId.of("UTC")
        )

        val utf8Bytes = body.toByteArray(Charsets.UTF_8).size
        assertTrue("Android report exceeded 4096 bytes: $utf8Bytes", utf8Bytes <= DiagnosticRingBuffer.MAX_ANDROID_REPORT_BYTES)

        val eventLines = body.lines().filter { it.contains(" E 429_QUOTA ") }
        assertTrue("Expected <= 10 event lines, got ${eventLines.size}", eventLines.size <= DiagnosticRingBuffer.ANDROID_REPORT_MAX_EVENTS)
        assertTrue("Newest event EV_25 must be retained when dropping oldest first", body.contains("EV_25 "))
        assertFalse("Oldest evicted event EV_6 must not appear", body.contains("EV_6 "))
    }

    @Test
    fun h4_03_and_h4_04_errorMappingReportFieldsZeroSubtitleLeakAndCopyFallback() {
        assertEquals(ErrorCategory.QUOTA_429, DiagnosticRingBuffer.mapErrorCategory(httpCode = 429))
        assertEquals(ErrorCategory.QUOTA_429, DiagnosticRingBuffer.mapErrorCategory(jsonStatus = "RESOURCE_EXHAUSTED"))
        assertEquals(ErrorCategory.PROTOCOL_1007, DiagnosticRingBuffer.mapErrorCategory(wsCode = 1007))
        assertEquals(ErrorCategory.PROTOCOL_1007, DiagnosticRingBuffer.mapErrorCategory(wsCode = 1008))
        assertEquals(ErrorCategory.PROTOCOL_1007, DiagnosticRingBuffer.mapErrorCategory(httpCode = 404))
        assertEquals(ErrorCategory.PROTOCOL_1007, DiagnosticRingBuffer.mapErrorCategory(httpCode = 400))
        assertEquals(ErrorCategory.AUTH, DiagnosticRingBuffer.mapErrorCategory(httpCode = 401))
        assertEquals(ErrorCategory.AUTH, DiagnosticRingBuffer.mapErrorCategory(httpCode = 403))
        assertEquals(ErrorCategory.NETWORK, DiagnosticRingBuffer.mapErrorCategory(isNetworkError = true))
        assertEquals(ErrorCategory.AUDIO, DiagnosticRingBuffer.mapErrorCategory(isAudioError = true))
        assertEquals(ErrorCategory.NONE, DiagnosticRingBuffer.mapErrorCategory())

        // Populate live subtitles in DubbingSessionRepository to prove H4-04 never leaks them
        com.alad.app.data.repository.DubbingSessionRepository.appendSubtitleText(
            "Phiên bản v1.3.0 giá bí mật riêng tư của người dùng.",
            nowMs = 1_000L
        )

        val spec = DiagnosticRingBuffer.buildBugReportEmailSpec(
            supportEmail = AppConstants.SUPPORT_EMAIL,
            appVersion = "1.3.0",
            platform = "android-sdk-34",
            selectedModel = "gemini-4-live-translate",
            dubbingMode = "HYBRID",
            targetLang = "vi",
            accountTier = "free",
            appLocale = "vi",
            errorCategory = ErrorCategory.QUOTA_429,
            lastQuotaHitEpochMs = 1_766_666_000_000L,
            events = listOf(DiagnosticEvent(1_766_666_000_000L, "E", "429_QUOTA", "RESOURCE_EXHAUSTED")),
            isVietnamese = true,
            zoneId = ZoneId.of("UTC")
        )

        assertEquals("[ALAD Báo lỗi] v1.3.0 (429_QUOTA)", spec.subject)
        for (field in listOf(
            "ver=1.3.0",
            "platform=android-sdk-34",
            "model=gemini-4-live-translate",
            "mode=HYBRID",
            "lang=vi",
            "tier=free",
            "ui=vi",
            "err=429_QUOTA",
            "quotaAt=1766666000000"
        )) {
            assertTrue("Missing diagnostic field $field", spec.body.contains(field))
        }

        // H4-04: 0 live subtitle words in bug report or clipboard fallback
        assertFalse(spec.body.contains("bí mật riêng tư"))
        assertFalse(spec.copyFallbackText.contains("bí mật riêng tư"))

        // H4-03: Copy fallback contains support email, subject, and redacted diagnostics
        assertTrue(spec.copyFallbackText.contains(AppConstants.SUPPORT_EMAIL))
        assertTrue(spec.copyFallbackText.contains(spec.subject))
        assertTrue(spec.copyFallbackText.contains("err=429_QUOTA"))
    }
}
