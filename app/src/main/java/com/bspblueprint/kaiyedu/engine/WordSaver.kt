package com.bspblueprint.kaiyedu.engine

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.Text
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.util.IdentityHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Writes what was changed on the page back into the Word file. Only changed paragraphs are written again;
 * everything else in the file (styles, pictures, headers, comments, settings) stays as it was.
 * [save]'s state comes from word-page.js: the paragraphs in order, each with the number it had in the file.
 */
object WordSaver {
    private const val MAIN = "word/document.xml"
    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

    fun save(original: File, state: String, target: File) {
        val parts = HashMap<String, ByteArray>()
        OfficePackage(original).use { pack ->
            val root = pack.xml(MAIN) ?: throw IOException("The file is damaged: the document is missing")
            val page = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .apply { setEntityResolver { _, _ -> InputSource(StringReader("")) } }
                .parse(InputSource(StringReader(state))).documentElement
            val work = Work(root)
            work.container(work.body, page.child("c") ?: throw IOException("Nothing to save"))
            if (work.newLists.isNotEmpty()) addLists(pack, work, parts)
            parts[MAIN] = write(root)
        }
        ZipFile(original).use { zip ->
            ZipOutputStream(target.outputStream().buffered()).use { out ->
                for (entry in zip.entries()) {
                    out.putNextEntry(ZipEntry(entry.name))
                    parts.remove(entry.name)?.let(out::write) ?: zip.getInputStream(entry).use { it.copyTo(out) }
                    out.closeEntry()
                }
                for ((name, data) in parts) { out.putNextEntry(ZipEntry(name)); out.write(data); out.closeEntry() }
            }
        }
    }

    private class Work(root: Element) {
        val doc: Document = root.ownerDocument
        val body = root.child("body") ?: throw IOException("The file is damaged: the document is missing")
        // the same counting as in WordHtml
        val paras = body.all("p"); val runs = body.all("r"); val tables = body.all("tbl"); val cells = body.all("tc")
        val used = IdentityHashMap<Element, Boolean>()
        val settings = IdentityHashMap<Element, Element?>() // of changed paragraphs, as they were in the file
        val newLists = LinkedHashMap<String, String>() // "new-b1" to its number in the file, filled in by addLists
        val listMarks = ArrayList<Pair<Element, String>>()

        fun make(name: String, vararg values: Pair<String, String>): Element = doc.createElement("w:$name").apply { for ((k, v) in values) setAttribute("w:$k", v) }

        fun container(box: Element, state: Element) {
            val originals = ArrayList<Element>()
            fun collect(e: Element) { for (c in e.children()) when (c.tag) { "p", "tbl" -> originals.add(c); "sdt" -> c.child("sdtContent")?.let(::collect); "customXml", "ins", "moveTo", "smartTag" -> collect(c) } }
            collect(box)
            val mine = IdentityHashMap<Element, Boolean>().apply { originals.forEach { put(it, true) } }
            var last: Element? = null
            fun place(e: Element) {
                val before = last
                if (before != null) before.parentNode.insertBefore(e, before.nextSibling)
                else { val first = originals.firstOrNull(); if (first != null) first.parentNode.insertBefore(e, first) else box.insertBefore(e, box.child("sectPr")) }
            }
            for (s in state.children()) when (s.tag) {
                "p" -> {
                    val source = s.number("i")?.let(paras::getOrNull)
                    val p = if (source != null && source in mine && source !in used) source.also { used[it] = true } else paragraphLike(source).also(::place)
                    if (p !== source || s.getAttribute("same") != "1") fill(p, source, s)
                    last = p
                }
                "b" -> {
                    val p = make("p"); val r = make("r"); r.appendChild(make("br", "type" to "page")); p.appendChild(r)
                    place(p); last = p
                }
                "t" -> {
                    val t = s.number("i")?.let(tables::getOrNull) ?: continue
                    if (t !in mine) continue
                    used[t] = true; last = t
                    for (c in s.children("c")) c.number("i")?.let(cells::getOrNull)?.let { container(it, c) }
                }
            }
            for (o in originals) if (o !in used) {
                // the last paragraph of a section holds the section's page settings
                if (o.child("pPr")?.child("sectPr") != null) { for (c in o.children()) if (c.tag != "pPr") o.removeChild(c) }
                else o.parentNode.removeChild(o)
            }
            if (box.tag == "tc" && box.children().lastOrNull()?.tag != "p") box.appendChild(make("p"))
        }

        private fun Element.number(name: String) = getAttribute(name).toIntOrNull()?.takeIf { it >= 0 }

        /** A new paragraph that looks like the one it was split from. */
        private fun paragraphLike(source: Element?): Element {
            val p = make("p")
            (if (source != null && source in settings) settings[source] else source?.child("pPr"))?.let { pr ->
                val copy = pr.cloneNode(true) as Element
                listOf("sectPr", "pPrChange", "pageBreakBefore").forEach { copy.child(it)?.let(copy::removeChild) }
                p.appendChild(copy)
            }
            return p
        }

        private fun fill(p: Element, source: Element?, s: Element) {
            if (p === source) settings[p] = p.child("pPr")?.cloneNode(true) as Element?
            val old = p.children().filter { it.tag != "pPr" }
            val builder = ArrayList<Node>()
            // places that other parts of the file point to stay, in front of the words
            for (c in old) if (c.tag !in setOf("r", "hyperlink", "proofErr", "fldSimple", "lastRenderedPageBreak")) builder.add(c)
            var link: Pair<Element, Element>? = null // the link in the file, and its copy that is being filled
            fun add(r: Element, from: Element?) {
                val parent = (from?.parentNode as? Element)?.takeIf { it.tag == "hyperlink" }
                if (parent == null) { link = null; builder.add(r); return }
                if (link?.first !== parent) link = (parent to (parent.cloneNode(false) as Element)).also { builder.add(it.second) }
                link!!.second.appendChild(r)
            }
            val breakRun = { make("r").also { it.appendChild(make("br", "type" to "page")) } }
            if (s.getAttribute("b") == "b") builder.add(breakRun())
            val kept = IdentityHashMap<Element, Boolean>()
            for (x in s.children()) {
                val from = x.number("i")?.let(runs::getOrNull)
                if (x.tag == "o") { if (from != null) { kept[from] = true; add(from.cloneNode(true) as Element, from) }; continue }
                val r = make("r")
                val pr = (from?.child("rPr")?.cloneNode(true) as Element?) ?: make("rPr")
                pr.child("rPrChange")?.let(pr::removeChild)
                change(pr, x)
                if (pr.firstChild != null) r.appendChild(pr)
                words(r, x.textContent)
                if (r.children().any { it.tag != "rPr" }) add(r, from)
            }
            if (s.getAttribute("b") == "a") builder.add(breakRun())
            if (source != null && p === source) {
                // the hidden marks of a field (a contents list, a cross reference) must not lose their other half
                val lost = old.flatMap { if (it.tag == "r") listOf(it) else if (it.tag == "hyperlink") it.all("r") else emptyList() }.filter { r -> r !in kept && r.children().any { it.tag == "fldChar" || it.tag == "instrText" } }
                val (ends, starts) = lost.partition { r -> r.child("fldChar")?.at("fldCharType") == "end" }
                builder.addAll(0, starts.map { it.cloneNode(true) }); builder.addAll(ends.map { it.cloneNode(true) })
            }
            old.forEach(p::removeChild)
            builder.forEach { p.appendChild(it) }

            if (s.hasAttribute("s") || s.hasAttribute("a") || s.hasAttribute("n")) {
                val pr = p.child("pPr") ?: make("pPr").also { p.insertBefore(it, p.firstChild) }
                if (s.hasAttribute("s")) { put(pr, "pStyle", s.getAttribute("s").ifEmpty { null }, PARA_ORDER); listOf("spacing", "ind", "keepNext").forEach { pr.child(it)?.let(pr::removeChild) } }
                if (s.hasAttribute("a")) put(pr, "jc", when (val a = s.getAttribute("a")) { "justify" -> "both"; "center", "right" -> a; else -> "left" }, PARA_ORDER)
                if (s.hasAttribute("n")) list(pr, s.getAttribute("n"))
            }
        }

        private fun list(pr: Element, id: String) {
            pr.child("numPr")?.let(pr::removeChild)
            pr.child("ind")?.let(pr::removeChild)
            val num = make("numPr")
            num.appendChild(make("ilvl", "val" to "0"))
            val n = make("numId", "val" to id.ifEmpty { "0" })
            num.appendChild(n)
            insert(pr, num, PARA_ORDER)
            if (id.isEmpty()) insert(pr, make("ind", "left" to "0", "firstLine" to "0"), PARA_ORDER)
            if (id.startsWith("new-")) { newLists[id] = ""; listMarks += n to id }
        }

        private fun words(r: Element, text: String) {
            val piece = StringBuilder()
            fun flush() { if (piece.isNotEmpty()) { r.appendChild(make("t").also { it.setAttribute("xml:space", "preserve"); it.appendChild(doc.createTextNode(piece.toString())) }); piece.setLength(0) } }
            for (c in text) when (c) {
                '\n' -> { flush(); r.appendChild(make("br")) }
                '\t' -> { flush(); r.appendChild(make("tab")) }
                '\r' -> {}
                '\u2011' -> { flush(); r.appendChild(make("noBreakHyphen")) }
                else -> piece.append(c)
            }
            flush()
        }

        private fun put(pr: Element, name: String, value: String?, order: List<String>) {
            pr.child(name)?.let(pr::removeChild)
            if (value != null) insert(pr, make(name, "val" to value), order)
        }

        /** Word wants the settings of a paragraph or a piece of text in a fixed order. */
        private fun insert(pr: Element, e: Element, order: List<String>) {
            val at = order.indexOf(e.tag)
            pr.insertBefore(e, pr.children().firstOrNull { c -> order.indexOf(c.tag).let { it < 0 || it > at } })
        }

        private fun change(pr: Element, x: Element) {
            fun has(k: String) = x.hasAttribute(k)
            fun set(name: String, value: String?) = put(pr, name, value, RUN_ORDER)
            // Tamil and other scripts have their own copies of bold, italic and size
            if (has("b")) { set("b", x.getAttribute("b")); set("bCs", x.getAttribute("b")) }
            if (has("it")) { set("i", x.getAttribute("it")); set("iCs", x.getAttribute("it")) }
            if (has("u")) set("u", if (x.getAttribute("u") == "1") "single" else "none")
            if (has("x")) set("strike", x.getAttribute("x"))
            if (has("z")) x.getAttribute("z").toDoubleOrNull()?.let { val half = Math.round(it * 2).coerceIn(2, 3276).toString(); set("sz", half); set("szCs", half) }
            if (has("c")) hex(x.getAttribute("c"))?.let { set("color", it) }
            if (has("h")) {
                pr.child("shd")?.let(pr::removeChild)
                val h = hex(x.getAttribute("h"))
                val name = HIGHLIGHT[h]
                set("highlight", if (h == null) "none" else name)
                if (h != null && name == null) insert(pr, make("shd", "val" to "clear", "color" to "auto", "fill" to h), RUN_ORDER)
            }
        }
    }

    /** Bullets and numbers that the person added get their own list definitions. */
    private fun addLists(pack: OfficePackage, work: Work, parts: MutableMap<String, ByteArray>) {
        val part = pack.links(MAIN).values.firstOrNull { it.endsWith("numbering.xml") }
        val root = part?.let(pack::xml) ?: DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument().let { d -> d.createElement("w:numbering").also { it.setAttribute("xmlns:w", W); d.appendChild(it) } }
        val doc = root.ownerDocument
        fun make(name: String, vararg values: Pair<String, String>): Element = doc.createElement("w:$name").apply { for ((k, v) in values) setAttribute("w:$k", v) }
        var abstractId = (root.children("abstractNum").mapNotNull { it.at("abstractNumId")?.toIntOrNull() }.maxOrNull() ?: -1) + 1
        var numId = (root.children("num").mapNotNull { it.at("numId")?.toIntOrNull() }.maxOrNull() ?: 0) + 1
        for (id in work.newLists.keys.toList()) {
            val bullet = id.startsWith("new-b")
            val a = make("abstractNum", "abstractNumId" to "$abstractId")
            a.appendChild(make("multiLevelType", "val" to "hybridMultilevel"))
            for (i in 0..8) a.appendChild(make("lvl", "ilvl" to "$i").also { l ->
                l.appendChild(make("start", "val" to "1"))
                l.appendChild(make("numFmt", "val" to if (bullet) "bullet" else listOf("decimal", "lowerLetter", "lowerRoman")[i % 3]))
                l.appendChild(make("lvlText", "val" to if (bullet) listOf("•", "◦", "▪")[i % 3] else "%${i + 1}."))
                l.appendChild(make("lvlJc", "val" to "left"))
                l.appendChild(make("pPr").also { it.appendChild(make("ind", "left" to "${720 * (i + 1)}", "hanging" to "360")) })
            })
            root.insertBefore(a, root.children().firstOrNull { it.tag != "numPicBullet" && it.tag != "abstractNum" })
            val n = make("num", "numId" to "$numId")
            n.appendChild(make("abstractNumId", "val" to "$abstractId"))
            root.insertBefore(n, root.child("numIdMacAtCleanup"))
            work.listMarks.filter { it.second == id }.forEach { it.first.setAttribute("w:val", "$numId") }
            abstractId++; numId++
        }
        parts[part ?: "word/numbering.xml"] = write(root)
        if (part == null) {
            val rels = pack.xml("word/_rels/document.xml.rels") ?: throw IOException("The file is damaged")
            rels.appendChild(rels.ownerDocument.createElement("Relationship").apply {
                setAttribute("Id", "rIdKaiyeduLists"); setAttribute("Type", "http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering"); setAttribute("Target", "numbering.xml")
            })
            parts["word/_rels/document.xml.rels"] = write(rels)
            val types = pack.xml("[Content_Types].xml") ?: throw IOException("The file is damaged")
            types.appendChild(types.ownerDocument.createElement("Override").apply {
                setAttribute("PartName", "/word/numbering.xml"); setAttribute("ContentType", "application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml")
            })
            parts["[Content_Types].xml"] = write(types)
        }
    }

    /** Android's own XML writer breaks some letters, and this is all that is needed. */
    internal fun write(root: Element): ByteArray {
        val out = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        fun safe(c: Char) = c >= ' ' && c != '\uFFFE' && c != '\uFFFF' || c == '\n' || c == '\t'
        fun text(s: String, quote: Boolean) {
            for (c in s) when {
                c == '&' -> out.append("&amp;"); c == '<' -> out.append("&lt;"); c == '>' -> out.append("&gt;")
                quote && c == '"' -> out.append("&quot;"); quote && (c == '\n' || c == '\t' || c == '\r') -> out.append("&#${c.code};")
                safe(c) -> out.append(c)
            }
        }
        fun element(e: Element) {
            out.append('<').append(e.nodeName)
            val a = e.attributes
            for (i in 0 until a.length) { out.append(' ').append(a.item(i).nodeName).append("=\""); text(a.item(i).nodeValue.orEmpty(), true); out.append('"') }
            var c = e.firstChild
            if (c == null) { out.append("/>"); return }
            out.append('>')
            while (c != null) { if (c is Element) element(c) else if (c is Text) text(c.data, false); c = c.nextSibling }
            out.append("</").append(e.nodeName).append('>')
        }
        element(root)
        return out.toString().toByteArray()
    }

    private val HIGHLIGHT = mapOf("FFFF00" to "yellow", "00FF00" to "green", "00FFFF" to "cyan", "FF00FF" to "magenta", "FF0000" to "red", "C0C0C0" to "lightGray")
    private val RUN_ORDER = ("rStyle,rFonts,b,bCs,i,iCs,caps,smallCaps,strike,dstrike,outline,shadow,emboss,imprint,noProof,snapToGrid,vanish,webHidden,color,spacing,w,kern," +
        "position,sz,szCs,highlight,u,effect,bdr,shd,fitText,vertAlign,rtl,cs,em,lang,eastAsianLayout,specVanish,oMath").split(',')
    private val PARA_ORDER = ("pStyle,keepNext,keepLines,pageBreakBefore,framePr,widowControl,numPr,suppressLineNumbers,pBdr,shd,tabs,suppressAutoHyphens,kinsoku,wordWrap,overflowPunct,topLinePunct," +
        "autoSpaceDE,autoSpaceDN,bidi,adjustRightInd,snapToGrid,spacing,ind,contextualSpacing,mirrorIndents,suppressOverlap,jc,textDirection,textAlignment,textboxTightWrap,outlineLvl,divId,cnfStyle,rPr,sectPr,pPrChange").split(',')
}
