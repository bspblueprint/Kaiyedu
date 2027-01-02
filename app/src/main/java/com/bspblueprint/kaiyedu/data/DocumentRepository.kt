package com.bspblueprint.kaiyedu.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.bspblueprint.kaiyedu.domain.model.DocType
import com.bspblueprint.kaiyedu.domain.model.DocumentItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class DocumentRepository(private val context: Context) {

    val workspaceDir: File = File(context.filesDir, "documents").apply {
        if (!exists()) mkdirs()
    }

    private val _documents = MutableStateFlow<List<DocumentItem>>(emptyList())
    val documents: StateFlow<List<DocumentItem>> = _documents

    init {
        seedWelcomeDocumentIfNeeded()
        refreshDocuments()
    }

    private fun seedWelcomeDocumentIfNeeded() {
        val sampleFile = File(workspaceDir, "Welcome_to_Kaiyedu.txt")
        if (!sampleFile.exists() && (workspaceDir.listFiles()?.isEmpty() != false)) {
            sampleFile.writeText(
                """
                Welcome to Kaiyedu!
                
                Use this workspace to:
                1. Listen to any PDF, Word, Excel, or PowerPoint file hands-free.
                2. Scan paper documents into editable text using on-device OCR.
                3. Sign a PDF: draw once, then tap the spot.
                4. Add text anywhere on a PDF page.
                5. Edit and convert any document into a clean PDF in one step.
                6. Translate documents into 12+ languages offline.
                """.trimIndent()
            )
        }
    }

    fun refreshDocuments() {
        val files = workspaceDir.listFiles()?.filter { it.isFile } ?: emptyList()
        _documents.value = files
            .sortedByDescending { it.lastModified() }
            .map(::itemFor)
    }

    /** Copies a file into the app. [type] is what the other app called it, for files without an ending in their name. */
    suspend fun importFromUri(uri: Uri, type: String? = null): DocumentItem? = withContext(Dispatchers.IO) {
        var displayName = queryFileName(uri) ?: "Imported_${System.currentTimeMillis()}"
        if (displayName.substringAfterLast('.', "").lowercase() !in KNOWN) {
            val known = listOf(runCatching { context.contentResolver.getType(uri) }.getOrNull(), type)
                .firstNotNullOfOrNull { t -> (if (t != null && "csv" in t) "csv" else MimeTypeMap.getSingleton().getExtensionFromMimeType(t))?.takeIf { it in KNOWN } }
            if (known != null && !(known == "txt" && '.' in displayName)) displayName += ".$known"
        }
        val temp = File.createTempFile("import", null, context.cacheDir)
        val destFile: File
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output) }
            } ?: return@withContext null
            // opening the same file again must not fill the list with copies
            val same = File(workspaceDir, sanitizeFileName(displayName)).takeIf { it.isFile && it.length() == temp.length() && sameContent(it, temp) }
            destFile = same ?: newFile(displayName).also { temp.copyTo(it) }
        } finally {
            temp.delete()
        }

        refreshDocuments()
        itemFor(destFile)
    }

    /** A name that is not taken yet, such as "Bill (2).pdf". The file itself is not created. */
    fun newFile(fileName: String): File {
        val safe = sanitizeFileName(fileName)
        val base = safe.substringBeforeLast('.')
        val ending = safe.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        var file = File(workspaceDir, base + ending)
        var n = 2
        while (file.exists()) file = File(workspaceDir, "$base (${n++})$ending")
        return file
    }

    fun itemFor(file: File) = DocumentItem(
        id = file.absolutePath,
        name = file.name,
        file = file,
        type = DocType.fromExtension(file.extension),
        sizeBytes = file.length(),
        lastModified = file.lastModified()
    )

    fun deleteDocument(item: DocumentItem) {
        if (item.file.exists()) {
            item.file.delete()
            refreshDocuments()
        }
    }

    fun shareDocument(item: DocumentItem) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            item.file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.file.extension.lowercase()) ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share ${item.name}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    private fun sameContent(a: File, b: File): Boolean = a.inputStream().buffered().use { x ->
        b.inputStream().buffered().use { y ->
            while (true) { val n = x.read(); if (n != y.read()) return@use false; if (n < 0) return@use true }
            @Suppress("UNREACHABLE_CODE") false
        }
    }

    private companion object {
        val KNOWN = setOf("pdf", "docx", "xlsx", "pptx", "csv", "tsv", "txt", "md", "log", "doc", "xls", "ppt")
    }

    private fun queryFileName(uri: Uri): String? {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIdx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(nameIdx)
            }
        }
        return uri.lastPathSegment
    }

    private fun sanitizeFileName(name: String): String =
        // Tamil and other letters stay; only characters that are unsafe in a file name go
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').takeLast(80).ifBlank { "Document" }
}
