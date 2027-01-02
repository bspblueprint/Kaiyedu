package com.bspblueprint.kaiyedu.domain.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.google.mlkit.nl.translate.TranslateLanguage
import java.io.File

enum class DocType(val badge: String, val accentColor: Color) {
    PDF("PDF", Color(0xFFDC2626)),
    WORD("DOCX", Color(0xFF2563EB)),
    EXCEL("XLSX", Color(0xFF16A34A)),
    CSV("CSV", Color(0xFF0D9488)),
    POWERPOINT("PPTX", Color(0xFFEA580C)),
    TEXT("TXT", Color(0xFF6B7280));

    companion object {
        fun fromExtension(ext: String): DocType = when (ext.lowercase()) {
            "pdf" -> PDF
            "doc", "docx" -> WORD
            "xls", "xlsx" -> EXCEL
            "csv", "tsv" -> CSV
            "ppt", "pptx" -> POWERPOINT
            else -> TEXT
        }
    }
}

data class DocumentItem(
    val id: String,
    val name: String,
    val file: File,
    val type: DocType,
    val sizeBytes: Long,
    val lastModified: Long
) {
    val formattedSize: String
        get() = when {
            sizeBytes < 1024 -> "$sizeBytes B"
            sizeBytes < 1024 * 1024 -> "${sizeBytes / 1024} KB"
            else -> String.format("%.2f MB", sizeBytes / (1024f * 1024f))
        }
}

enum class CompressionLevel(val label: String, val description: String, val jpegQuality: Float, val maxSide: Int) {
    LOW("Light Compression", "Pictures stay sharp", 0.80f, 2400),
    BALANCED("Balanced Compression", "Recommended: good on screen and in print", 0.60f, 1700),
    EXTREME("Maximum Compression", "Smallest file, pictures look softer", 0.35f, 1100)
}

data class SupportedLanguage(val displayName: String, val code: String) {
    companion object {
        val ALL = listOf(
            SupportedLanguage("English", TranslateLanguage.ENGLISH),
            SupportedLanguage("Spanish", TranslateLanguage.SPANISH),
            SupportedLanguage("French", TranslateLanguage.FRENCH),
            SupportedLanguage("German", TranslateLanguage.GERMAN),
            SupportedLanguage("Hindi", TranslateLanguage.HINDI),
            SupportedLanguage("Tamil", TranslateLanguage.TAMIL),
            SupportedLanguage("Japanese", TranslateLanguage.JAPANESE),
            SupportedLanguage("Korean", TranslateLanguage.KOREAN),
            SupportedLanguage("Chinese", TranslateLanguage.CHINESE),
            SupportedLanguage("Arabic", TranslateLanguage.ARABIC),
            SupportedLanguage("Portuguese", TranslateLanguage.PORTUGUESE),
            SupportedLanguage("Russian", TranslateLanguage.RUSSIAN)
        )
    }
}

data class QuickToolItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val badgeColor: Color,
    val icon: ImageVector
)
