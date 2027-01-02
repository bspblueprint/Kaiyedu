package com.bspblueprint.kaiyedu.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class OfficeParserEngine {

    /** The document as it looks, one page per sheet. Empty for file types that are shown as text. */
    suspend fun formatted(file: File): List<OfficePage> = withContext(Dispatchers.IO) {
        when (file.extension.lowercase()) {
            "docx" -> listOf(WordHtml.convert(file))
            "xlsx" -> SheetHtml.convert(file)
            "csv", "tsv" -> listOf(CsvTable.convert("Table", file.readBytes()))
            else -> emptyList()
        }
    }

    /** Reads Word (.docx), Excel (.xlsx), PowerPoint (.pptx) and text files for viewing, listening, translating or editing. */
    suspend fun readOfficeDocument(file: File): String = withContext(Dispatchers.IO) {
        when (file.extension.lowercase()) {
            "docx", "xlsx", "pptx" -> OfficeText.read(file)
            "doc", "xls", "ppt" -> throw IOException("This is the old Office format. Save it as .docx, .xlsx or .pptx first.")
            "csv", "tsv" -> CsvTable.rows(CsvTable.decode(file.readBytes())).joinToString("\n") { row -> row.joinToString("  |  ") { it.replace(Regex("\\s*\n\\s*"), " ") } }
            else -> CsvTable.decode(file.readBytes())
        }
    }
}
