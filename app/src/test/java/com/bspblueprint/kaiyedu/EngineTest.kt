package com.bspblueprint.kaiyedu

import com.bspblueprint.kaiyedu.engine.CellFormat
import com.bspblueprint.kaiyedu.engine.CsvTable
import com.bspblueprint.kaiyedu.engine.OfficeText
import com.bspblueprint.kaiyedu.engine.WordHtml
import com.bspblueprint.kaiyedu.engine.PageGeometry
import com.bspblueprint.kaiyedu.engine.PageGeometry.PageBox
import com.bspblueprint.kaiyedu.engine.SpeechText
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EngineTest {
    private fun office(ending: String, vararg parts: Pair<String, String>): File {
        val file = File.createTempFile("test", ".$ending").apply { deleteOnExit() }
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, xml) in parts) { zip.putNextEntry(ZipEntry(name)); zip.write(xml.toByteArray()); zip.closeEntry() }
        }
        return file
    }

    @Test fun wordKeepsTablesInPlaceAndTamil() {
        val file = office("docx", "word/document.xml" to """<w:document xmlns:w="w"><w:body>
            <w:p><w:r><w:t>வணக்கம் &amp; hello</w:t></w:r></w:p>
            <w:tbl><w:tr><w:tc><w:p><w:r><w:t>A</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>₹5</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
            <w:p><w:del><w:r><w:t>gone</w:t></w:r></w:del><w:r><w:t>end</w:t></w:r></w:p></w:body></w:document>""")
        assertEquals("வணக்கம் & hello\nA  |  ₹5\nend", OfficeText.read(file))
    }

    @Test fun refusesEntityTricks() {
        val file = office("docx", "word/document.xml" to """<!DOCTYPE x [<!ENTITY a "b">]><x>&a;</x>""")
        assertTrue(runCatching { OfficeText.read(file) }.isFailure)
    }

    @Test fun speechNeverCutsWordsOrLosesText() {
        val text = (1..2000).joinToString(" ") { "word$it" + if (it % 9 == 0) "." else "" }
        val parts = SpeechText.split(text)
        assertTrue(parts.all { it.length <= 600 })
        assertEquals(text, parts.joinToString(" "))
        assertEquals(1500, SpeechText.split("x".repeat(1500)).sumOf { it.length })
    }

    @Test fun findsTheLanguage() {
        assertEquals("ta", SpeechText.languageOf("இது ஒரு PDF"))
        assertNull(SpeechText.languageOf("plain English"))
    }

    @Test fun stampStaysOnThePage() {
        assertArrayEquals(floatArrayOf(100f, 0f, 0f, 50f, 495f, 0f), PageGeometry.stampMatrix(PageBox(0f, 0f, 595f, 842f, 0), 1f, 1f, 100f, 50f), 0.01f)
    }

    private fun shown(format: String, value: Double) = CellFormat(format).number(value).text

    @Test fun numbersLookAsInExcel() {
        assertEquals("1,234,567.90", shown("#,##0.00", 1234567.895))
        assertEquals("12,34,567", shown("#,##,##0", 1234567.0))
        assertEquals("₹75,13,306", shown("[>=100000]\"₹\"##\\,##\\,##0;\"₹\"#,##0", 7513306.0))
        assertEquals("-5.3%", shown("0.0%", -0.0532))
        assertEquals("(1,200)", shown("#,##0;(#,##0)", -1200.0))
        assertEquals("FF0000", CellFormat("0;[Red]-0").number(-3.0).color)
        assertEquals("-", shown("0.00;-0.00;\"-\"", 0.0))
        assertEquals("0.3", shown("General", 0.1 + 0.2))
        assertEquals("1234567.891", shown("General", 1234567.891))
        assertEquals("1.23E+04", shown("0.00E+00", 12345.0))
        assertEquals("1.2M", shown("0.0,,\"M\"", 1234567.0))
        assertEquals("1 1/2", shown("# ?/?", 1.5))
    }

    @Test fun datesLookAsInExcel() {
        assertEquals("31-Dec-26", shown("dd-mmm-yy", 46387.0))
        assertEquals("09:05 PM", shown("hh:mm AM/PM", 21.0 / 24 + 5.0 / 1440))
        assertEquals("2026-12-31 06:30:00", shown("yyyy\\-mm\\-dd hh:mm:ss", 46387 + 6.5 / 24))
        assertEquals("30:00", shown("[h]:mm", 1.25))
    }

    @Test fun nothingInAFileBecomesCodeOnThePage() {
        val page = WordHtml.convert(office("docx", "word/document.xml" to """<w:document xmlns:w="w"><w:body><w:p><w:pPr><w:shd w:val="clear" w:fill="0;}x"/></w:pPr>
            <w:r><w:rPr><w:rFonts w:ascii="a';}&lt;/style&gt;"/></w:rPr><w:t>&lt;script&gt;x&lt;/script&gt;</w:t></w:r></w:p></w:body></w:document>"""))
        assertTrue("&lt;script&gt;" in page.html && "<script" !in page.html)
        assertEquals(1, Regex("</style").findAll(page.html).count())
        assertTrue("0;}x" !in page.html)
    }

    @Test fun pageBreaksStayWhereTheyAre() {
        fun order(body: String) = WordHtml.convert(office("docx", "word/document.xml" to """<w:document xmlns:w="w"><w:body>$body</w:body></w:document>""")).html
            .substringAfter("<body>").let { Regex("class=\"brk\"|One|Two").findAll(it).joinToString(" ") { m -> m.value.take(5) } }
        val page = """<w:br w:type="page"/>"""
        assertEquals("One class Two", order("<w:p><w:r><w:t>One</w:t></w:r></w:p><w:p><w:r>$page<w:t>Two</w:t></w:r></w:p>"))
        assertEquals("One class Two", order("<w:p><w:r><w:t>One</w:t>$page</w:r></w:p><w:p><w:r><w:t>Two</w:t></w:r></w:p>"))
        assertEquals("One class Two", order("<w:p><w:r><w:t>One</w:t></w:r></w:p><w:p><w:r>$page</w:r></w:p><w:p><w:r><w:t>Two</w:t></w:r></w:p>"))
    }

    @Test fun csvIsReadRight() {
        assertEquals(listOf(listOf("Name", "Note"), listOf("A, B", "say \"hi\"\nthere"), listOf("தமிழ்", "")), CsvTable.rows("Name,Note\r\n\"A, B\",\"say \"\"hi\"\"\nthere\"\r\nதமிழ்,\r\n"))
        assertEquals(listOf("1,5", "2"), CsvTable.rows("a;b\n1,5;2")[1])
        assertEquals(listOf("x", "y"), CsvTable.rows("sep=|\nx|y")[0])
        assertEquals("é", CsvTable.decode(byteArrayOf(0xE9.toByte())))
        assertEquals("₹", CsvTable.decode("\uFEFF₹".toByteArray()))
        val html = CsvTable.convert("t", "a,<script>\n1,-2.50".toByteArray()).html
        assertTrue("&lt;script&gt;" in html && "<td class=\"n\">-2.50" in html)
    }
}
