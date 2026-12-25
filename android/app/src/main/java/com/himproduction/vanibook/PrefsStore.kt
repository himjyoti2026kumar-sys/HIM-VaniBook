package com.himproduction.vanibook

import android.content.Context

enum class ReadingMode(val shortLabel: String, val displayName: String) {
    AUTO("Auto", "Auto Hindi + English (Smart Switch)"),
    HINDI_ONLY("Hindi", "Hindi Only (hi-IN)"),
    ENGLISH_ONLY("English", "English Only (en-IN / en-US)"),
    TRANSLATE_TO_EN("HI→EN", "Translate Hindi → English & Read (Offline)"),
    TRANSLATE_TO_HI("EN→HI", "Translate English → Hindi & Read (Offline)")
}

enum class ReaderTheme {
    PAPER, DARK, LIGHT
}

object PrefsStore {
    private const val PREFS = "him_vanibook_prefs"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getSpeechRate(ctx: Context): Float = sp(ctx).getFloat("speech_rate", 1.0f).coerceIn(0.5f, 4.0f)
    fun setSpeechRate(ctx: Context, rate: Float) {
        sp(ctx).edit().putFloat("speech_rate", rate.coerceIn(0.5f, 4.0f)).apply()
    }

    fun getSpeechPitch(ctx: Context): Float = sp(ctx).getFloat("speech_pitch", 1.0f).coerceIn(0.7f, 1.5f)
    fun setSpeechPitch(ctx: Context, pitch: Float) {
        sp(ctx).edit().putFloat("speech_pitch", pitch.coerceIn(0.7f, 1.5f)).apply()
    }

    fun getReadingMode(ctx: Context): ReadingMode {
        val name = sp(ctx).getString("reading_mode", ReadingMode.AUTO.name)
        return try {
            ReadingMode.valueOf(name ?: ReadingMode.AUTO.name)
        } catch (_: Exception) {
            ReadingMode.AUTO
        }
    }

    fun setReadingMode(ctx: Context, mode: ReadingMode) {
        sp(ctx).edit().putString("reading_mode", mode.name).apply()
    }

    fun getReaderTheme(ctx: Context): ReaderTheme {
        val name = sp(ctx).getString("reader_theme", ReaderTheme.PAPER.name)
        return try {
            ReaderTheme.valueOf(name ?: ReaderTheme.PAPER.name)
        } catch (_: Exception) {
            ReaderTheme.PAPER
        }
    }

    fun setReaderTheme(ctx: Context, theme: ReaderTheme) {
        sp(ctx).edit().putString("reader_theme", theme.name).apply()
    }

    fun getFontSizeSp(ctx: Context): Int = sp(ctx).getInt("font_size_sp", 18).coerceIn(14, 28)
    fun setFontSizeSp(ctx: Context, size: Int) {
        sp(ctx).edit().putInt("font_size_sp", size.coerceIn(14, 28)).apply()
    }

    fun getHindiVoice(ctx: Context): String? = sp(ctx).getString("hindi_voice", null)
    fun setHindiVoice(ctx: Context, voiceName: String?) {
        sp(ctx).edit().putString("hindi_voice", voiceName).apply()
    }

    fun getEnglishVoice(ctx: Context): String? = sp(ctx).getString("english_voice", null)
    fun setEnglishVoice(ctx: Context, voiceName: String?) {
        sp(ctx).edit().putString("english_voice", voiceName).apply()
    }
}
