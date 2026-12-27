package com.alad.app.core.config

object DialectCatalog {
    val promptInstructionsByLang: Map<String, Map<String, String>> = mapOf(
        "ar" to mapOf(
            "ar-STANDARD" to "Speak in clear Modern Standard Arabic (Fusha)",
            "ar-EG" to "Speak and translate using everyday Egyptian Arabic dialect (Masri) and local idioms",
            "ar-SA" to "Speak and translate using Gulf / Saudi Arabian dialect (Khaliji)",
            "ar-MA" to "Speak and translate using Moroccan Arabic (Darija)",
            "ar-DZ" to "Speak and translate using Algerian Arabic dialect (Derja)",
            "ar-SY" to "Speak and translate using natural Levantine Arabic dialect (Shami/Syrian/Lebanese)"
        ),
        "en" to mapOf(
            "en-US" to "Speak in natural General American English pronunciation and vocabulary",
            "en-GB" to "Speak in British English (Received Pronunciation)",
            "en-AU" to "Speak in natural Australian English accent and terminology",
            "en-IN" to "Speak in clear Indian English accent"
        ),
        "es" to mapOf(
            "es-419" to "Speak in neutral Latin American Spanish (Español neutro)",
            "es-ES" to "Speak in Castilian Spanish with Spain pronunciation (distinción)",
            "es-MX" to "Speak in natural Mexican Spanish dialect and vocabulary",
            "es-AR" to "Speak in Argentine Rioplatense Spanish with voseo"
        ),
        "fa" to mapOf(
            "fa-IR" to "Speak in standard, natural conversational Iranian Persian (Tehran standard)",
            "fa-AF" to "Speak in authentic Dari Persian dialect (Afghan Persian)",
            "tg-TJ" to "Speak in Tajiki Persian phrasing"
        ),
        "fr" to mapOf(
            "fr-FR" to "Speak in standard metropolitan French pronunciation",
            "fr-CA" to "Speak in Quebec Canadian French accent and vocabulary"
        ),
        "pt" to mapOf(
            "pt-BR" to "Speak in natural Brazilian Portuguese (Português do Brasil)",
            "pt-PT" to "Speak in European Portuguese (Português de Portugal)"
        ),
        "de" to mapOf(
            "de-DE" to "Speak in Standard German (Hochdeutsch)",
            "de-AT" to "Speak in Austrian German phrasing"
        )
    )

    fun promptInstructionFor(targetLang: String, dialectCode: String): String? {
        val baseLang = targetLang.trim().lowercase().substringBefore('-')
        val presets = promptInstructionsByLang[baseLang] ?: return null
        return presets.entries.firstOrNull { it.key.equals(dialectCode.trim(), ignoreCase = true) }?.value
    }

    fun resolveSystemInstruction(targetLang: String, targetDialect: String): String {
        val trimmedDialect = targetDialect.trim()
        if (trimmedDialect.isEmpty()) return ""
        val instruction = promptInstructionFor(targetLang, trimmedDialect)
            ?: "Speak and translate in $trimmedDialect dialect"
        return "You are an expert real-time AI live audio dubber. $instruction. Maintain natural pacing and high clarity."
    }
}
