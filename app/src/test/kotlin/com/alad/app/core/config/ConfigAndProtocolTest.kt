package com.alad.app.core.config

import com.alad.app.core.network.GeminiProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory

class ConfigAndProtocolTest {

    @Test
    fun h1_01_and_e2_defaultModelAndExactSetupPayload() {
        assertEquals("gemini-4-live-translate", AppConstants.resolveGeminiLiveModel(null))
        val root = GeminiProtocol.buildSetupPayload(
            activeSessionModel = AppConstants.DEFAULT_GEMINI_LIVE_MODEL,
            voicePersona = "Puck",
            targetLang = "vi",
            targetDialect = ""
        )
        val setup = root.getJSONObject("setup")
        assertEquals("models/gemini-4-live-translate", setup.getString("model"))

        val gen = setup.getJSONObject("generationConfig")
        assertEquals(1, gen.getJSONArray("responseModalities").length())
        assertEquals("AUDIO", gen.getJSONArray("responseModalities").getString(0))
        assertEquals(
            "Puck",
            gen.getJSONObject("speechConfig")
                .getJSONObject("voiceConfig")
                .getJSONObject("prebuiltVoiceConfig")
                .getString("voiceName")
        )

        val trans = gen.getJSONObject("translationConfig")
        assertEquals("vi", trans.getString("targetLanguageCode"))
        assertFalse("E2 requires echoTargetLanguage = false", trans.getBoolean("echoTargetLanguage"))

        assertTrue(setup.has("inputAudioTranscription"))
        assertTrue(setup.has("outputAudioTranscription"))
        assertTrue(setup.getJSONObject("sessionResumption").isNull("handle"))
        assertFalse("systemInstruction must be omitted when dialect is empty", setup.has("systemInstruction"))
        assertFalse("thinkingConfig must never be sent", gen.has("thinkingConfig"))
    }

    @Test
    fun h1_01_includesSystemInstructionWhenDialectProvided() {
        val root = GeminiProtocol.buildSetupPayload(
            activeSessionModel = AppConstants.MODEL_GEMINI_3_5_LIVE_TRANSLATE_PREVIEW,
            voicePersona = "Aoede",
            targetLang = "es",
            targetDialect = "es-MX"
        )
        val setup = root.getJSONObject("setup")
        assertEquals("models/gemini-3.5-live-translate-preview", setup.getString("model"))
        assertTrue(setup.has("systemInstruction"))
        val text = setup.getJSONObject("systemInstruction")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertTrue(text.contains("Mexican Spanish"))
    }

    @Test
    fun h1_04_retiredAndInvalidModelAndCorruptedSettingFallbacks() {
        assertEquals("gemini-4-live-translate", AppConstants.resolveGeminiLiveModel("gemini-2.0-flash-live-001"))
        assertEquals("gemini-4-live-translate", AppConstants.resolveGeminiLiveModel("gemini-4-live"))
        assertEquals("gemini-4-live-translate", AppConstants.resolveGeminiLiveModel(""))
        assertEquals(
            "gemini-3.5-live-translate-preview",
            AppConstants.resolveGeminiLiveModel("gemini-3.5-live-translate-preview")
        )

        assertEquals(AppConstants.THEME_DARK, AppConstants.resolveThemeMode("neon"))
        assertEquals(AppConstants.THEME_DARK, AppConstants.resolveThemeMode(null))
        assertEquals(AppConstants.THEME_LIGHT, AppConstants.resolveThemeMode("light"))

        assertEquals(AppConstants.TIER_FREE, AppConstants.resolveAccountTier("enterprise"))
        assertEquals(AppConstants.TIER_FREE, AppConstants.resolveAccountTier(null))
        assertEquals(AppConstants.TIER_PAID, AppConstants.resolveAccountTier("paid"))

        assertEquals(AppConstants.DEFAULT_TARGET_LANG, AppConstants.resolveTargetLang(""))
        assertEquals(AppConstants.DEFAULT_TARGET_LANG, AppConstants.resolveTargetLang("   "))
        assertEquals("vi", AppConstants.resolveTargetLang(" vi "))
    }

    @Test
    fun h1_05_apiKeyValidationAndBcp47Normalization() {
        assertTrue(AppConstants.isValidApiKey("AQ.FakeTestKey12345"))
        assertTrue(AppConstants.isValidApiKey("AIzaSyTestKey12345"))
        assertTrue(AppConstants.isVertexExpressKey("AQ.FakeTestKey12345"))
        assertFalse(AppConstants.isVertexExpressKey("AIzaSyTestKey12345"))
        assertFalse(AppConstants.isValidApiKey(""))
        assertFalse(AppConstants.isValidApiKey("   "))
        assertFalse(AppConstants.isValidApiKey("AIza bad space"))
        assertFalse(AppConstants.isValidApiKey("key\nnewline"))

        assertEquals("zh-Hans", AppConstants.normalizeBcp47("zh"))
        assertEquals("he", AppConstants.normalizeBcp47("iw"))
        assertEquals("jv", AppConstants.normalizeBcp47("jw"))
        assertEquals("id", AppConstants.normalizeBcp47("in"))
        assertEquals("yi", AppConstants.normalizeBcp47("ji"))
        assertEquals("pt-BR", AppConstants.normalizeBcp47("pt"))
        assertEquals("pt-PT", AppConstants.normalizeBcp47("pt-PT"))
        assertEquals("es", AppConstants.normalizeBcp47("es-MX"))
        assertEquals("zh-Hant", AppConstants.normalizeBcp47("zh-Hant"))
    }

    @Test
    fun h5_04_corruptedLocaleFallback() {
        assertEquals("system", AppConstants.resolveAppLocale("xx"))
        assertEquals("en", AppConstants.resolveEffectiveLocaleTag("xx", "en-US"))
        assertEquals("vi", AppConstants.resolveEffectiveLocaleTag("xx", "vi-VN"))
        assertEquals("vi", AppConstants.resolveEffectiveLocaleTag("vi", "en-US"))
        assertEquals("en", AppConstants.resolveEffectiveLocaleTag("en", "vi-VN"))
    }

    @Test
    fun h2_01_parsesUsageMetadataIndependentlySnakeCaseNullFallbackErrorAndGoAway() {
        val samplePcm = byteArrayOf(10, 20, 30, 40)
        val b64 = Base64.getEncoder().encodeToString(samplePcm)
        val combinedJson = """
            {
              "serverContent": {
                "outputTranscription": {"text": "Chào bạn,"},
                "inputTranscription": {"text": "Hello,"},
                "modelTurn": {
                  "parts": [
                    {"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": "$b64"}}
                  ]
                }
              },
              "usageMetadata": {
                "promptTokenCount": 25,
                "responseTokenCount": 25
              }
            }
        """.trimIndent()

        val parsed = GeminiProtocol.parseServerMessage(combinedJson)
        assertEquals("Chào bạn,", parsed.outputText)
        assertEquals("Hello,", parsed.inputText)
        assertEquals(1, parsed.audioChunks.size)
        assertArrayEquals(samplePcm, parsed.audioChunks[0])
        assertTrue(parsed.hasUsageMetadata)
        assertEquals(25L, parsed.promptTokensDelta)
        assertEquals(25L, parsed.responseTokensDelta)
        assertFalse(parsed.isSetupComplete)
        assertNull(parsed.errorMessage)

        // Explicit JSON null for responseTokenCount must fall back to candidatesTokenCount
        val nullResponseFallback = """
            {"usageMetadata": {"promptTokenCount": 25, "responseTokenCount": null, "candidatesTokenCount": 30}}
        """.trimIndent()
        val parsedFallback = GeminiProtocol.parseServerMessage(nullResponseFallback)
        assertTrue(parsedFallback.hasUsageMetadata)
        assertEquals(25L, parsedFallback.promptTokensDelta)
        assertEquals(30L, parsedFallback.responseTokensDelta)

        // snake_case fields + setup_complete + go_away + error
        val snakeFrame = GeminiProtocol.parseServerMessage(
            """
            {
              "setup_complete": {},
              "server_content": {
                "output_transcription": {"text": "Xin chào"},
                "input_transcription": {"text": "Hi"}
              },
              "usage_metadata": {"prompt_token_count": 12, "candidates_token_count": 18},
              "go_away": {"time_left": "30s"},
              "error": {"code": 429, "status": "RESOURCE_EXHAUSTED", "message": "Quota exceeded"}
            }
            """.trimIndent()
        )
        assertTrue(snakeFrame.isSetupComplete)
        assertEquals("Xin chào", snakeFrame.outputText)
        assertEquals("Hi", snakeFrame.inputText)
        assertEquals(12L, snakeFrame.promptTokensDelta)
        assertEquals(18L, snakeFrame.responseTokensDelta)
        assertEquals("30s", snakeFrame.goAwayTimeLeft)
        assertEquals(429, snakeFrame.errorCode)
        assertEquals("RESOURCE_EXHAUSTED", snakeFrame.errorStatus)
        assertEquals("Quota exceeded", snakeFrame.errorMessage)
    }

    @Test
    fun realtimeAudioAndWsUrlEncoding() {
        val payload = GeminiProtocol.buildRealtimeAudioPayload(byteArrayOf(1, 2, 3))
        val audio = payload.getJSONObject("realtimeInput").getJSONObject("audio")
        assertEquals("audio/pcm;rate=16000", audio.getString("mimeType"))
        assertEquals("AQID", audio.getString("data"))

        val url = GeminiProtocol.buildWebSocketUrl("AQ.Key+Test/1")
        assertTrue(url.startsWith(GeminiProtocol.GEMINI_WS_BASE_URL + "?key="))
        assertFalse(url.contains("+"))
    }

    @Test
    fun h5_01_and_ui03_xmlStringsParityLockedViTokensAndAppVersionSync() {
        val projectAppDir = listOf(File("."), File("app")).first { File(it, "src/main/res/values/strings.xml").exists() }
        val enMap = parseAndroidStringsXml(File(projectAppDir, "src/main/res/values/strings.xml"))
        val viMap = parseAndroidStringsXml(File(projectAppDir, "src/main/res/values-vi/strings.xml"))

        assertEquals("values/strings.xml and values-vi/strings.xml keys must match 1-to-1", enMap.keys, viMap.keys)
        for ((k, v) in viMap) {
            assertTrue("Empty Vietnamese translation for $k", v.isNotBlank())
        }

        // Locked concise VI tokens & live-apply footer (FEAT_SPEC §2.4 & UI-03)
        assertEquals("LIVE", viMap["badge_live"])
        assertEquals("CHỜ", viMap["badge_idle"])
        assertEquals("Giọng + Phụ đề", viMap["mode_hybrid"])
        assertEquals("Chỉ âm thanh", viMap["mode_audio_only"])
        assertEquals("Chỉ phụ đề", viMap["mode_subtitle_only"])
        assertEquals("Giọng AI", viMap["mixer_ai_voice"])
        assertEquals("Âm gốc", viMap["mixer_original"])
        assertEquals("TẮT", viMap["muted_label"])
        assertEquals("NĂNG ĐỘNG", viMap["voice_badge_puck"])
        assertEquals("TRẦM ẤM", viMap["voice_badge_charon"])
        assertEquals("ÊM DỊU", viMap["voice_badge_aoede"])
        assertEquals("DỨT KHOÁT", viMap["voice_badge_fenrir"])
        assertEquals("NHẸ NHÀNG", viMap["voice_badge_kore"])
        assertEquals("Changes apply immediately", enMap["changes_apply_immediately"])
        assertEquals("Thay đổi áp dụng ngay", viMap["changes_apply_immediately"])

        // APP_VERSION stays synchronized with app/build.gradle.kts versionName
        val gradleText = File(projectAppDir, "build.gradle.kts").readText()
        assertTrue(
            "AppConstants.APP_VERSION (${AppConstants.APP_VERSION}) must match build.gradle.kts versionName",
            gradleText.contains("""versionName = "${AppConstants.APP_VERSION}"""")
        )
    }


    @Test
    fun s2sG2ConfigSanitizers() {
        assertEquals(AppConstants.BG_DUCK_DYNAMIC_FOCUS, AppConstants.resolveBgDuckingMode(null))
        assertEquals(AppConstants.BG_DUCK_DYNAMIC_FOCUS, AppConstants.resolveBgDuckingMode("bad"))
        assertEquals(AppConstants.BG_DUCK_STATIC_MIXER, AppConstants.resolveBgDuckingMode("static_mixer"))
    }

    private fun parseAndroidStringsXml(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            map[el.getAttribute("name")] = el.textContent
        }
        return map
    }
}
