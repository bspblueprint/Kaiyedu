package com.bspblueprint.kaiyedu.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.print.PagePrinter
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.bspblueprint.kaiyedu.domain.model.CompressionLevel
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Something the person puts on a page of an existing PDF by tapping the spot. */
sealed interface Stamp {
    data class Signature(val bitmap: Bitmap) : Stamp
    data class Picture(val bitmap: Bitmap) : Stamp
    data class Words(val text: String, val sizePt: Float = 12f) : Stamp
}

class PdfProcessorEngine(private val context: Context) {

    private fun open(file: File): PDDocument = try {
        PDDocument.load(file)
    } catch (e: InvalidPasswordException) {
        throw IOException("This PDF is locked with a password, which the app can't open yet.")
    }

    /** Writes through a temporary file, so a failure never leaves a broken or empty PDF behind. */
    private fun writeSafely(target: File, write: (File) -> Unit) {
        val temp = File.createTempFile("pdf", ".tmp", context.cacheDir)
        try {
            write(temp)
            temp.copyTo(target, overwrite = true)
        } finally {
            temp.delete()
        }
    }

    /** The PDF's own text; empty for scanned pages. */
    suspend fun extractText(pdfFile: File): String = withContext(Dispatchers.IO) {
        open(pdfFile).use { PDFTextStripper().getText(it).trim() }
    }

    /**
     * Shrinks the pictures inside a PDF: large ones are scaled down and saved as JPEG.
     * Returns false, and writes nothing, if that would not make the file smaller.
     */
    suspend fun compressPdf(inputFile: File, outputFile: File, level: CompressionLevel): Boolean = withContext(Dispatchers.IO) {
        val temp = File.createTempFile("compress", ".pdf", context.cacheDir)
        try {
            open(inputFile).use { document ->
                if (document.isEncrypted) throw IOException("This PDF is protected against changes.")
                val done = HashMap<COSBase, PDImageXObject?>()
                val seen = HashSet<COSBase>()
                for (page in document.pages) page.resources?.let { shrinkImages(document, it, level, done, seen) }
                document.save(temp)
            }
            val smaller = temp.length() < inputFile.length()
            if (smaller) temp.copyTo(outputFile, overwrite = true)
            smaller
        } finally {
            temp.delete()
        }
    }

    private fun shrinkImages(
        document: PDDocument, resources: PDResources, level: CompressionLevel,
        done: HashMap<COSBase, PDImageXObject?>, seen: HashSet<COSBase>
    ) {
        if (!seen.add(resources.cosObject)) return
        for (name in resources.xObjectNames.toList()) {
            val item = runCatching { resources.getXObject(name) }.getOrNull() ?: continue
            if (item is PDFormXObject) {
                item.resources?.let { shrinkImages(document, it, level, done, seen) }
            } else if (item is PDImageXObject) {
                // the same logo on every page is converted once and stays shared
                if (item.cosObject !in done) done[item.cosObject] = shrink(document, item, level)
                val smaller = done[item.cosObject]
                if (smaller != null) resources.put(name, smaller)
            }
        }
    }

    private fun shrink(document: PDDocument, image: PDImageXObject, level: CompressionLevel): PDImageXObject? {
        // black-and-white scans are already tiny, and masks are not pictures
        if (image.isStencil || image.bitsPerComponent == 1 || image.cosObject.getDictionaryObject(COSName.MASK) != null) return null
        return try {
            val original = image.opaqueImage ?: return null
            val scale = min(1f, level.maxSide.toFloat() / max(original.width, original.height))
            val scaled = if (scale == 1f) original else Bitmap.createScaledBitmap(
                original, max(1, (original.width * scale).toInt()), max(1, (original.height * scale).toInt()), true
            )
            val bytes = ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, (level.jpegQuality * 100).toInt(), it) }.toByteArray()
            if (bytes.size >= (image.cosObject as COSStream).length) return null
            JPEGFactory.createFromByteArray(document, bytes).also { new ->
                // keep the transparency of logos and signatures
                image.cosObject.getDictionaryObject(COSName.SMASK)?.let { new.cosObject.setItem(COSName.SMASK, it) }
            }
        } catch (e: Exception) {
            null // a picture type that can't be read stays as it is
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /** Features 3 and 4: puts a signature or text on an existing page. Everything already on the page stays. */
    suspend fun stampPdf(inputFile: File, outputFile: File, pageIndex: Int, fx: Float, fy: Float, stamp: Stamp) = withContext(Dispatchers.IO) {
        writeSafely(outputFile) { temp ->
            open(inputFile).use { document ->
                if (document.isEncrypted) throw IOException("This PDF is protected against changes.")
                val page = document.getPage(pageIndex)
                val crop = page.cropBox
                val box = PageGeometry.PageBox(crop.lowerLeftX, crop.lowerLeftY, crop.width, crop.height, page.rotation)
                val bitmap: Bitmap
                val width: Float
                when (stamp) {
                    is Stamp.Signature -> {
                        bitmap = stamp.bitmap
                        width = min(150f, box.shownWidth * 0.4f)
                    }
                    is Stamp.Picture -> {
                        bitmap = stamp.bitmap
                        width = min(bitmap.width.toFloat(), box.shownWidth * 0.45f)
                    }
                    is Stamp.Words -> {
                        bitmap = drawWords(stamp, box.shownWidth * 0.9f)
                        width = bitmap.width / WORDS_SCALE
                    }
                }
                val m = PageGeometry.stampMatrix(box, fx, fy, width, width * bitmap.height / bitmap.width)
                val image = if (bitmap.hasAlpha()) LosslessFactory.createFromImage(document, bitmap) else {
                    JPEGFactory.createFromByteArray(document, ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray())
                }
                PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
                    it.drawImage(image, Matrix(m[0], m[1], m[2], m[3], m[4], m[5]))
                }
                document.save(temp)
            }
        }
    }

    /** Opens the PDF, changes one thing and saves it. */
    private suspend fun edit(inputFile: File, outputFile: File, change: (PDDocument) -> Unit) = withContext(Dispatchers.IO) {
        writeSafely(outputFile) { temp ->
            open(inputFile).use { document ->
                if (document.isEncrypted) throw IOException("This PDF is protected against changes.")
                change(document)
                document.save(temp)
            }
        }
    }

    /** The text on a page that can be changed. Scanned pages have none. */
    suspend fun textBlocks(file: File, pageIndex: Int): List<TextBlock> = withContext(Dispatchers.IO) {
        open(file).use { PdfTextEditor(it, it.getPage(pageIndex), PhoneTextDrawer).blocks() }
    }

    suspend fun changeText(inputFile: File, outputFile: File, pageIndex: Int, block: Int, change: TextChange) =
        edit(inputFile, outputFile) { PdfTextEditor(it, it.getPage(pageIndex), PhoneTextDrawer).change(block, change) }

    suspend fun deleteText(inputFile: File, outputFile: File, pageIndex: Int, block: Int) =
        edit(inputFile, outputFile) { PdfTextEditor(it, it.getPage(pageIndex), PhoneTextDrawer).delete(block) }

    suspend fun turnPage(inputFile: File, outputFile: File, pageIndex: Int) =
        edit(inputFile, outputFile) { it.getPage(pageIndex).apply { rotation = (rotation + 90) % 360 } }

    suspend fun deletePage(inputFile: File, outputFile: File, pageIndex: Int) =
        edit(inputFile, outputFile) { it.removePage(pageIndex) }

    suspend fun movePage(inputFile: File, outputFile: File, pageIndex: Int, up: Boolean) = edit(inputFile, outputFile) { document ->
        val page = document.getPage(pageIndex)
        // a page can take these from its place in the file, so write them on the page itself before it moves
        page.resources = page.resources
        page.mediaBox = page.mediaBox
        page.cropBox = page.cropBox
        page.rotation = page.rotation
        document.pages.remove(page)
        if (up) document.pages.insertBefore(page, document.getPage(pageIndex - 1)) else document.pages.insertAfter(page, document.getPage(pageIndex))
    }

    /** A picture from the phone, the right way up and not larger than a page needs. */
    suspend fun loadPicture(uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = 1600f / max(info.size.width, info.size.height)
                if (scale < 1) decoder.setTargetSize(max(1, (info.size.width * scale).toInt()), max(1, (info.size.height * scale).toInt()))
            }
        } catch (e: IOException) {
            throw IOException("This picture could not be read.")
        }
    }

    /** Drawn with the phone's own fonts, so Tamil, Hindi and the rupee sign come out right. */
    private fun drawWords(words: Stamp.Words, maxWidthPt: Float): Bitmap {
        val paint = textPaint(words.sizePt * WORDS_SCALE)
        val widest = words.text.lines().maxOf { Layout.getDesiredWidth(it, paint) }
        val width = ceil(min(widest + 2, maxWidthPt * WORDS_SCALE)).toInt().coerceAtLeast(1)
        val layout = layout(words.text, paint, width)
        return Bitmap.createBitmap(width, layout.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { layout.draw(Canvas(it)) }
    }

    private fun textPaint(size: Float) = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { textSize = size; color = Color.BLACK }

    private fun layout(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setLineSpacing(0f, 1.25f).build()

    /** Feature 5: turns text into an A4 PDF, in any language the phone can show, with an optional signature at the end. */
    suspend fun createPdfFromText(content: String, outputFile: File, signatureBitmap: Bitmap? = null) = withContext(Dispatchers.IO) {
        writeSafely(outputFile) { temp ->
            val pdf = PdfDocument()
            try {
                val textWidth = A4_WIDTH - 2 * MARGIN
                val textHeight = A4_HEIGHT - 2 * MARGIN
                val layout = layout(content.replace("\t", "    "), textPaint(11.5f), textWidth)
                var number = 1
                var line = 0
                var room = textHeight
                fun page(draw: (Canvas) -> Unit) {
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, number++).create())
                    draw(page.canvas)
                    pdf.finishPage(page)
                }
                fun sign(canvas: Canvas, top: Float) {
                    val bitmap = signatureBitmap ?: return
                    val right = (A4_WIDTH - MARGIN).toFloat()
                    canvas.drawBitmap(bitmap, null, RectF(right - 150, top, right, top + 150f * bitmap.height / bitmap.width), null)
                }
                val signatureHeight = signatureBitmap?.let { 150 * it.height / it.width + 16 } ?: 0
                var signed = signatureBitmap == null
                while (line < layout.lineCount) {
                    val first = line
                    val top = layout.getLineTop(first)
                    while (line < layout.lineCount && (line == first || layout.getLineBottom(line) - top <= textHeight)) line++
                    val bottom = layout.getLineBottom(line - 1)
                    room = textHeight - (bottom - top)
                    val last = line == layout.lineCount
                    page { canvas ->
                        canvas.save()
                        canvas.translate(MARGIN.toFloat(), (MARGIN - top).toFloat())
                        canvas.clipRect(0, top, textWidth, bottom)
                        layout.draw(canvas)
                        canvas.restore()
                        if (last && !signed && room >= signatureHeight) {
                            sign(canvas, (MARGIN + bottom - top + 16).toFloat())
                            signed = true
                        }
                    }
                }
                if (!signed) page { sign(it, MARGIN.toFloat()) }
                temp.outputStream().use(pdf::writeTo)
            } finally {
                pdf.close()
            }
        }
    }

    /** Saves a formatted Word document, or all sheets of a workbook, as one PDF. */
    suspend fun officeToPdf(pages: List<OfficePage>, outputFile: File) {
        val parts = pages.map { File.createTempFile("page", ".pdf", context.cacheDir) }
        try {
            pages.zip(parts).forEach { (page, file) -> PagePrinter.save(context, page, file) }
            withContext(Dispatchers.IO) {
                if (parts.size == 1) parts[0].copyTo(outputFile, overwrite = true)
                else writeSafely(outputFile) { temp ->
                    val merger = PDFMergerUtility()
                    parts.forEach { merger.addSource(it) }
                    merger.destinationFileName = temp.path
                    merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
                }
            }
        } finally {
            parts.forEach { it.delete() }
        }
    }

    /** Puts each photo or scan on its own page. Returns how many could be read. */
    suspend fun convertImagesToPdf(imageUris: List<Uri>, outputFile: File): Int = withContext(Dispatchers.IO) {
        var added = 0
        writeSafely(outputFile) { temp ->
            PDDocument().use { document ->
                for (uri in imageUris) {
                    // ImageDecoder turns photos the right way up; BitmapFactory leaves them sideways
                    val bitmap = runCatching {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            val scale = 2400f / max(info.size.width, info.size.height)
                            if (scale < 1) decoder.setTargetSize(max(1, (info.size.width * scale).toInt()), max(1, (info.size.height * scale).toInt()))
                        }
                    }.getOrNull() ?: continue
                    val flat = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                    Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
                    val bytes = ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
                    val long = A4_HEIGHT.toFloat() / max(flat.width, flat.height)
                    val page = com.tom_roush.pdfbox.pdmodel.PDPage(
                        com.tom_roush.pdfbox.pdmodel.common.PDRectangle(flat.width * long, flat.height * long)
                    )
                    document.addPage(page)
                    val image = JPEGFactory.createFromByteArray(document, bytes)
                    PDPageContentStream(document, page).use { it.drawImage(image, 0f, 0f, page.mediaBox.width, page.mediaBox.height) }
                    bitmap.recycle()
                    flat.recycle()
                    added++
                }
                if (added == 0) throw IOException("None of the pictures could be read.")
                document.save(temp)
            }
        }
        added
    }

    private companion object {
        const val A4_WIDTH = 595
        const val A4_HEIGHT = 842
        const val MARGIN = 48
        const val WORDS_SCALE = 4f
    }
}
