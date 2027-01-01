package com.bspblueprint.kaiyedu.engine

import com.bspblueprint.kaiyedu.engine.PageGeometry.PageBox
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.DrawObject
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.color.*
import com.tom_roush.pdfbox.contentstream.operator.state.*
import com.tom_roush.pdfbox.contentstream.operator.text.*
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType3Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.util.Matrix
import com.tom_roush.pdfbox.util.Vector
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.hypot

/** A block of text on a page. Its place is given as fractions of the displayed page, from the top left. */
data class TextBlock(val id: Int, val x: Float, val y: Float, val width: Float, val height: Float, val text: String, val sizePt: Float)

/** What to do with a block. Nothing that is left out changes. [dx] and [dy] are fractions of the displayed page. */
data class TextChange(
    val text: String? = null, val scale: Float = 1f, val bold: Boolean? = null, val italic: Boolean? = null,
    val color: Int? = null, val dx: Float = 0f, val dy: Float = 0f
)

data class TextLook(val sizePt: Float, val bold: Boolean, val italic: Boolean, val family: String, val color: Int)

/** Text for the phone's own fonts; [x] and [baseline] are points from the displayed page's top left. */
class DrawnText(val text: String, val x: Float, val baseline: Float, val look: TextLook)

/** Draws text with the phone's fonts, for letters that the PDF's own fonts don't have. */
interface TextDrawer {
    fun width(text: String, look: TextLook): Float
    /** A one-page PDF of at least this size, holding only these texts. */
    fun draw(texts: List<DrawnText>, width: Float, height: Float): ByteArray
}

/**
 * Changes the text that is already in a PDF page. The old letters are taken out of the page, not covered up,
 * and the new ones are written with the same font, size and colour if that font has them.
 */
class PdfTextEditor(private val document: PDDocument, private val page: PDPage, private val drawer: TextDrawer) {

    private class Source(val form: COSStream?, val name: COSName?) { var ops = 0; var uses = 0 }

    private class Glyph(
        val source: Source, val op: Int, val index: Int, val text: String, val code: ByteArray, val font: PDFont,
        val m: FloatArray, val advance: Float, val spacing: Float, val wordGap: Float, val look: TextLook, val x: Float, val y: Float, val right: Float
    ) { val twins = ArrayList<Glyph>(0) }

    /** One letter of a line; [glyph] is null for a space that is only a gap on the page. */
    private class Letter(val c: String, val glyph: Glyph?)

    private class Line(val letters: List<Letter>, val glyphs: List<Glyph>) {
        val text = letters.joinToString("") { it.c }
        val first = glyphs.first()
        val x = glyphs.minOf { it.x }; val right = glyphs.maxOf { it.right }; val y = first.y
        val size = glyphs.maxOf { it.look.sizePt }
    }

    private class Block(val lines: MutableList<Line>)

    private val crop = page.cropBox
    private val box = PageBox(crop.lowerLeftX, crop.lowerLeftY, crop.width, crop.height, page.rotation)
    private val looks = IdentityHashMap<COSBase, TextLook>()
    private val reader = Reader()
    private val blocks: List<Block>

    init {
        reader.processPage(page)
        blocks = group(lines(reader.glyphs.filter { it.source.uses <= 1 }))
    }

    fun blocks(): List<TextBlock> = blocks.mapIndexed { i, b ->
        val left = b.lines.minOf { it.x }; val right = b.lines.maxOf { it.right }
        val top = b.lines.minOf { it.y - it.size * 0.85f }; val bottom = b.lines.maxOf { it.y + it.size * 0.25f }
        TextBlock(i, left / box.shownWidth, top / box.shownHeight, (right - left) / box.shownWidth, (bottom - top) / box.shownHeight, b.lines.joinToString("\n") { it.text }, b.lines[0].first.look.sizePt)
    }

    // ---- reading ----

    private inner class Reader : PDFStreamEngine() {
        val glyphs = ArrayList<Glyph>()
        val sources = IdentityHashMap<COSBase, Source>()
        val root = Source(null, null)
        var at: Source? = root
        var showing = false
        var index = 0
        var tc = 0f

        init {
            for (o in listOf(
                BeginText(), EndText(), Concatenate(), DrawObject(), SetGraphicsStateParameters(), Save(), Restore(), NextLine(), SetCharSpacing(), MoveText(),
                MoveTextSetLeading(), SetFontAndSize(), ShowText(), ShowTextAdjusted(), SetTextLeading(), SetMatrix(), SetTextRenderingMode(), SetTextRise(),
                SetWordSpacing(), SetTextHorizontalScaling(), ShowTextLine(), ShowTextLineAndSpace(), SetNonStrokingColor(), SetNonStrokingColorN(),
                SetNonStrokingColorSpace(), SetNonStrokingDeviceCMYKColor(), SetNonStrokingDeviceGrayColor(), SetNonStrokingDeviceRGBColor()
            )) addOperator(o)
        }

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            val name = operator.name
            // ' and " are carried out as a new line and a Tj, which must not be counted again
            if (name in SHOW && !showing) {
                showing = true; index = 0; at?.let { it.ops++ }
                try { super.processOperator(operator, operands) } finally { showing = false }
                return
            }
            if (name == "Do") {
                val before = at
                val item = operands.firstOrNull() as? COSName
                val form = item?.let { runCatching { resources?.getXObject(it) }.getOrNull() } as? PDFormXObject
                if (form == null) return // a picture
                // text in a form that the page itself draws can be changed; anything deeper is only passed through
                at = if (before === root) sources.getOrPut(form.cosObject) { Source(form.cosObject, item) }.also { it.uses++; it.ops = 0 } else null
                try { super.processOperator(operator, operands) } finally { at = before }
                return
            }
            super.processOperator(operator, operands)
        }

        override fun showGlyph(matrix: Matrix, font: PDFont, code: Int, displacement: Vector) {
            val i = index++
            val source = at ?: return
            val state = graphicsState.textState
            if (font.isVertical || font is PDType3Font || !state.renderingMode.isFill || state.fontSize == 0f) return
            val text = runCatching { font.toUnicode(code) }.getOrNull()?.takeIf { it.isNotEmpty() && it[0] != '\u0000' } ?: return
            val m = floatArrayOf(matrix.getValue(0, 0), matrix.getValue(0, 1), matrix.getValue(1, 0), matrix.getValue(1, 1), matrix.getValue(2, 0), matrix.getValue(2, 1))
            val (x, y) = PageGeometry.shown(box, m[4], m[5])
            val (x2, y2) = PageGeometry.shown(box, m[4] + m[0], m[5] + m[1])
            // slanted and upside-down text stays as it is
            if (x2 <= x || abs(y2 - y) > (x2 - x) * 0.02f) return
            val size = hypot(m[2], m[3])
            if (size < 1f || size > 2000f || x > box.shownWidth || y < 0 || x < -size || y > box.shownHeight + size) return
            val rgb = runCatching { graphicsState.nonStrokingColor.toRGB() }.getOrDefault(0) and 0xFFFFFF
            val spacing = state.characterSpacing / state.fontSize
            val bytes = codeBytes ?: return
            val w = displacement.x
            val g = Glyph(source, source.ops - 1, i, text, bytes, font, m, w, spacing, if (bytes.size == 1 && code == 32) state.wordSpacing / state.fontSize else 0f, look(font, size, rgb), x, y, x + (x2 - x) * w)
            // some files fake bold by writing the same letters twice
            val twin = glyphs.takeLast(400).firstOrNull { it.text == text && abs(it.x - x) < size * 0.1f && abs(it.y - y) < size * 0.1f }
            if (twin != null && text.isNotBlank()) twin.twins.add(g) else glyphs.add(g)
        }

        private var codeBytes: ByteArray? = null

        override fun showText(string: ByteArray) {
            // one code at a time, to know the bytes of each letter
            val font = graphicsState.textState.font ?: return super.showText(string)
            for (code in codes(font, string)) { codeBytes = code; super.showText(code) }
            codeBytes = null
        }

        // a letter that can't be read must not stop the rest of the page
        override fun operatorException(operator: Operator, operands: MutableList<COSBase>, e: java.io.IOException) {}
    }

    private fun look(font: PDFont, size: Float, color: Int): TextLook {
        val base = looks.getOrPut(font.cosObject) {
            val name = font.name.orEmpty().substringAfter('+').lowercase()
            val d = runCatching { font.fontDescriptor }.getOrNull()
            TextLook(
                0f, listOf("bold", "black", "heavy", "semib", "demi").any { it in name } || d?.isForceBold == true || (d?.fontWeight ?: 0f) >= 600f,
                "italic" in name || "oblique" in name || d?.isItalic == true,
                when {
                    listOf("courier", "mono", "consol").any { it in name } || d?.isFixedPitch == true -> "monospace"
                    "sans" !in name && (listOf("times", "serif", "roman", "georgia", "cambria", "garamond", "palatino").any { it in name } || (d?.isSerif == true && listOf("arial", "helvet", "calibri").none { it in name })) -> "serif"
                    else -> "sans-serif"
                }, 0
            )
        }
        return base.copy(sizePt = size, color = color)
    }

    private fun lines(glyphs: List<Glyph>): List<Line> {
        val rows = ArrayList<MutableList<Glyph>>()
        for (g in glyphs.sortedBy { it.y }) {
            val row = rows.takeLast(6).lastOrNull { abs(it[0].y - g.y) < minOf(it[0].look.sizePt, g.look.sizePt) * 0.3f }
            if (row != null) row.add(g) else rows.add(mutableListOf(g))
        }
        val out = ArrayList<Line>()
        for (row in rows) {
            row.sortBy { it.x }
            var part = ArrayList<Glyph>()
            fun close() {
                while (part.isNotEmpty() && part.last().text.isBlank()) part.removeAt(part.size - 1)
                while (part.isNotEmpty() && part.first().text.isBlank()) part.removeAt(0)
                if (part.isNotEmpty()) {
                    val letters = ArrayList<Letter>()
                    part.forEachIndexed { i, g ->
                        val before = part.getOrNull(i - 1)
                        if (before != null && before.text.isNotBlank() && g.text.isNotBlank() && g.x - before.right > g.look.sizePt * 0.17f) letters.add(Letter(" ", null))
                        letters.add(Letter(if (g.text == "\u00A0") " " else g.text, g))
                    }
                    out.add(Line(letters, part))
                }
                part = ArrayList()
            }
            for (g in row) {
                val last = part.lastOrNull { it.text.isNotBlank() }
                // a wide gap without spaces in it starts another column
                if (last != null && g.text.isNotBlank() && g.x - part.last().right > g.look.sizePt * 1.1f) close()
                part.add(g)
            }
            close()
        }
        return out
    }

    private fun group(lines: List<Line>): List<Block> {
        val out = ArrayList<Block>()
        for (line in lines.sortedWith(compareBy({ it.y }, { it.x }))) {
            val home = out.filter { b ->
                val last = b.lines.last()
                val gap = line.y - last.y; val size = maxOf(line.size, last.size)
                val step = if (b.lines.size > 1) last.y - b.lines[b.lines.size - 2].y else null
                gap > size * 0.5f && gap < size * 1.75f && (step == null || gap < step * 1.35f) && minOf(line.size, last.size) / size > 0.7f &&
                    line.x < last.right && last.x < line.right && (abs(line.x - b.lines[0].x) < size * 2.2f || abs((line.x + line.right) - (last.x + last.right)) < size)
            }.minByOrNull { abs(it.lines.last().x - line.x) }
            if (home != null) home.lines.add(line) else out.add(Block(mutableListOf(line)))
        }
        return out
    }

    // ---- changing ----

    /** One letter to write, in the style of [style]; [code] is set if the letter can be written with the style's own font. */
    private class Ink(val c: String, val style: Glyph)

    private val removed = HashSet<Glyph>()
    private val added = ArrayList<Any>()
    private val drawn = ArrayList<DrawnText>()
    private val known: Map<COSBase, Map<String, ByteArray>> by lazy {
        val out = IdentityHashMap<COSBase, HashMap<String, ByteArray>>()
        for (g in reader.glyphs) out.getOrPut(g.font.cosObject) { HashMap() }.putIfAbsent(g.text, g.code)
        out
    }
    private val resources: PDResources by lazy {
        // pages often share their resources; a copy keeps the other pages as they are
        val copy = COSDictionary(page.resources?.cosObject ?: COSDictionary())
        for (kind in listOf(COSName.XOBJECT, COSName.FONT)) (copy.getDictionaryObject(kind) as? COSDictionary)?.let { copy.setItem(kind, COSDictionary(it)) }
        PDResources(copy).also { page.resources = it }
    }

    fun delete(id: Int) { for (l in blocks[id].lines) l.glyphs.forEach(::remove); apply() }

    fun change(id: Int, change: TextChange) {
        val block = blocks[id]
        val wanted = change.text?.replace("\r", "")?.trimEnd('\n')?.split('\n') ?: block.lines.map { it.text }
        val restyle = change.copy(text = null) != TextChange()
        val first = block.lines[0]
        val steps = block.lines.zipWithNext { a, b -> b.y - a.y }
        val step = if (steps.isEmpty()) first.size * 1.2f else steps.average().toFloat()
        // moves and sizes are worked out on the displayed page, around the block's first letter
        fun place(x: Float, y: Float) = Pair(
            first.x + (x - first.x) * change.scale + change.dx * box.shownWidth,
            first.y + (y - first.y) * change.scale + change.dy * box.shownHeight
        )
        for (i in 0 until maxOf(wanted.size, block.lines.size)) {
            val line = block.lines.getOrNull(i)
            val text = wanted.getOrNull(i)
            if (line == null) { // a new line under the block
                val last = block.lines.last()
                val style = last.first
                val (x, y) = place(last.x, last.y + step * (i - block.lines.size + 1))
                write(text.orEmpty().map { Ink(it.toString(), style) }, x, y, change)
                continue
            }
            if (text == null) { line.glyphs.forEach(::remove); continue }
            if (text == line.text) {
                if (!restyle) continue
                line.glyphs.forEach(::remove)
                // word by word, so the gaps between the words stay as they were
                var word = ArrayList<Letter>()
                fun flush() { word.firstOrNull()?.glyph?.let { g -> val (x, y) = place(g.x, g.y); write(word.map { Ink(it.c, it.glyph ?: g) }, x, y, change) }; word = ArrayList() }
                for (l in line.letters) if (l.c.isBlank()) flush() else word.add(l)
                flush()
                continue
            }
            // keep everything before the first changed word, and the style of everything after the change
            val old = line.letters
            val starts = IntArray(old.size + 1); old.forEachIndexed { k, l -> starts[k + 1] = starts[k] + l.c.length }
            var same = line.text.commonPrefixWith(text).length
            if (same < text.length || same < line.text.length) same = line.text.lastIndexOf(' ', (same - 1).coerceAtLeast(0)).let { if (it < 0 || same == 0) 0 else it + 1 }
            if (restyle) same = 0
            val from = (0..old.size).last { starts[it] <= same }
            val keep = starts[from]
            val tail = minOf(line.text.commonSuffixWith(text).length, text.length - keep, line.text.length - keep)
            val startGlyph = old.drop(from).firstNotNullOfOrNull { it.glyph } ?: line.glyphs.last()
            val inks = ArrayList<Ink>()
            var style = startGlyph
            var k = keep
            while (k < text.length) {
                val inTail = k >= text.length - tail
                if (inTail) {
                    val at = line.text.length - (text.length - k)
                    val letter = (0 until old.size).firstOrNull { starts[it] <= at && at < starts[it + 1] }
                    letter?.let { old[it].glyph }?.let { style = it }
                }
                val n = if (Character.isHighSurrogate(text[k]) && k + 1 < text.length) 2 else 1
                inks.add(Ink(text.substring(k, k + n), style))
                k += n
            }
            val (x, y) = if (from < old.size) place(startGlyph.x, startGlyph.y) else place(line.right, line.y)
            old.drop(from).forEach { l -> l.glyph?.let(::remove) }
            write(inks, x, y, change)
        }
        apply()
    }

    private fun remove(g: Glyph) { removed.add(g); removed.addAll(g.twins) }

    /** Writes letters one after another from a point on the displayed page. */
    private fun write(inks: List<Ink>, startX: Float, y: Float, change: TextChange) {
        var x = startX
        var i = 0
        while (i < inks.size) {
            val s = inks[i].style
            var end = i
            while (end < inks.size && inks[end].style.let { it.font.cosObject === s.font.cosObject && it.look == s.look }) end++
            val run = inks.subList(i, end)
            val look = s.look.copy(sizePt = s.look.sizePt * change.scale, bold = change.bold ?: s.look.bold, italic = change.italic ?: s.look.italic, color = change.color ?: s.look.color)
            val codes = if (look.bold == s.look.bold && look.italic == s.look.italic) ownCodes(run, s.font) else null
            if (codes != null) {
                val array = COSArray()
                val piece = ByteArrayOutputStream()
                var width = 0f
                fun flush() { if (piece.size() > 0) { array.add(COSString(piece.toByteArray())); piece.reset() } }
                for (code in codes) {
                    if (code.isEmpty()) { flush(); array.add(COSFloat(-280f)); width += 0.28f; continue } // a gap, in a font without a space
                    piece.write(code)
                    width += s.font.getDisplacement(s.font.readCode(ByteArrayInputStream(code))).x + s.spacing
                }
                flush()
                val m = s.m
                val (u, v) = onPage(x, y)
                val rgb = listOf(look.color shr 16 and 255, look.color shr 8 and 255, look.color and 255).map { COSFloat(it / 255f) }
                added.addAll(listOf(op("q"), op("BT"), resources.add(s.font), COSFloat(1f), op("Tf"), COSFloat(s.spacing), op("Tc")) + rgb + listOf(op("rg")))
                added.addAll(listOf(m[0], m[1], m[2], m[3]).map { COSFloat(it * change.scale) } + listOf(COSFloat(u), COSFloat(v), op("Tm"), array, op("TJ"), op("ET"), op("Q")))
                x += width * hypot(m[0], m[1]) * change.scale
            } else {
                val text = run.joinToString("") { it.c }
                if (text.isNotBlank()) drawn.add(DrawnText(text, x, y, look))
                x += drawer.width(text, look)
            }
            i = end
        }
    }

    /** The codes of these letters in the PDF's own font, or null if it lacks one. Most PDFs hold only the letters they use. */
    private fun ownCodes(run: List<Ink>, font: PDFont): List<ByteArray>? {
        val have = known[font.cosObject].orEmpty()
        return run.map { ink ->
            have[ink.c] ?: (if (ink.c == " ") have["\u00A0"] ?: ByteArray(0) else null)
                ?: (if (!font.isEmbedded && font.isStandard14) runCatching { font.encode(ink.c) }.getOrNull() else null)
                ?: return null
        }
    }

    private fun onPage(x: Float, y: Float): Pair<Float, Float> {
        val m = PageGeometry.shownToPage(box)
        val up = box.shownHeight - y
        return m[0] * x + m[2] * up + m[4] to m[1] * x + m[3] * up + m[5]
    }

    private fun op(name: String): Operator = Operator.getOperator(name)

    private fun apply() {
        val bySource = removed.groupBy { it.source }
        for ((source, glyphs) in bySource) if (source.form != null) {
            // the form may be used by other pages too, so this page gets its own copy
            val copy = document.document.createCOSStream()
            for ((key, value) in source.form.entrySet()) if (key != COSName.FILTER && key != COSName.DECODE_PARMS && key != COSName.LENGTH) copy.setItem(key, value)
            val tokens = without(PDFStreamParser(PDStream(source.form)).also { it.parse() }.tokens, glyphs)
            copy.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(tokens) }
            resources.put(source.name!!, PDFormXObject(copy))
        }
        var tokens: List<Any> = PDFStreamParser(page).also { it.parse() }.tokens
        bySource[reader.root]?.let { tokens = without(tokens, it) }
        val open = tokens.count { it is Operator && it.name == "q" } - tokens.count { it is Operator && it.name == "Q" }
        val all = ArrayList<Any>(tokens.size + added.size + 20)
        repeat(1 + maxOf(0, -open)) { all.add(op("q")) }
        all.addAll(tokens)
        repeat(1 + maxOf(0, open)) { all.add(op("Q")) }
        all.addAll(added)
        if (drawn.isNotEmpty()) {
            PDDocument.load(drawer.draw(drawn, box.shownWidth, box.shownHeight)).use { overlay ->
                val form = LayerUtility(document).importPageAsForm(overlay, 0)
                val m = PageGeometry.shownToPage(box)
                // the overlay's page is a whole number of points high; line up the tops
                val extra = overlay.getPage(0).mediaBox.height - box.shownHeight
                val at = listOf(m[0], m[1], m[2], m[3], m[4] - m[2] * extra, m[5] - m[3] * extra)
                all.add(op("q")); at.forEach { all.add(COSFloat(it)) }; all.add(op("cm"))
                all.add(resources.add(form)); all.add(op("Do")); all.add(op("Q"))
            }
        }
        val stream = PDStream(document)
        stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(all) }
        page.setContents(stream)
    }

    /** The same drawing orders without some letters. A gap of the same width stays, so nothing else moves. */
    private fun without(tokens: List<Any>, glyphs: List<Glyph>): List<Any> {
        val byOp = glyphs.groupBy { it.op }
        val out = ArrayList<Any>(tokens.size)
        var n = -1
        var start = 0 // where the operands of the current order begin
        for (t in tokens) {
            if (t !is Operator) { out.add(t); continue }
            if (t.name in SHOW) {
                n++
                val gone = byOp[n]
                if (gone != null) {
                    val operands = out.subList(start, out.size).toList()
                    while (out.size > start) out.removeAt(out.size - 1)
                    if (t.name == "\"") { out.add(operands[0]); out.add(op("Tw")); out.add(operands[1]); out.add(op("Tc")) }
                    if (t.name == "\"" || t.name == "'") out.add(op("T*"))
                    out.add(thin(operands.last() as COSBase, gone)); out.add(op("TJ"))
                    start = out.size
                    continue
                }
            }
            out.add(t)
            start = out.size
        }
        return out
    }

    private fun thin(operand: COSBase, gone: List<Glyph>): COSArray {
        val byIndex = gone.associateBy { it.index }
        val font = gone[0].font
        val out = COSArray()
        var i = 0
        for (item in if (operand is COSArray) operand.toList() else listOf(operand)) {
            if (item is COSNumber) { out.add(item); continue }
            val bytes = (item as? COSString)?.bytes ?: continue
            val keep = ByteArrayOutputStream()
            fun flush() { if (keep.size() > 0) { out.add(COSString(keep.toByteArray())); keep.reset() } }
            for (code in codes(font, bytes)) {
                val g = byIndex[i++]
                if (g == null) keep.write(code) else { flush(); out.add(COSFloat(-(g.advance + g.spacing + g.wordGap) * 1000)) }
            }
            flush()
        }
        return out
    }

    private companion object {
        val SHOW = setOf("Tj", "TJ", "'", "\"")

        fun codes(font: PDFont, bytes: ByteArray): List<ByteArray> {
            val input = ByteArrayInputStream(bytes)
            val out = ArrayList<ByteArray>(bytes.size)
            while (input.available() > 0) {
                val from = bytes.size - input.available()
                font.readCode(input)
                val to = bytes.size - input.available()
                if (to <= from) break
                out.add(bytes.copyOfRange(from, to))
            }
            return out
        }
    }
}
