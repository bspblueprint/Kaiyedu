package com.bspblueprint.kaiyedu.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bspblueprint.kaiyedu.domain.model.CompressionLevel
import com.bspblueprint.kaiyedu.domain.model.SupportedLanguage
import com.bspblueprint.kaiyedu.engine.DocumentTranslator
import com.bspblueprint.kaiyedu.engine.DocumentTtsManager
import com.bspblueprint.kaiyedu.engine.OfficePage
import com.bspblueprint.kaiyedu.engine.OfficeWeb
import com.bspblueprint.kaiyedu.engine.PdfPages
import com.bspblueprint.kaiyedu.engine.SpeechText
import com.bspblueprint.kaiyedu.engine.Stamp
import com.bspblueprint.kaiyedu.engine.TextBlock
import com.bspblueprint.kaiyedu.engine.TextChange
import com.bspblueprint.kaiyedu.engine.WordPage
import com.bspblueprint.kaiyedu.ui.components.EditTextDialog
import com.bspblueprint.kaiyedu.ui.components.EditTool
import com.bspblueprint.kaiyedu.ui.components.FormatDialog
import com.bspblueprint.kaiyedu.ui.components.PageAction
import com.bspblueprint.kaiyedu.ui.components.PageTools
import com.bspblueprint.kaiyedu.ui.components.PdfEditBar
import com.bspblueprint.kaiyedu.ui.components.SignaturePadDialog
import com.bspblueprint.kaiyedu.ui.components.WordEditBar
import com.bspblueprint.kaiyedu.ui.theme.CobaltBlue
import com.bspblueprint.kaiyedu.ui.theme.ObsidianBg
import com.bspblueprint.kaiyedu.ui.theme.SurfaceDark
import com.bspblueprint.kaiyedu.ui.theme.TextSecondary
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentWorkspaceScreen(
    fileName: String,
    translateTo: String,
    isPdfFile: Boolean,
    initialContent: String,
    pages: PdfPages?,
    office: List<OfficePage>,
    wordFile: File?,
    onWordSaved: () -> Unit,
    onMakePdf: (sign: Boolean) -> Unit,
    message: String?,
    onMessage: (String?) -> Unit,
    canUndo: Boolean,
    onUndo: () -> Unit,
    canRedo: Boolean,
    onRedo: () -> Unit,
    loadBlocks: suspend (page: Int) -> List<TextBlock>,
    onChangeText: (page: Int, block: TextBlock, change: TextChange) -> Unit,
    onDeleteText: (page: Int, block: TextBlock) -> Unit,
    onPage: (page: Int, action: PageAction) -> Unit,
    loadPicture: suspend (Uri) -> Bitmap,
    startInPdfEdit: Boolean = false,
    startInEditMode: Boolean = false,
    openSignatureOnStart: Boolean = false,
    openTranslateOnStart: Boolean = false,
    autoStartTts: Boolean = false,
    openCompressOnStart: Boolean = false,
    ttsManager: DocumentTtsManager,
    translator: DocumentTranslator,
    onSaveAndConvertToPdf: (editedText: String, signature: Bitmap?, onSaved: () -> Unit) -> Unit,
    onStamp: (page: Int, fx: Float, fy: Float, stamp: Stamp) -> Unit,
    onCompressPdf: (CompressionLevel) -> Unit,
    onBack: () -> Unit
) {
    var documentText by remember(initialContent) { mutableStateOf(initialContent) }
    val context = LocalContext.current
    // a Word document is shown as real pages and edited on them
    val word = remember { wordFile?.let { f -> office.firstOrNull()?.takeIf { it.editor != null }?.let { page -> runCatching { WordPage(context, f, page) }.getOrNull() } } }
    var wordEdit by remember { mutableStateOf(word != null && startInEditMode) }
    var isEditing by remember { mutableStateOf(startInEditMode && word == null) }
    var showVisualPdfPages by remember { mutableStateOf((pages != null || office.isNotEmpty()) && !isEditing) }
    var sheet by remember { mutableIntStateOf(0) }
    var placing by remember { mutableStateOf<Stamp?>(null) } // waiting for a tap on the page
    var showAddText by remember { mutableStateOf(false) }
    var savedText by remember(initialContent) { mutableStateOf(initialContent) }
    var pdfEdit by remember { mutableStateOf(startInPdfEdit && pages != null) }
    var selected by remember { mutableStateOf<Pair<Int, TextBlock>?>(null) }
    var moving by remember { mutableStateOf<Pair<Int, TextBlock>?>(null) }
    var showEditText by remember { mutableStateOf(false) }
    var showFormat by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var askLeave by remember { mutableStateOf(false) }
    var textLanguage by remember { mutableStateOf<String?>(null) }
    val onOffice = office.isNotEmpty() && showVisualPdfPages && !isEditing
    val onPages = pages != null && showVisualPdfPages && !isEditing
    var showSignaturePad by remember { mutableStateOf(openSignatureOnStart) }
    var capturedSignature by remember { mutableStateOf<Bitmap?>(null) }
    var showTranslateDialog by remember { mutableStateOf(openTranslateOnStart) }
    var showCompressDialog by remember { mutableStateOf(openCompressOnStart) }
    var isTranslating by remember { mutableStateOf(false) }

    val isSpeaking by ttsManager.isSpeaking.collectAsState()
    val speechRate by ttsManager.speechRate.collectAsState()
    val ttsProgress by ttsManager.progressPercent.collectAsState()
    val voiceProblem by ttsManager.problem.collectAsState()
    val scope = rememberCoroutineScope()

    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try {
                placing = Stamp.Picture(loadPicture(uri))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("This picture could not be read.")
            }
        }
    }

    fun copyText(text: String) =
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("text", text))

    fun leave() { if (placing != null) placing = null else if (moving != null) moving = null else if (selected != null) selected = null else if (pdfEdit) pdfEdit = false else if (wordEdit && word?.changed == true) askLeave = true else if (wordEdit) { wordEdit = false; word?.edit(false) } else if (documentText != savedText) askLeave = true else onBack() }
    BackHandler { leave() }

    fun saveWord(then: () -> Unit) {
        val page = word ?: return
        page.save { problem ->
            if (problem != null) onMessage(problem) else {
                wordEdit = false
                page.edit(false)
                onWordSaved()
                then()
            }
        }
    }
    if (word != null) {
        LaunchedEffect(word.ready) { if (word.ready && wordEdit) word.edit(true) }
        LaunchedEffect(word.failed) { if (word.failed) { wordEdit = false; showVisualPdfPages = false; onMessage("This document is too big to show as pages, so only its text is shown.") } }
        val owner = LocalLifecycleOwner.current
        DisposableEffect(owner) {
            val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) word.saveQuietly() }
            owner.lifecycle.addObserver(watch)
            onDispose { owner.lifecycle.removeObserver(watch); word.close() }
        }
    }

    LaunchedEffect(voiceProblem) {
        voiceProblem?.let { onMessage(it); ttsManager.clearProblem() }
    }

    LaunchedEffect(autoStartTts, initialContent) {
        if (autoStartTts && initialContent.isNotBlank()) {
            ttsManager.startReading(initialContent)
        }
    }

    DisposableEffect(Unit) {
        onDispose { ttsManager.stop() }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(fileName, color = Color.White, fontSize = 16.sp, maxLines = 1)
                        if (capturedSignature != null) {
                            Text("Signature attached ✓", color = Color(0xFF34D399), fontSize = 11.sp)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { leave() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                actions = {
                    if (wordEdit && word != null) {
                        val look = word.look
                        IconButton(onClick = { word.run("undo") }, enabled = look.undo) { Icon(Icons.Rounded.Undo, contentDescription = "Undo", tint = if (look.undo) Color.White else Color(0xFF4B5563)) }
                        IconButton(onClick = { word.run("redo") }, enabled = look.redo) { Icon(Icons.Rounded.Redo, contentDescription = "Redo", tint = if (look.redo) Color.White else Color(0xFF4B5563)) }
                        TextButton(onClick = { if (word.changed) saveWord { onMessage("Saved.") } else leave() }) { Text(if (word.changed) "Save" else "Done", color = Color(0xFF34D399), fontWeight = FontWeight.Bold) }
                        return@TopAppBar
                    }
                    if (pdfEdit) {
                        IconButton(onClick = onUndo, enabled = canUndo) { Icon(Icons.Rounded.Undo, contentDescription = "Undo", tint = if (canUndo) Color.White else Color(0xFF4B5563)) }
                        IconButton(onClick = onRedo, enabled = canRedo) { Icon(Icons.Rounded.Redo, contentDescription = "Redo", tint = if (canRedo) Color.White else Color(0xFF4B5563)) }
                        IconButton(onClick = { zoom = if (zoom >= 3f) 1f else zoom + 1f }) { Icon(if (zoom >= 3f) Icons.Rounded.ZoomOut else Icons.Rounded.ZoomIn, contentDescription = "Zoom", tint = Color.White) }
                        IconButton(onClick = { pdfEdit = false; selected = null; placing = null; moving = null; zoom = 1f }) { Icon(Icons.Rounded.Check, contentDescription = "Done", tint = Color(0xFF34D399)) }
                        return@TopAppBar
                    }
                    // Feature 1: Listen To Documents Anywhere
                    IconButton(onClick = {
                        if (isSpeaking) ttsManager.stop()
                        else ttsManager.startReading(documentText, textLanguage)
                    }) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.Rounded.StopCircle else Icons.Rounded.Headphones,
                            contentDescription = "Listen",
                            tint = if (isSpeaking) Color(0xFF38BDF8) else Color.White
                        )
                    }

                    // Feature 6: Translate Documents Instantly
                    IconButton(onClick = { showTranslateDialog = true }) {
                        Icon(Icons.Rounded.Translate, contentDescription = "Translate", tint = Color.White)
                    }

                    // Compress PDF
                    if (isPdfFile) {
                        IconButton(onClick = { showCompressDialog = true }) {
                            Icon(Icons.Rounded.Compress, contentDescription = "Compress PDF", tint = Color.White)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceDark)
            )
        },
        bottomBar = {
            Column(modifier = Modifier.background(SurfaceDark).navigationBarsPadding()) {
                // Audio TTS Player Bar when listening
                if (isSpeaking) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF172554))
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = Color(0xFF38BDF8))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Reading aloud (${(ttsProgress * 100).toInt()}%)",
                                color = Color.White,
                                fontSize = 12.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1.0f, 1.25f, 1.5f).forEach { speed ->
                                FilterChip(
                                    selected = speechRate == speed,
                                    onClick = { ttsManager.setRate(speed) },
                                    label = { Text("${speed}x", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }

                if (wordEdit && word != null) {
                    WordEditBar(word)
                    return@Column
                }

                if (pdfEdit) {
                    val now = selected
                    PdfEditBar(
                        title = if (now != null) "\u201C${now.second.text.substringBefore('\n')}\u201D" else "Tap a text box to change it",
                        tools = if (now != null) listOf(
                            EditTool("Edit text", Icons.Rounded.Edit) { showEditText = true },
                            EditTool("Copy", Icons.Rounded.ContentCopy) { copyText(now.second.text); selected = null },
                            EditTool("Cut", Icons.Rounded.ContentCut) { copyText(now.second.text); selected = null; onDeleteText(now.first, now.second) },
                            EditTool("Bigger", Icons.Rounded.TextIncrease) { onChangeText(now.first, now.second, TextChange(scale = (now.second.sizePt + 1) / now.second.sizePt)) },
                            EditTool("Smaller", Icons.Rounded.TextDecrease) { if (now.second.sizePt > 4) onChangeText(now.first, now.second, TextChange(scale = (now.second.sizePt - 1) / now.second.sizePt)) },
                            EditTool("Format", Icons.Rounded.FormatColorText) { showFormat = true },
                            EditTool("Move", Icons.Rounded.OpenWith) { moving = now; placing = null },
                            EditTool("Delete", Icons.Rounded.DeleteOutline) { selected = null; onDeleteText(now.first, now.second) }
                        ) else listOf(
                            EditTool("Insert text", Icons.Rounded.TextFields) { showAddText = true },
                            EditTool("Insert picture", Icons.Rounded.AddPhotoAlternate) { pickPicture.launch("image/*") },
                            EditTool("Sign", Icons.Rounded.Draw) { showSignaturePad = true }
                        )
                    )
                    return@Column
                }

                // Bottom Action Bar: Unlimited Edit, Sign PDF, Edit & Convert in 1 Step
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (onPages) pdfEdit = true else if (word != null && !word.failed) { ttsManager.stop(); showVisualPdfPages = true; wordEdit = true; word.edit(true) } else { isEditing = !isEditing; showVisualPdfPages = false } },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            if (isEditing) Icons.Rounded.Visibility else Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (onPages) "Edit PDF" else if (word != null && !word.failed) "Edit" else if (isEditing) "Preview" else "Edit text", fontSize = 12.sp)
                    }

                    OutlinedButton(
                        // a signature goes on a page, so a formatted Office file becomes a PDF first
                        onClick = { if (onOffice) onMakePdf(true) else showSignaturePad = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Draw, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sign", fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            val text = documentText
                            if (onOffice) onMakePdf(false) else onSaveAndConvertToPdf(text, capturedSignature) { savedText = text; capturedSignature = null }
                        },
                        enabled = (onOffice || documentText.isNotBlank()) && !isTranslating,
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltBlue),
                        modifier = Modifier.weight(1.35f)
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (pages != null || (office.isNotEmpty() && !onOffice)) "Text to PDF" else "Save as PDF", fontSize = 12.sp)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            message?.let { msg ->
                Surface(
                    color = Color(0xFF1E3A5F),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(msg, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        if (canUndo && !pdfEdit) TextButton(onClick = onUndo) { Text("Undo", color = Color.White, fontSize = 12.sp) }
                        TextButton(onClick = { onMessage(null) }) {
                            Text("OK", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }

            if (placing != null || moving != null) {
                Row(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Tap the spot on the page", color = Color(0xFF34D399), fontSize = 14.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { placing = null; moving = null }) { Text("Cancel") }
                }
            }

            if (office.isNotEmpty() && !isEditing && !wordEdit) {
                LazyRow(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(office.size) { i ->
                        FilterChip(
                            selected = showVisualPdfPages && sheet == i,
                            onClick = { showVisualPdfPages = true; sheet = i },
                            label = { Text(if (word != null) "Pages" else office[i].name) }
                        )
                    }
                    item { FilterChip(selected = !showVisualPdfPages, onClick = { showVisualPdfPages = false }, label = { Text("Text only") }) }
                }
            }

            if (pages != null && !isEditing && !pdfEdit) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = showVisualPdfPages,
                        onClick = { showVisualPdfPages = true },
                        label = { Text("PDF Pages (${pages.count})") }
                    )
                    FilterChip(
                        selected = !showVisualPdfPages,
                        onClick = { showVisualPdfPages = false },
                        label = { Text("Text only") }
                    )
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // stays in place behind the text view, so that it keeps its spot and its edits
                if (word != null && !word.failed) {
                    AndroidView(factory = { word.view }, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)))
                    if (word.place.isNotEmpty()) Text(
                        word.place, color = Color.White, fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xB3000000)).padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                when {
                    isTranslating -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = CobaltBlue)
                            Spacer(Modifier.height(10.dp))
                            Text("Downloading language pack & translating...", color = TextSecondary, fontSize = 13.sp)
                        }
                    }

                    isEditing -> {
                        // Feature 4: Edit PDFs & Documents Faster & Without Any Limits
                        OutlinedTextField(
                            value = documentText,
                            onValueChange = { documentText = it },
                            modifier = Modifier.fillMaxSize(),
                            textStyle = LocalTextStyle.current.copy(color = Color(0xFF111827), lineHeight = 22.sp),
                            colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White, cursorColor = CobaltBlue)
                        )
                    }

                    onOffice && word != null -> {}

                    onOffice -> key(sheet) { OfficeView(office[sheet.coerceIn(office.indices)]) }

                    pages != null && showVisualPdfPages -> {
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                        val wide = maxWidth * zoom
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()).width(wide)
                        ) {
                            items(pages.count) { index ->
                                if (pdfEdit) PageTools(index, pages.count) { selected = null; onPage(index, it) }
                                PdfPageView(
                                    pages, index, zoom, pdfEdit, selected?.takeIf { it.first == index }?.second, loadBlocks,
                                    onFound = { block -> if (selected?.first == index) selected = block?.let { index to it } },
                                    onTap = { fx, fy, block ->
                                        val stamp = placing
                                        val move = moving
                                        when {
                                            stamp != null -> { placing = null; onStamp(index, fx, fy, stamp) }
                                            move != null -> {
                                                moving = null
                                                if (move.first != index) onMessage("Text can only be moved on its own page.")
                                                else onChangeText(index, move.second, TextChange(dx = fx - move.second.x - move.second.width / 2, dy = fy - move.second.y - move.second.height / 2))
                                            }
                                            pdfEdit -> selected = block?.let { index to it }
                                        }
                                    }
                                )
                            }
                        }
                        }
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White)
                                .padding(16.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = documentText.ifBlank { "No text found. If these are scanned pages, use Scan to Text." },
                                color = Color(0xFF111827),
                                fontSize = 14.sp,
                                lineHeight = 22.sp
                            )
                        }
                    }
                }
            }
        }
    }

    // Feature 3: Signature Pad Modal
    if (showSignaturePad) {
        SignaturePadDialog(
            onDismiss = { showSignaturePad = false },
            onSignatureCaptured = { sigBitmap ->
                showSignaturePad = false
                if (pages != null) {
                    isEditing = false
                    showVisualPdfPages = true
                    placing = Stamp.Signature(sigBitmap)
                } else {
                    capturedSignature = sigBitmap
                    onMessage("Signature ready. It goes at the end when you tap Save as PDF.")
                }
            }
        )
    }

    val chosen = selected
    if (showEditText && chosen != null) {
        EditTextDialog(chosen.second.text, onDismiss = { showEditText = false }) { words ->
            showEditText = false
            selected = null
            onChangeText(chosen.first, chosen.second, TextChange(text = words))
        }
    }
    if (showFormat && chosen != null) {
        FormatDialog(onDismiss = { showFormat = false }) { change -> showFormat = false; onChangeText(chosen.first, chosen.second, change) }
    }

    if (showAddText) {
        var words by remember { mutableStateOf("") }
        var size by remember { mutableFloatStateOf(12f) }
        AlertDialog(
            onDismissRequest = { showAddText = false },
            containerColor = SurfaceDark,
            title = { Text("Add text to the page", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = words, onValueChange = { words = it }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(9f to "Small", 12f to "Normal", 18f to "Large").forEach { (pt, name) ->
                            FilterChip(selected = size == pt, onClick = { size = pt }, label = { Text(name) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = words.isNotBlank(), onClick = { showAddText = false; placing = Stamp.Words(words.trim(), size) }) { Text("Place it") }
            },
            dismissButton = { TextButton(onClick = { showAddText = false }) { Text("Cancel") } }
        )
    }

    if (askLeave) {
        AlertDialog(
            onDismissRequest = { askLeave = false },
            containerColor = SurfaceDark,
            title = { Text(if (wordEdit) "Save your changes?" else "Leave without saving?", color = Color.White) },
            text = { Text(if (wordEdit) "Saving changes the Word file in Kaiyedu." else "Your text changes are not saved as a PDF yet.", color = TextSecondary) },
            confirmButton = { TextButton(onClick = { askLeave = false; if (wordEdit) saveWord { onBack() } else onBack() }) { Text(if (wordEdit) "Save" else "Leave") } },
            dismissButton = {
                Row {
                    if (wordEdit) TextButton(onClick = { askLeave = false; word?.discard(); onBack() }) { Text("Don't save") }
                    TextButton(onClick = { askLeave = false }) { Text("Keep editing") }
                }
            }
        )
    }

    // Feature 6: Instant Document Translator Dialog
    if (showTranslateDialog) {
        var sourceCode by remember { mutableStateOf(SpeechText.languageOf(documentText) ?: textLanguage ?: TranslateLanguage.ENGLISH) }
        var targetCode by remember { mutableStateOf(if (sourceCode != translateTo) translateTo else if (sourceCode == TranslateLanguage.ENGLISH) TranslateLanguage.TAMIL else TranslateLanguage.ENGLISH) }

        AlertDialog(
            onDismissRequest = { showTranslateDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Translate Document Instantly", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text("From", color = TextSecondary, fontSize = 13.sp)
                    LanguageChips(sourceCode) { sourceCode = it }
                    Text("To", color = TextSecondary, fontSize = 13.sp)
                    LanguageChips(targetCode) { targetCode = it }
                    Text("The first time, each language downloads about 30 MB. After that it works offline.", color = TextSecondary, fontSize = 12.sp)
                }
            },
            confirmButton = {
                Button(enabled = sourceCode != targetCode && documentText.isNotBlank(), onClick = {
                    showTranslateDialog = false
                    ttsManager.stop()
                    scope.launch {
                        isTranslating = true
                        showVisualPdfPages = false
                        try {
                            documentText = translator.translateText(documentText, sourceCode, targetCode)
                            textLanguage = targetCode
                            onMessage("Translated. Tap the PDF button to keep it.")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            onMessage("Could not translate. The first use of a language needs the internet.")
                        } finally {
                            isTranslating = false
                        }
                    }
                }) {
                    Text("Translate Now")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTranslateDialog = false }) { Text("Cancel") }
            }
        )
    }

    // PDF Compression Level Dialog
    if (showCompressDialog) {
        AlertDialog(
            onDismissRequest = { showCompressDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Compress PDF File Size", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompressionLevel.entries.forEach { level ->
                        Surface(
                            onClick = {
                                showCompressDialog = false
                                onCompressPdf(level)
                            },
                            color = Color(0xFF272A33),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(level.label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(level.description, color = TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showCompressDialog = false }) { Text("Cancel") }
            }
        )
    }
}


/** A formatted Word document or Excel sheet. Pinch to zoom, drag to move. */
@Composable
private fun OfficeView(page: OfficePage) {
    AndroidView(
        factory = { context -> OfficeWeb.create(context).also { OfficeWeb.load(it, page) } },
        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)),
        onRelease = { it.destroy() }
    )
}

/**
 * One page, drawn when it scrolls into view. While editing, a dashed box shows each block of text.
 * [onTap] gets the spot as fractions of the page, and the block there.
 */
@Composable
private fun PdfPageView(
    pages: PdfPages, index: Int, zoom: Float, editing: Boolean, selected: TextBlock?,
    loadBlocks: suspend (Int) -> List<TextBlock>, onFound: (TextBlock?) -> Unit, onTap: (Float, Float, TextBlock?) -> Unit
) {
    val picture by produceState<Bitmap?>(null, pages, index, zoom) {
        value = try {
            pages.render(index, if (zoom > 1f) 2000 else 1080) ?: value
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            value
        }
    }
    val chosen by rememberUpdatedState(selected)
    val found by rememberUpdatedState(onFound)
    val blocks by produceState(emptyList<TextBlock>(), pages, index, editing) {
        value = if (!editing) emptyList() else try {
            loadBlocks(index)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        // after a change the same words are still selected, in their new place
        chosen?.let { old -> found(value.filter { it.text == old.text }.minByOrNull { Math.abs(it.x - old.x) + Math.abs(it.y - old.y) }) }
    }
    val tap by rememberUpdatedState(onTap)
    val shown = picture
    if (shown == null) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.707f).background(Color.White), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = CobaltBlue)
        }
        return
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(shown.width.toFloat() / shown.height).pointerInput(pages) {
            detectTapGestures { spot ->
                val x = spot.x / size.width
                val y = spot.y / size.height
                // the smallest box near the finger, as boxes can overlap
                val near = blocks.filter { x > it.x - 0.015f && x < it.x + it.width + 0.015f && y > it.y - 0.01f && y < it.y + it.height + 0.01f }
                tap(x, y, near.minByOrNull { it.width * it.height })
            }
        }
    ) {
        Image(
            bitmap = remember(shown) { shown.asImageBitmap() },
            contentDescription = "Page ${index + 1}",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth()
        )
        if (editing) Canvas(Modifier.fillMaxSize()) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f)
            for (b in blocks) {
                val on = b == selected
                val pad = 4f
                drawRect(
                    color = CobaltBlue,
                    topLeft = Offset(b.x * size.width - pad, b.y * size.height - pad),
                    size = Size(b.width * size.width + 2 * pad, b.height * size.height + 2 * pad),
                    style = if (on) Stroke(width = 5f) else Stroke(width = 2f, pathEffect = dash)
                )
            }
        }
    }
}

@Composable
private fun LanguageChips(selected: String, onSelect: (String) -> Unit) {
    SupportedLanguage.ALL.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { lang ->
                FilterChip(
                    selected = selected == lang.code,
                    onClick = { onSelect(lang.code) },
                    label = { Text(lang.displayName, fontSize = 11.sp, maxLines = 1) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
