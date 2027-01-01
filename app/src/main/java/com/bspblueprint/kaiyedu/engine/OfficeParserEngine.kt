package com.bspblueprint.kaiyedu.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class OfficeParserEngine {

    /** Reads Word (.docx), Excel (.xlsx), PowerPoint (.pptx) and text files for viewing, listening, translating or editing. */
    suspend fun readOfficeDocument(file: File): String = withContext(Dispatchers.IO) {
        when (file.extension.lowercase()) {
            "docx", "xlsx", "pptx" -> OfficeText.read(file)
            "doc", "xls", "ppt" -> throw IOException("This is the old Office format. Save it as .docx, .xlsx or .pptx first.")
            else -> file.readText()
        }
    }
}
