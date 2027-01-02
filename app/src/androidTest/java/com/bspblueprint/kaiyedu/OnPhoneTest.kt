package com.bspblueprint.kaiyedu

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.kaiyedu.domain.model.CompressionLevel
import com.bspblueprint.kaiyedu.engine.OfficeParserEngine
import com.bspblueprint.kaiyedu.engine.PdfPages
import com.bspblueprint.kaiyedu.engine.PdfProcessorEngine
import com.bspblueprint.kaiyedu.engine.Stamp
import com.bspblueprint.kaiyedu.engine.TextChange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Runs on a virtual phone, with the real Android and PDF code. */
@RunWith(AndroidJUnit4::class)
class OnPhoneTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val engine = PdfProcessorEngine(context)
    private fun file(name: String) = File(context.cacheDir, name).apply { delete() }

    private fun red(bitmap: Bitmap, fx: Float, fy: Float): Boolean {
        val c = bitmap.getPixel((fx * (bitmap.width - 1)).toInt(), (fy * (bitmap.height - 1)).toInt())
        return Color.red(c) > 200 && Color.green(c) < 80
    }

    @Test fun signingKeepsThePageAndLandsOnTheTap() = runBlocking {
        val original = file("a.pdf")
        engine.createPdfFromText("Invoice number 4471\n".repeat(120), original)
        val signature = Bitmap.createBitmap(300, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val signed = file("b.pdf")
        engine.stampPdf(original, signed, 1, 0.5f, 0.75f, Stamp.Signature(signature))
        assertEquals(engine.extractText(original), engine.extractText(signed))
        val pages = PdfPages.open(signed)
        assertEquals(PdfPages.open(original).count, pages.count)
        assertTrue(red(pages.render(1)!!, 0.5f, 0.75f))
        assertTrue(!red(pages.render(0)!!, 0.5f, 0.75f))
    }

    @Test fun tamilTextIsDrawn() = runBlocking {
        val out = file("ta.pdf")
        engine.createPdfFromText("வணக்கம் தமிழ் ₹500", out)
        val page = PdfPages.open(out).render(0)!!
        val dark = (0 until page.width).sumOf { x -> (0 until 200).count { y -> Color.red(page.getPixel(x, y)) < 100 } }
        assertTrue("only $dark dark points", dark > 300)
    }

    @Test fun compressionMakesPhotosSmaller() = runBlocking {
        val photo = file("p.png")
        val noise = Bitmap.createBitmap(1800, 1200, Bitmap.Config.ARGB_8888)
        val random = Random(1)
        Canvas(noise).apply { repeat(4000) { drawCircle(random.nextInt(1800).toFloat(), random.nextInt(1200).toFloat(), 30f, android.graphics.Paint().apply { color = random.nextInt() or (0xFF shl 24) }) } }
        photo.outputStream().use { noise.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val pdf = file("p.pdf")
        assertEquals(1, engine.convertImagesToPdf(listOf(Uri.fromFile(photo)), pdf))
        val small = file("s.pdf")
        assertTrue(engine.compressPdf(pdf, small, CompressionLevel.EXTREME))
        assertTrue(small.length() < pdf.length() * 0.7)
        assertEquals(1, PdfPages.open(small).count)
    }

    @Test fun aFormattedWordFileKeepsItsLookAsPdf() = runBlocking {
        val word = file("look.docx")
        ZipOutputStream(word.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write("""<w:document xmlns:w="w"><w:body><w:p><w:pPr><w:shd w:val="clear" w:fill="FF0000"/></w:pPr><w:r><w:rPr><w:sz w:val="96"/></w:rPr><w:t>Title தமிழ்</w:t></w:r></w:p>
                <w:p><w:r><w:br w:type="page"/><w:t>Second</w:t></w:r></w:p></w:body></w:document>""".toByteArray())
            zip.closeEntry()
        }
        val look = OfficeParserEngine().formatted(word)
        val one = file("look.pdf")
        engine.officeToPdf(look, one)
        val pages = PdfPages.open(one)
        assertEquals(2, pages.count)
        val first = pages.render(0)!!
        val rows = (0 until first.height).filter { Color.red(first.getPixel(first.width * 8 / 10, it)) > 200 && Color.green(first.getPixel(first.width * 8 / 10, it)) < 80 }
        assertTrue("red rows ${rows.firstOrNull()}..${rows.lastOrNull()} of ${first.height}", rows.size > 40)
        // one inch from the top and from the left, as in the document
        assertEquals(72f / 842, rows.first().toFloat() / first.height, 0.01f)
        val left = (0 until first.width).first { Color.red(first.getPixel(it, rows[3])) > 200 && Color.green(first.getPixel(it, rows[3])) < 80 }
        assertEquals(72f / 595, left.toFloat() / first.width, 0.01f)
        assertTrue(!red(pages.render(0)!!, 0.5f, 0.5f))
        assertTrue("Second" in engine.extractText(one))
        // a workbook prints each sheet and joins them
        val both = file("both.pdf")
        engine.officeToPdf(look + look, both)
        assertEquals(4, PdfPages.open(both).count)
    }

    @Test fun textInAPdfCanBeChanged() = runBlocking {
        val original = file("t.pdf")
        engine.createPdfFromText("Total charges 713.00\n\n\n\nOther line", original)
        val found = engine.textBlocks(original, 0)
        assertTrue("found only $found", found.any { "713.00" in it.text })
        val block = found.first { "713.00" in it.text }
        val changed = file("t2.pdf")
        engine.changeText(original, changed, 0, block.id, TextChange(text = block.text.replace("713.00", "₹842.50 மொத்தம்")))
        val text = engine.extractText(changed)
        assertTrue(text, "842.50" in text && "713" !in text && "Other line" in text)
        // and again, now that it is written with the phone's font
        val again = engine.textBlocks(changed, 0).first { "842.50" in it.text }
        val red = file("t3.pdf")
        engine.changeText(changed, red, 0, again.id, TextChange(scale = 2f, color = 0xFF0000, bold = true))
        assertTrue(engine.textBlocks(red, 0).any { "842.50" in it.text && it.height > again.height * 1.5f })
        val gone = file("t4.pdf")
        engine.deleteText(original, gone, 0, block.id)
        assertTrue("Total" !in engine.extractText(gone))
    }

    @Test fun pagesCanBeMovedTurnedAndDeleted() = runBlocking {
        val three = file("3.pdf")
        engine.createPdfFromText((1..120).joinToString("\n") { "line $it" }, three)
        val count = PdfPages.open(three).count
        val moved = file("m.pdf")
        engine.movePage(three, moved, 1, up = true)
        assertTrue(engine.textBlocks(moved, 1).any { "line 1\n" in it.text })
        val less = file("d.pdf")
        engine.deletePage(moved, less, 0)
        assertEquals(count - 1, PdfPages.open(less).count)
        val turned = file("r.pdf")
        engine.turnPage(less, turned, 0)
        val page = PdfPages.open(turned).render(0)!!
        assertTrue(page.width > page.height)
    }

    private fun shared(file: File) = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)

    @Test fun otherAppsOfferKaiyeduForItsFiles() {
        val office = "application/vnd.openxmlformats-officedocument."
        for (type in listOf("application/pdf", office + "wordprocessingml.document", office + "spreadsheetml.sheet", office + "presentationml.presentation", "text/csv", "text/comma-separated-values", "text/plain")) {
            for (intent in listOf(Intent(Intent.ACTION_VIEW).setDataAndType(shared(File(context.cacheDir, "x")), type), Intent(Intent.ACTION_SEND).setType(type))) {
                val found = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }
                assertTrue("${intent.action} $type: $found", context.packageName in found)
            }
        }
    }

    @Test fun aFileFromAnotherAppIsOpened() {
        val name = "sent_${System.nanoTime()}.csv"
        val csv = file(name).apply { writeText("Name,Amount\nமுருகன்,₹500\n") }
        val open = Intent(Intent.ACTION_VIEW).setDataAndType(shared(csv), "text/csv").setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val screen = InstrumentationRegistry.getInstrumentation().startActivitySync(open)
        val copy = File(context.filesDir, "documents/$name")
        for (i in 1..100) { if (copy.exists()) break; Thread.sleep(200) }
        assertTrue(copy.exists() && copy.readText() == csv.readText())
        Thread.sleep(2000) // the table is drawn; a crash here fails the run
        assertTrue(!screen.isFinishing)
        screen.finish()
    }

    // ---- a person editing a Word document ----

    private val phone = InstrumentationRegistry.getInstrumentation()

    private fun find(node: AccessibilityNodeInfo?, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (node == null || match(node)) return node
        for (i in 0 until node.childCount) find(node.getChild(i), match)?.let { return it }
        return null
    }

    private fun wait(what: String, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        repeat(60) {
            find(phone.uiAutomation.rootInActiveWindow, match)?.let { return it }
            Thread.sleep(500)
        }
        throw AssertionError("not on the screen: $what")
    }

    private fun tap(x: Float, y: Float) {
        val at = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) phone.sendPointerSync(MotionEvent.obtain(at, SystemClock.uptimeMillis(), action, x, y, 0))
    }

    private fun press(name: String) {
        val place = Rect().also { wait(name) { n -> n.text?.toString() == name || n.contentDescription?.toString() == name }.getBoundsInScreen(it) }
        tap(place.exactCenterX(), place.exactCenterY())
        Thread.sleep(800)
    }

    @Test fun aWordDocumentIsEditedOnItsPages() {
        val name = "edit_${System.nanoTime()}.docx"
        val word = file(name)
        ZipOutputStream(word.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            val body = (1..60).joinToString("") { "<w:p><w:r><w:rPr><w:sz w:val=\"44\"/></w:rPr><w:t>Line $it of the report</w:t></w:r></w:p>" }
            zip.write("<w:document xmlns:w=\"w\"><w:body>$body</w:body></w:document>".toByteArray())
            zip.closeEntry()
        }
        val open = Intent(Intent.ACTION_VIEW).setDataAndType(shared(word), "application/vnd.openxmlformats-officedocument.wordprocessingml.document").setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val screen = phone.startActivitySync(open)
        val count = wait("the page count") { it.text?.matches(Regex("1 of \\d+")) == true }.text.toString()
        assertTrue(count, count.substringAfter("of ").toInt() in 2..6)
        press("Edit")
        // the paper begins an inch below its edge: this is on the first line
        val paper = Rect().also { wait("the page") { n -> n.className == "android.webkit.WebView" }.getBoundsInScreen(it) }
        tap(paper.left + paper.width() * 0.3f, paper.top + paper.width() * 0.145f)
        Thread.sleep(1500)
        press("Bold")
        phone.sendStringSync("Typed here")
        Thread.sleep(1000)
        press("Save")
        wait("the saved message") { it.text?.toString() == "Saved." }
        val copy = File(context.filesDir, "documents/$name")
        val xml = java.util.zip.ZipFile(copy).use { it.getInputStream(it.getEntry("word/document.xml")).readBytes().decodeToString() }
        assertTrue(xml.take(900), Regex("<w:b w:val=\"1\"/>(?:(?!</w:r>).)*Typed here").containsMatchIn(xml))
        assertTrue("Line 60 of the report" in xml)
        screen.finish()
    }
}
