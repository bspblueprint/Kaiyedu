package com.bspblueprint.kaiyedu

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.kaiyedu.data.AppSettings
import com.bspblueprint.kaiyedu.data.DocumentRepository
import com.bspblueprint.kaiyedu.domain.model.DocType
import com.bspblueprint.kaiyedu.domain.model.DocumentItem
import com.bspblueprint.kaiyedu.engine.*
import com.bspblueprint.kaiyedu.ui.components.*
import com.bspblueprint.kaiyedu.ui.screens.*
import com.bspblueprint.kaiyedu.ui.theme.*
import com.bspblueprint.kaiyedu.update.Updater
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var voice: DocumentTtsManager? = null
    private var incoming: Uri? = null
    private var backToOtherApp = false
    private var repository: DocumentRepository? = null

    override fun onResume() {
        super.onResume()
        repository?.refreshDocuments() // another window of the app may have added files
    }

    /** Only files that the other app really hands over; a plain path could point at this app's own private files. */
    private fun fileFrom(intent: Intent): Uri? {
        @Suppress("DEPRECATION")
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            else -> null
        }
        return uri?.takeIf { it.scheme == "content" }
    }

    override fun onDestroy() {
        voice?.shutdown()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))

        // not again when Android rebuilds the screen or the app is picked from the recent apps
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) incoming = fileFrom(intent)

        val repository = DocumentRepository(this).also { this.repository = it }
        val pdfEngine = PdfProcessorEngine(this)
        val officeEngine = OfficeParserEngine()
        val ocrEngine = OcrScannerEngine(this)
        val ttsManager = DocumentTtsManager(this).also { voice = it }
        val translator = DocumentTranslator()
        val settings = AppSettings(this)
        ttsManager.setRate(settings.speed)

        setContent {
            KaiyeduTheme {
                val documents by repository.documents.collectAsState()
                var selectedTab by remember { mutableStateOf(NavTab.HOME) }
                var showCreateSheet by remember { mutableStateOf(false) }

                // Active Workspace State
                var activeDoc by remember { mutableStateOf<DocumentItem?>(null) }
                var activeTitle by remember { mutableStateOf<String?>(null) }
                var activeText by remember { mutableStateOf("") }
                var activeIsPdf by remember { mutableStateOf(false) }
                var activePages by remember { mutableStateOf<PdfPages?>(null) }
                var activeOffice by remember { mutableStateOf<List<OfficePage>>(emptyList()) }
                var startInEdit by remember { mutableStateOf(false) }
                var startWithSign by remember { mutableStateOf(false) }
                var startWithTranslate by remember { mutableStateOf(false) }
                var startWithTts by remember { mutableStateOf(false) }
                var pendingToolAction by remember { mutableStateOf<String?>(null) }

                var startWithCompress by remember { mutableStateOf(false) }
                var message by remember { mutableStateOf<String?>(null) }
                var busy by remember { mutableStateOf<String?>(null) }
                var opened by remember { mutableIntStateOf(0) } // counts the opened files
                var untouched by remember { mutableStateOf<File?>(null) } // a new document nothing was saved in yet
                var startInPdfEdit by remember { mutableStateOf(false) }
                // earlier and later versions of the PDF being edited, newest last
                var undoCopies by remember { mutableStateOf<List<File>>(emptyList()) }
                var redoCopies by remember { mutableStateOf<List<File>>(emptyList()) }

                val scope = rememberCoroutineScope()

                // Every job runs through here: it shows what is happening, and a failure becomes a message, not a crash
                fun work(what: String, job: suspend () -> Unit) {
                    if (busy != null) return
                    busy = what
                    message = null
                    scope.launch {
                        try {
                            job()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: OutOfMemoryError) {
                            message = "The phone ran out of memory for this file."
                        } catch (e: Exception) {
                            message = (e as? IOException)?.message ?: "That did not work with this file."
                        } finally {
                            busy = null
                        }
                    }
                }

                // A newer version is offered once each time the app opens
                var offerUpdate by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    if (settings.checkUpdates) {
                        Updater.check(quiet = true)
                        offerUpdate = Updater.state.value.release != null
                    }
                }

                fun showPages(pages: PdfPages?) {
                    activePages?.close()
                    activePages = pages
                }

                fun forgetHistory() {
                    (undoCopies + redoCopies).forEach { it.delete() }
                    undoCopies = emptyList()
                    redoCopies = emptyList()
                }

                fun historyFile() = File.createTempFile("history", ".pdf", cacheDir)

                /** Runs one change on the open PDF. The file the person opened is never changed: the first edit makes a copy. */
                fun editPdf(change: suspend (from: File, to: File) -> Unit) {
                    val source = activeDoc?.file ?: return
                    work("Saving…") {
                        val first = !source.nameWithoutExtension.contains("_edited")
                        val target = if (first) repository.newFile("${source.nameWithoutExtension}_edited.pdf") else source
                        val before = historyFile()
                        try {
                            withContext(Dispatchers.IO) { source.copyTo(before, overwrite = true) }
                            change(before, target)
                        } catch (e: Exception) {
                            before.delete()
                            throw e
                        }
                        showPages(PdfPages.open(target))
                        activeDoc = repository.itemFor(target)
                        undoCopies.dropLast(19).forEach { it.delete() }
                        undoCopies = undoCopies.takeLast(19) + before
                        redoCopies.forEach { it.delete() }
                        redoCopies = emptyList()
                        repository.refreshDocuments()
                        if (first) message = "Your changes are saved in ${target.name}. The first file stays as it was."
                    }
                }

                fun step(back: Boolean) {
                    val target = activeDoc?.file ?: return
                    val copy = (if (back) undoCopies else redoCopies).lastOrNull() ?: return
                    work(if (back) "Undoing…" else "Redoing…") {
                        val now = historyFile()
                        withContext(Dispatchers.IO) { target.copyTo(now, overwrite = true); copy.copyTo(target, overwrite = true); copy.delete() }
                        if (back) { undoCopies = undoCopies.dropLast(1); redoCopies = redoCopies + now }
                        else { redoCopies = redoCopies.dropLast(1); undoCopies = undoCopies + now }
                        showPages(PdfPages.open(target))
                        repository.refreshDocuments()
                    }
                }

                suspend fun openItem(item: DocumentItem, action: String? = null) {
                    val isPdf = item.type == DocType.PDF
                    val text = if (isPdf) pdfEngine.extractText(item.file) else officeEngine.readOfficeDocument(item.file)
                    var plain = false
                    val office = if (isPdf) emptyList() else try {
                        officeEngine.formatted(item.file)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        plain = true
                        emptyList()
                    } catch (e: StackOverflowError) {
                        plain = true
                        emptyList()
                    }
                    showPages(if (isPdf) PdfPages.open(item.file) else null)
                    activeOffice = office
                    if (plain) message = "The formatting of this file could not be read, so only its text is shown."
                    opened++
                    activeDoc = item
                    activeTitle = item.name
                    activeText = text
                    activeIsPdf = isPdf
                    forgetHistory()
                    startInEdit = action == "edit_convert" || (action == "edit_pdf" && !isPdf)
                    startInPdfEdit = action == "edit_pdf" && isPdf
                    startWithSign = action == "sign_pdf"
                    startWithTranslate = action == "translate_doc"
                    startWithTts = action == "listen_doc"
                    startWithCompress = action == "compress_pdf" && isPdf
                }

                fun openDocumentItem(item: DocumentItem) = work("Opening…") { openItem(item) }

                // A file that another app asked Kaiyedu to open, or shared with it
                LaunchedEffect(Unit) {
                    val uri = incoming ?: return@LaunchedEffect
                    incoming = null
                    work("Opening…") {
                        val item = try {
                            repository.importFromUri(uri, intent.type)
                        } catch (e: SecurityException) {
                            null
                        } ?: throw IOException("The other app did not give access to this file.")
                        openItem(item)
                        backToOtherApp = true
                    }
                }

                // Storage Access Framework (SAF) File Picker for PDF, Word, Excel, PowerPoint, Text
                val openDocLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    val action = pendingToolAction
                    pendingToolAction = null
                    if (uri != null) work("Opening…") {
                        val imported = repository.importFromUri(uri) ?: throw IOException("The file could not be read.")
                        openItem(imported, action)
                    }
                }

                // Multi-Image Picker for Image -> PDF or OCR Scan
                val pickImagesLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.GetMultipleContents()
                ) { uris ->
                    if (uris.isNotEmpty()) work("Making the PDF…") {
                        val outFile = repository.newFile("Images_${stamp()}.pdf")
                        val added = pdfEngine.convertImagesToPdf(uris, outFile)
                        repository.refreshDocuments()
                        openItem(repository.itemFor(outFile))
                        message = if (added == uris.size) "Made a PDF from $added picture(s)." else "Made a PDF, but only $added of ${uris.size} pictures could be read."
                    }
                }

                // Feature 2: ML Kit Document Scanner -> Editable Text
                val scannerOptions = remember {
                    GmsDocumentScannerOptions.Builder()
                        .setGalleryImportAllowed(true)
                        .setPageLimit(12)
                        .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                        .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                        .build()
                }
                val scannerClient = remember { GmsDocumentScanning.getClient(scannerOptions) }
                val scanLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartIntentSenderForResult()
                ) { result ->
                    if (result.resultCode == Activity.RESULT_OK) {
                        val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
                        val uris = scanResult?.pages?.map { it.imageUri }.orEmpty()
                        if (uris.isNotEmpty()) work("Reading the pages…") {
                            // Keep the real scan as the PDF; the text that was read from it goes in the text view
                            val pdfFile = repository.newFile("Scan_${stamp()}.pdf")
                            pdfEngine.convertImagesToPdf(uris, pdfFile)
                            repository.refreshDocuments()
                            openItem(repository.itemFor(pdfFile))
                            activeText = ocrEngine.extractEditableTextFromMultiple(uris)
                            opened++
                            startInEdit = activeText.isNotBlank()
                            message = if (activeText.isBlank()) "Scan saved. No English or Latin-script text was found in it." else "Scan saved. This is the text read from it."
                        }
                    }
                }

                fun launchDocumentPicker(actionId: String? = null) {
                    pendingToolAction = actionId
                    if (actionId == "sign_pdf" || actionId == "edit_pdf" || actionId == "compress_pdf") {
                        openDocLauncher.launch(arrayOf("application/pdf"))
                        return
                    }
                    openDocLauncher.launch(
                        arrayOf(
                            "application/pdf",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                            "text/*",
                            "application/csv",
                            "application/vnd.ms-excel"
                        )
                    )
                }

                fun handleToolAction(toolId: String) {
                    when (toolId) {
                        "scan_ocr" -> {
                            scannerClient.getStartScanIntent(this@MainActivity)
                                .addOnSuccessListener { intentSender ->
                                    scanLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                                }
                                .addOnFailureListener {
                                    Toast.makeText(this@MainActivity, "Camera scanner unavailable on this device", Toast.LENGTH_SHORT).show()
                                }
                        }
                        "img_to_pdf" -> pickImagesLauncher.launch("image/*")
                        "new_doc" -> work("Opening…") {
                            val file = repository.newFile("Document_${stamp()}.docx")
                            withContext(Dispatchers.IO) { WordBlank.write(file) }
                            openItem(repository.itemFor(file), "edit_convert")
                            untouched = file
                        }
                        "edit_pdf", "sign_pdf", "edit_convert", "translate_doc", "listen_doc", "compress_pdf", "open_office" -> {
                            launchDocumentPicker(toolId)
                        }
                    }
                }

                Box(Modifier.fillMaxSize()) {
                if (activeTitle != null) {
                    // A new screen for each opened file, so nothing is left over from the last one.
                    // The pages are not part of the key: a stamped page refreshes in place.
                    key(opened) {
                    DocumentWorkspaceScreen(
                        fileName = activeTitle!!,
                        translateTo = settings.translateTo,
                        isPdfFile = activeIsPdf,
                        initialContent = activeText,
                        pages = activePages,
                        office = activeOffice,
                        wordFile = activeDoc?.file?.takeIf { it.extension.equals("docx", true) },
                        onWordSaved = {
                            untouched = null
                            val item = activeDoc
                            if (item != null) scope.launch {
                                // the PDF, listening and translating use what was just saved
                                val look = runCatching { officeEngine.formatted(item.file) }.getOrNull()
                                val words = runCatching { officeEngine.readOfficeDocument(item.file) }.getOrNull()
                                if (activeDoc == item) { look?.let { activeOffice = it }; words?.let { activeText = it } }
                                repository.refreshDocuments()
                            }
                        },
                        onMakePdf = { sign ->
                            val source = activeDoc?.file
                            if (source != null) work("Making the PDF…") {
                                val outFile = repository.newFile("${source.nameWithoutExtension}.pdf")
                                pdfEngine.officeToPdf(activeOffice, outFile)
                                repository.refreshDocuments()
                                if (sign) openItem(repository.itemFor(outFile), "sign_pdf")
                                message = "Saved as ${outFile.name}. It is in Files."
                            }
                        },
                        message = message,
                        onMessage = { message = it },
                        canUndo = undoCopies.isNotEmpty(),
                        onUndo = { step(back = true) },
                        canRedo = redoCopies.isNotEmpty(),
                        onRedo = { step(back = false) },
                        loadBlocks = { page -> activeDoc?.file?.let { pdfEngine.textBlocks(it, page) }.orEmpty() },
                        onChangeText = { page, block, change -> editPdf { from, to -> pdfEngine.changeText(from, to, page, block.id, change) } },
                        onDeleteText = { page, block -> editPdf { from, to -> pdfEngine.deleteText(from, to, page, block.id) } },
                        onPage = { page, action ->
                            editPdf { from, to ->
                                when (action) {
                                    PageAction.ROTATE -> pdfEngine.turnPage(from, to, page)
                                    PageAction.DELETE -> pdfEngine.deletePage(from, to, page)
                                    PageAction.UP -> pdfEngine.movePage(from, to, page, up = true)
                                    PageAction.DOWN -> pdfEngine.movePage(from, to, page, up = false)
                                }
                            }
                        },
                        loadPicture = { pdfEngine.loadPicture(it) },
                        startInPdfEdit = startInPdfEdit,
                        startInEditMode = startInEdit,
                        openSignatureOnStart = startWithSign,
                        openTranslateOnStart = startWithTranslate,
                        autoStartTts = startWithTts,
                        openCompressOnStart = startWithCompress,
                        ttsManager = ttsManager,
                        translator = translator,
                        onSaveAndConvertToPdf = { editedText, signature, onSaved ->
                            work("Saving…") {
                                val base = activeDoc?.file?.nameWithoutExtension ?: "Document_${stamp()}"
                                val outFile = repository.newFile("${base}_text.pdf")
                                pdfEngine.createPdfFromText(editedText, outFile, signature)
                                repository.refreshDocuments()
                                onSaved()
                                message = "Saved as ${outFile.name}. It is in Files."
                            }
                        },
                        onStamp = { page, fx, fy, what -> editPdf { from, to -> pdfEngine.stampPdf(from, to, page, fx, fy, what) } },
                        onCompressPdf = { level ->
                            val source = activeDoc?.file
                            if (source != null) work("Compressing…") {
                                val outFile = repository.newFile("${source.nameWithoutExtension}_small.pdf")
                                message = if (pdfEngine.compressPdf(source, outFile, level)) {
                                    repository.refreshDocuments()
                                    "${repository.itemFor(source).formattedSize} is now ${repository.itemFor(outFile).formattedSize}: ${outFile.name}"
                                } else {
                                    "This PDF can't be made smaller at this level."
                                }
                            }
                        },
                        onBack = {
                            // opened from another app: go back to it
                            if (backToOtherApp) finish()
                            untouched?.delete()
                            untouched = null
                            repository.refreshDocuments()
                            activeTitle = null
                            activeDoc = null
                            forgetHistory()
                            message = null
                            showPages(null)
                            activeOffice = emptyList()
                        }
                    )
                    }
                } else {
                    Scaffold(
                        containerColor = ObsidianBg,
                        bottomBar = {
                            FloatingBottomNavigationWithFab(
                                selectedTab = selectedTab,
                                onTabSelected = { tab ->
                                    if (tab == NavTab.SCAN) handleToolAction("scan_ocr") else selectedTab = tab
                                },
                                onPlusClick = { showCreateSheet = true }
                            )
                        }
                    ) { innerPadding ->
                        Box(modifier = Modifier.fillMaxSize().padding(bottom = 0.dp)) {
                            when (selectedTab) {
                                NavTab.HOME, NavTab.SCAN -> HomeScreen(
                                    documents = documents,
                                    onOpenDocument = { openDocumentItem(it) },
                                    onImportFileClick = { launchDocumentPicker() },
                                    onQuickAction = { handleToolAction(it) },
                                    onShareDocument = { repository.shareDocument(it) },
                                    onDeleteDocument = { repository.deleteDocument(it) }
                                )
                                NavTab.FILES -> FilesScreen(
                                    documents = documents,
                                    onOpenDocument = { openDocumentItem(it) },
                                    onImportFileClick = { launchDocumentPicker() },
                                    onShareDocument = { repository.shareDocument(it) },
                                    onDeleteDocument = { repository.deleteDocument(it) }
                                )
                                NavTab.TOOLS -> ToolsHubScreen(
                                    onToolSelected = { handleToolAction(it) }
                                )
                                NavTab.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    fileCount = documents.size,
                                    fileSize = Formatter.formatShortFileSize(this@MainActivity, documents.sumOf { it.sizeBytes }),
                                    onCheck = { scope.launch { Updater.check() } },
                                    onUpdate = { scope.launch { Updater.update(applicationContext) } },
                                    onSpeed = { ttsManager.setRate(it) }
                                )
                            }
                        }

                        if (showCreateSheet) {
                            CreateActionBottomSheet(
                                onDismiss = { showCreateSheet = false },
                                onToolSelected = { handleToolAction(it) }
                            )
                        }
                    }
                    message?.let { text ->
                        AlertDialog(
                            onDismissRequest = { message = null },
                            text = { Text(text) },
                            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }
                        )
                    }
                }
                if (offerUpdate && activeTitle == null && selectedTab != NavTab.SETTINGS) {
                    AlertDialog(
                        onDismissRequest = { offerUpdate = false },
                        title = { Text("New version") },
                        text = { Text(Updater.state.value.text) },
                        confirmButton = {
                            TextButton(onClick = {
                                offerUpdate = false
                                selectedTab = NavTab.SETTINGS // shows the progress
                                scope.launch { Updater.update(applicationContext) }
                            }) { Text("Update") }
                        },
                        dismissButton = { TextButton(onClick = { offerUpdate = false }) { Text("Later") } }
                    )
                }
                busy?.let { what ->
                    // Covers the screen so a second tap can't start another job
                    Column(
                        modifier = Modifier.fillMaxSize().background(Color(0xCC121316)).clickable(enabled = true, onClick = {}),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(color = CobaltBlue)
                        Spacer(Modifier.height(12.dp))
                        Text(what, color = Color.White)
                    }
                }
                }
            }
        }
    }
}

private fun stamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
