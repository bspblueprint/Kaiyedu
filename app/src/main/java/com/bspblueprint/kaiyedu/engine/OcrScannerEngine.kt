package com.bspblueprint.kaiyedu.engine

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await

/**
 * Feature 2: Scan Images Into Editable Text using Google ML Kit On-Device Text Recognition.
 */
class OcrScannerEngine(private val context: Context) {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun extractEditableText(imageUri: Uri): String {
        val inputImage = InputImage.fromFilePath(context, imageUri)
        val result = recognizer.process(inputImage).await()
        return result.text.trim()
    }

    suspend fun extractEditableTextFromMultiple(imageUris: List<Uri>): String {
        return imageUris.mapIndexedNotNull { index, uri ->
            val pageText = extractEditableText(uri)
            if (pageText.isBlank()) null else "--- Scanned Page ${index + 1} ---\n$pageText"
        }.joinToString("\n\n")
    }
}
