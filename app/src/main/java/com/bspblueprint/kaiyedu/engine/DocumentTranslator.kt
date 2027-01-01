package com.bspblueprint.kaiyedu.engine

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Feature 6: Translate Documents Instantly (On-Device ML Kit Translation)
 */
class DocumentTranslator {

    suspend fun translateText(
        content: String,
        sourceLangCode: String,
        targetLangCode: String
    ): String = withContext(Dispatchers.IO) {
        if (sourceLangCode == targetLangCode || content.isBlank()) return@withContext content

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceLangCode)
            .setTargetLanguage(targetLangCode)
            .build()
        val translator = Translation.getClient(options)

        try {
            val conditions = DownloadConditions.Builder().build()
            translator.downloadModelIfNeeded(conditions).await()

            content.lines().map { line ->
                if (line.isBlank()) "" else translator.translate(line).await()
            }.joinToString("\n")
        } finally {
            translator.close()
        }
    }
}
