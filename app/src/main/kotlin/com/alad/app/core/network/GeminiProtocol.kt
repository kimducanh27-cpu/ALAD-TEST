package com.alad.app.core.network

import com.alad.app.core.config.AppConstants
import com.alad.app.core.config.DialectCatalog
import com.alad.app.core.model.ParsedWsFrame
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

object GeminiProtocol {
    const val GEMINI_WS_BASE_URL =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    fun buildWebSocketUrl(apiKey: String): String {
        val encoded = AppConstants.encodeRfc3986(apiKey.trim())
        return "$GEMINI_WS_BASE_URL?key=$encoded"
    }

    fun resolveDialectInstruction(targetLang: String, targetDialect: String): String {
        return DialectCatalog.resolveSystemInstruction(targetLang, targetDialect)
    }

    fun buildSetupPayload(
        activeSessionModel: String,
        voicePersona: String,
        targetLang: String,
        targetDialect: String = "",
        resumptionHandle: String? = null
    ): JSONObject {
        val model = AppConstants.resolveGeminiLiveModel(activeSessionModel)
        val normalizedLang = AppConstants.normalizeBcp47(targetLang)
        val dialectInstruction = resolveDialectInstruction(targetLang, targetDialect)

        val setup = JSONObject().apply {
            put("model", "models/$model")
            put("generationConfig", JSONObject().apply {
                put("responseModalities", JSONArray().put("AUDIO"))
                put("speechConfig", JSONObject().apply {
                    put("voiceConfig", JSONObject().apply {
                        put("prebuiltVoiceConfig", JSONObject().apply {
                            put("voiceName", voicePersona)
                        })
                    })
                })
                put("translationConfig", JSONObject().apply {
                    put("targetLanguageCode", normalizedLang)
                    put("echoTargetLanguage", false)
                })
            })

            if (dialectInstruction.isNotEmpty()) {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().apply {
                        put("text", dialectInstruction)
                    }))
                })
            }

            put("inputAudioTranscription", JSONObject())
            put("outputAudioTranscription", JSONObject())
            put("sessionResumption", JSONObject().apply {
                put("handle", resumptionHandle ?: JSONObject.NULL)
            })
        }

        return JSONObject().put("setup", setup)
    }

    fun buildRealtimeAudioPayload(pcmData: ByteArray): JSONObject {
        val base64Audio = Base64.getEncoder().encodeToString(pcmData)
        return JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "audio",
                JSONObject()
                    .put("mimeType", "audio/pcm;rate=16000")
                    .put("data", base64Audio)
            )
        )
    }

    fun parseServerMessage(rawJson: String): ParsedWsFrame {
        val json = JSONObject(rawJson)

        var outputText: String? = null
        var inputText: String? = null
        val audioChunks = mutableListOf<ByteArray>()
        var promptTokensDelta = 0L
        var responseTokensDelta = 0L
        var hasUsageMetadata = false
        var isSetupComplete = false
        var errorCode: Int? = null
        var errorStatus: String? = null
        var errorMessage: String? = null
        var goAwayTimeLeft: String? = null

        // 1. Parse serverContent independently
        if (json.has("serverContent") || json.has("server_content")) {
            val serverContent = json.optJSONObject("serverContent") ?: json.optJSONObject("server_content")
            if (serverContent != null) {
                val outputTranscription = serverContent.optJSONObject("outputTranscription")
                    ?: serverContent.optJSONObject("output_transcription")
                if (outputTranscription != null) {
                    val translated = outputTranscription.optString("text", "")
                    if (translated.isNotEmpty()) {
                        outputText = translated
                    }
                }

                val inputTranscription = serverContent.optJSONObject("inputTranscription")
                    ?: serverContent.optJSONObject("input_transcription")
                if (inputTranscription != null) {
                    val source = inputTranscription.optString("text", "")
                    if (source.isNotEmpty()) {
                        inputText = source
                    }
                }

                val modelTurn = serverContent.optJSONObject("modelTurn")
                    ?: serverContent.optJSONObject("model_turn")
                val parts = modelTurn?.optJSONArray("parts")
                if (parts != null) {
                    val partTextBuilder = StringBuilder()
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        if (part.has("text")) {
                            val delta = part.optString("text", "")
                            if (delta.isNotEmpty()) {
                                partTextBuilder.append(delta)
                            }
                        }
                        val inlineData = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
                        if (inlineData != null) {
                            val base64Data = inlineData.optString("data", "")
                            if (base64Data.isNotEmpty()) {
                                runCatching { Base64.getDecoder().decode(base64Data) }
                                    .getOrNull()
                                    ?.let { audioChunks.add(it) }
                            }
                        }
                    }
                    if (outputText == null && partTextBuilder.isNotEmpty()) {
                        outputText = partTextBuilder.toString()
                    }
                }
            }
        }

        // 2. Parse usageMetadata independently (if, NEVER else-if!)
        if (json.has("usageMetadata") || json.has("usage_metadata")) {
            val usage = json.optJSONObject("usageMetadata") ?: json.optJSONObject("usage_metadata")
            if (usage != null) {
                hasUsageMetadata = true
                promptTokensDelta = when {
                    !usage.isNull("promptTokenCount") -> usage.optLong("promptTokenCount", 0L)
                    !usage.isNull("prompt_token_count") -> usage.optLong("prompt_token_count", 0L)
                    else -> 0L
                }.coerceAtLeast(0L)

                responseTokensDelta = when {
                    !usage.isNull("responseTokenCount") -> usage.optLong("responseTokenCount", 0L)
                    !usage.isNull("response_token_count") -> usage.optLong("response_token_count", 0L)
                    !usage.isNull("candidatesTokenCount") -> usage.optLong("candidatesTokenCount", 0L)
                    !usage.isNull("candidates_token_count") -> usage.optLong("candidates_token_count", 0L)
                    else -> 0L
                }.coerceAtLeast(0L)
            }
        }

        // 3. Setup complete
        if (json.has("setupComplete") || json.has("setup_complete")) {
            isSetupComplete = true
        }

        // 4. Error payload
        if (json.has("error")) {
            val errObj = json.optJSONObject("error")
            if (errObj != null) {
                errorCode = if (errObj.has("code")) errObj.optInt("code", -1).takeIf { it > 0 } else null
                errorStatus = errObj.optString("status", "").takeIf { it.isNotEmpty() }
                errorMessage = errObj.optString("message", "Unknown API error")
            } else {
                errorMessage = json.optString("error", "Unknown API error")
            }
        }

        // 5. Wave 3 GoAway extension seam
        if (json.has("goAway") || json.has("go_away")) {
            val goAway = json.optJSONObject("goAway") ?: json.optJSONObject("go_away")
            goAwayTimeLeft = goAway?.optString("timeLeft", "")
                ?.ifEmpty { goAway.optString("time_left", "") }
                ?.takeIf { it.isNotEmpty() }
        }

        return ParsedWsFrame(
            outputText = outputText,
            inputText = inputText,
            audioChunks = audioChunks,
            promptTokensDelta = promptTokensDelta,
            responseTokensDelta = responseTokensDelta,
            hasUsageMetadata = hasUsageMetadata,
            isSetupComplete = isSetupComplete,
            errorCode = errorCode,
            errorStatus = errorStatus,
            errorMessage = errorMessage,
            goAwayTimeLeft = goAwayTimeLeft
        )
    }
}
