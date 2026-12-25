package com.himproduction.vanibook

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object OfflineTranslator {

    private var hiToEn: Translator? = null
    private var enToHi: Translator? = null

    private fun getHiToEn(): Translator {
        return hiToEn ?: Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.HINDI)
                .setTargetLanguage(TranslateLanguage.ENGLISH)
                .build()
        ).also { hiToEn = it }
    }

    private fun getEnToHi(): Translator {
        return enToHi ?: Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.HINDI)
                .build()
        ).also { enToHi = it }
    }

    suspend fun translate(
        text: String,
        toEnglish: Boolean,
        onStatus: (String) -> Unit = {}
    ): Result<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return Result.success("")
        val translator = if (toEnglish) getHiToEn() else getEnToHi()
        return try {
            onStatus("Checking offline Hindi↔English pack…")
            ensureModelReady(translator)
            val translated = translateText(translator, clean)
            Result.success(translated)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun ensureModelReady(translator: Translator) =
        suspendCancellableCoroutine<Unit> { cont ->
            // Allows download over Wi-Fi OR mobile data so users can grab the 30MB offline pack anywhere
            val conditions = DownloadConditions.Builder().build()
            translator.downloadModelIfNeeded(conditions)
                .addOnSuccessListener {
                    if (cont.isActive) cont.resume(Unit)
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }

    private suspend fun translateText(translator: Translator, text: String): String =
        suspendCancellableCoroutine { cont ->
            translator.translate(text)
                .addOnSuccessListener { out ->
                    if (cont.isActive) cont.resume(out)
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }
}
