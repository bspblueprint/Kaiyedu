package com.bspblueprint.kaiyedu.engine

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDateTime
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory

/**
 * Reads the text of .docx, .xlsx and .pptx files. They are zip files of XML, and this uses only the zip and
 * XML readers that Android has. (Apache POI needs javax.xml.stream and java.awt, which Android does not have.)
 */
object OfficeText {
    private const val MAX_PART = 64L * 1024 * 1024

    fun read(file: File): String = ZipFile(file).use { zip ->
        when (file.extension.lowercase()) {
            "docx" -> flowText(zip, "word/document.xml")
            "pptx" -> targets(zip, "ppt/presentation.xml", "sldId")
                .mapIndexed { i, (_, part) -> "--- SLIDE ${i + 1} ---\n" + flowText(zip, part) }
                .joinToString("\n\n")
            "xlsx" -> workbook(zip)
            else -> throw IOException("Unsupported Office file")
        }
    }.trim()

    private fun parse(zip: ZipFile, part: String, handler: DefaultHandler) {
        val entry = zip.getEntry(part) ?: throw IOException("The file is damaged: $part is missing")
        BufferedInputStream(Limited(zip.getInputStream(entry))).use { input ->
            // Office files never carry a DTD; refusing one blocks "entity" tricks in hostile files
            input.mark(8192)
            val head = ByteArray(4096)
            val n = input.read(head)
            input.reset()
            if (n > 0 && String(head, 0, n, Charsets.ISO_8859_1).replace("\u0000", "").contains("<!DOCTYPE")) {
                throw IOException("The file is not a valid Office document")
            }
            SAXParserFactory.newInstance().newSAXParser().parse(input, handler)
        }
    }

    private class Limited(private val inner: InputStream) : InputStream() {
        private var count = 0L
        private fun add(n: Int): Int {
            if (n > 0) count += n
            if (count > MAX_PART) throw IOException("The document is too large to open")
            return n
        }
        override fun read(): Int = inner.read().also { if (it >= 0) add(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = add(inner.read(b, off, len))
        override fun close() = inner.close()
    }

    private abstract class Handler : DefaultHandler() {
        final override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) = start(qName.substringAfter(':'), a)
        final override fun endElement(uri: String?, localName: String?, qName: String) = end(qName.substringAfter(':'))
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
        abstract fun start(tag: String, a: Attributes)
        abstract fun end(tag: String)
    }

    /** Word and PowerPoint use the same short tag names: p(aragraph), t(ext), br, tab, tr (row), tc (cell). */
    private fun flowText(zip: ZipFile, part: String): String {
        val out = StringBuilder()
        parse(zip, part, object : Handler() {
            val line = StringBuilder()
            val rows = ArrayDeque<MutableList<String>>()
            val cells = ArrayDeque<StringBuilder>()
            var inText = false
            var skip = 0

            override fun start(tag: String, a: Attributes) {
                if (skip > 0 || tag == "Fallback" || tag == "del") { skip++; return }
                when (tag) {
                    "t" -> inText = true
                    "tab" -> if (a.length == 0) line.append("    ")
                    "br", "cr" -> line.append('\n')
                    "tr" -> rows.addLast(mutableListOf())
                    "tc" -> cells.addLast(StringBuilder())
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inText && skip == 0) line.append(ch, start, length)
            }

            override fun end(tag: String) {
                if (skip > 0) { skip--; return }
                when (tag) {
                    "t" -> inText = false
                    "p" -> {
                        val cell = cells.lastOrNull()
                        if (cell == null) out.append(line).append('\n')
                        else if (line.isNotBlank()) { if (cell.isNotEmpty()) cell.append(' '); cell.append(line.toString().replace('\n', ' ').trim()) }
                        line.setLength(0)
                    }
                    "tc" -> { val text = cells.removeLast().toString(); rows.lastOrNull()?.add(text) }
                    "tr" -> {
                        val row = rows.removeLast().joinToString("  |  ")
                        val cell = cells.lastOrNull()
                        if (cell == null) out.append(row).append('\n') else cell.append(' ').append(row)
                    }
                }
            }
        })
        return out.toString().replace(Regex("\n{3,}"), "\n\n").trim()
    }

    /** The parts that [main] lists in its [tag] elements (slides or sheets), in the order the person sees them. */
    private fun targets(zip: ZipFile, main: String, tag: String): List<Pair<String, String>> {
        val base = main.substringBeforeLast('/')
        val links = HashMap<String, String>()
        parse(zip, "$base/_rels/${main.substringAfterLast('/')}.rels", object : Handler() {
            override fun start(tag: String, a: Attributes) {
                if (tag == "Relationship") links[a.getValue("Id") ?: return] = a.getValue("Target") ?: return
            }
            override fun end(tag: String) {}
        })
        val found = mutableListOf<Pair<String, String>>()
        parse(zip, main, object : Handler() {
            override fun start(name: String, a: Attributes) {
                if (name != tag) return
                val link = (0 until a.length).firstOrNull { a.getQName(it).endsWith(":id") }?.let(a::getValue)
                val target = links[link] ?: return
                found += (a.getValue("name") ?: "") to if (target.startsWith("/")) target.drop(1) else "$base/$target"
            }
            override fun end(name: String) {}
        })
        return found
    }

    private fun workbook(zip: ZipFile): String {
        val shared = mutableListOf<String>()
        if (zip.getEntry("xl/sharedStrings.xml") != null) parse(zip, "xl/sharedStrings.xml", object : Handler() {
            val s = StringBuilder(); var inText = false; var phonetic = false
            override fun start(tag: String, a: Attributes) { when (tag) { "si" -> s.setLength(0); "rPh" -> phonetic = true; "t" -> inText = !phonetic } }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (inText) s.append(ch, start, length) }
            override fun end(tag: String) { when (tag) { "t" -> inText = false; "rPh" -> phonetic = false; "si" -> shared += s.toString() } }
        })

        val dateStyles = mutableSetOf<Int>()
        if (zip.getEntry("xl/styles.xml") != null) parse(zip, "xl/styles.xml", object : Handler() {
            val dateFormats = ((14..22) + (45..47)).toMutableSet(); var inCells = false; var index = 0
            override fun start(tag: String, a: Attributes) {
                when (tag) {
                    "numFmt" -> {
                        val code = (a.getValue("formatCode") ?: "").replace(Regex("\"[^\"]*\"|\\[[^\\]]*\\]|\\\\."), "")
                        if (code.any { it in "dDyYhH" }) a.getValue("numFmtId")?.toIntOrNull()?.let(dateFormats::add)
                    }
                    "cellXfs" -> inCells = true
                    "xf" -> if (inCells) { if (a.getValue("numFmtId")?.toIntOrNull() in dateFormats) dateStyles += index; index++ }
                }
            }
            override fun end(tag: String) { if (tag == "cellXfs") inCells = false }
        })

        return targets(zip, "xl/workbook.xml", "sheet").filter { "/worksheets/" in it.second }.joinToString("\n\n") { (name, part) ->
            val out = StringBuilder("=== SHEET: $name ===\n")
            parse(zip, part, object : Handler() {
                val row = sortedMapOf<Int, String>()
                val value = StringBuilder(); var inValue = false; var type: String? = null; var style = 0; var column = -1
                override fun start(tag: String, a: Attributes) {
                    when (tag) {
                        "row" -> { row.clear(); column = -1 }
                        "c" -> {
                            column = a.getValue("r")?.let(::columnOf) ?: (column + 1)
                            type = a.getValue("t"); style = a.getValue("s")?.toIntOrNull() ?: 0; value.setLength(0)
                        }
                        "v", "t" -> inValue = true
                    }
                }
                override fun characters(ch: CharArray, start: Int, length: Int) { if (inValue) value.append(ch, start, length) }
                override fun end(tag: String) {
                    when (tag) {
                        "v", "t" -> inValue = false
                        "c" -> if (value.isNotEmpty()) row[column] = show(value.toString(), type, style in dateStyles, shared)
                        "row" -> if (row.isNotEmpty()) out.append((0..minOf(row.lastKey(), 255)).joinToString("  |  ") { row[it].orEmpty() }).append('\n')
                    }
                }
            })
            out.toString().trimEnd()
        }
    }

    private fun columnOf(ref: String): Int = ref.takeWhile { it.isLetter() }.fold(0) { n, c -> n * 26 + (c.uppercaseChar() - 'A' + 1) } - 1

    private fun show(raw: String, type: String?, date: Boolean, shared: List<String>): String = when (type) {
        "s" -> shared.getOrNull(raw.toIntOrNull() ?: -1).orEmpty().replace('\n', ' ')
        "b" -> if (raw == "1") "TRUE" else "FALSE"
        null, "n" -> {
            val number = raw.toBigDecimalOrNull()
            when {
                number == null -> raw
                date && number.signum() >= 0 && number < BigDecimal(2958466) -> dateText(number.toDouble())
                else -> number.round(MathContext(15)).let { if (it.signum() == 0) "0" else it.stripTrailingZeros().toPlainString() }
            }
        }
        else -> raw
    }

    private fun dateText(serial: Double): String {
        val seconds = Math.round((serial - Math.floor(serial)) * 86400)
        val moment = LocalDateTime.of(1899, 12, 30, 0, 0).plusDays(Math.floor(serial).toLong()).plusSeconds(seconds)
        val time = "%02d:%02d".format(java.util.Locale.ROOT, moment.hour, moment.minute)
        return if (serial < 1) time else if (seconds == 0L) moment.toLocalDate().toString() else "${moment.toLocalDate()} $time"
    }
}
