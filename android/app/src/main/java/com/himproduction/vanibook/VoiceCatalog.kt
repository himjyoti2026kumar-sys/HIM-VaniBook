package com.himproduction.vanibook

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

object VoiceCatalog {

    private val GOOGLE_VARIANT_REGEX = Regex("^[a-z]{2,3}-[a-z]{2}-x-([a-z0-9]+)-(local|network)$", RegexOption.IGNORE_CASE)

    fun extractVoices(engine: TextToSpeech): Pair<List<VoiceOption>, List<VoiceOption>> {
        val allVoices: Set<Voice> = try {
            engine.voices ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }

        val hiRaw = allVoices.filter { it.locale.language.equals("hi", ignoreCase = true) }
        val enRaw = allVoices.filter { it.locale.language.equals("en", ignoreCase = true) }

        val hiUsable = filterInstalledOrFallback(hiRaw)
        val enUsable = filterInstalledOrFallback(enRaw)

        val hiSorted = hiUsable.sortedWith(
            compareBy<Voice> { it.isNetworkConnectionRequired }
                .thenByDescending { it.quality }
                .thenBy { it.name }
        )

        val enSorted = enUsable.sortedWith(
            compareBy<Voice> { it.isNetworkConnectionRequired }
                .thenBy { countryRank(it.locale.country) }
                .thenByDescending { it.quality }
                .thenBy { it.name }
        ).take(40)

        val hiOpts = hiSorted.mapIndexed { i, v -> formatVoice(v, i + 1, isHindi = true) }
        val enOpts = enSorted.mapIndexed { i, v -> formatVoice(v, i + 1, isHindi = false) }
        return hiOpts to enOpts
    }

    private fun filterInstalledOrFallback(list: List<Voice>): List<Voice> {
        val installed = list.filter { v ->
            val feats = v.features ?: emptySet()
            !feats.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
        return if (installed.isNotEmpty()) installed else list
    }

    private fun countryRank(country: String): Int = when (country.uppercase(Locale.US)) {
        "IN" -> 0
        "US" -> 1
        "GB" -> 2
        "AU" -> 3
        else -> 4
    }

    private fun countryLabel(country: String): String = when (country.uppercase(Locale.US)) {
        "IN" -> "India"
        "US" -> "US"
        "GB" -> "UK"
        "AU" -> "Australia"
        "" -> "Standard"
        else -> country.uppercase(Locale.US)
    }

    private fun qualityLabel(quality: Int): String = when {
        quality >= Voice.QUALITY_VERY_HIGH -> "Studio Quality"
        quality >= Voice.QUALITY_HIGH -> "High Quality"
        quality >= Voice.QUALITY_NORMAL -> "Normal Quality"
        else -> "Compact"
    }

    fun friendlyVoiceName(rawName: String?, isHindi: Boolean): String {
        if (rawName.isNullOrBlank()) return "System Default (Auto)"
        val cached = (if (isHindi) PlaybackController.hindiVoices.value else PlaybackController.englishVoices.value)
            .firstOrNull { it.name == rawName }
        if (cached != null) return cached.title

        val m = GOOGLE_VARIANT_REGEX.matchEntire(rawName)
        if (m != null) {
            val code = m.groupValues[1].uppercase(Locale.US)
            val prefix = if (isHindi) "Hindi" else "English"
            return "$prefix Voice $code"
        }
        return rawName.take(28)
    }

    private fun formatVoice(v: Voice, number: Int, isHindi: Boolean): VoiceOption {
        val region = countryLabel(v.locale.country)
        val qLabel = qualityLabel(v.quality)
        val m = GOOGLE_VARIANT_REGEX.matchEntire(v.name)

        val variantTag: String
        val title: String
        if (m != null) {
            val rawCode = m.groupValues[1].lowercase(Locale.US)
            variantTag = rawCode
            val prettyCode = extractPrettyVariant(rawCode, number)
            title = if (isHindi) {
                "Hindi — Voice $prettyCode ($region)"
            } else {
                "English ($region) — Voice $prettyCode"
            }
        } else {
            variantTag = v.name.substringAfterLast('-').take(12).ifBlank { "v$number" }
            title = if (isHindi) {
                "Hindi — Voice $number ($region)"
            } else {
                "English ($region) — Voice $number"
            }
        }

        val subtitle = "$variantTag · $qLabel"
        return VoiceOption(
            name = v.name,
            title = title,
            subtitle = subtitle,
            isOffline = !v.isNetworkConnectionRequired,
            quality = v.quality
        )
    }

    private fun extractPrettyVariant(code: String, fallbackNum: Int): String {
        // Google Indian voices look like hia, hic, hid, hie, ena, enc, end, ene -> A, C, D, E
        if ((code.startsWith("hi") || code.startsWith("en")) && code.length == 3 && code[2].isLetter()) {
            return code[2].uppercaseChar().toString()
        }
        return code.uppercase(Locale.US).ifBlank { fallbackNum.toString() }
    }
}
