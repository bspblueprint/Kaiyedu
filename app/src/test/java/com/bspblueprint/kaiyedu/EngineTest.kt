package com.bspblueprint.kaiyedu

import com.bspblueprint.kaiyedu.engine.OfficeText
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
}
