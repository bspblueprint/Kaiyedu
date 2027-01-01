package com.bspblueprint.kaiyedu.engine

import org.w3c.dom.Element
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.SAXParserFactory

/** Turns each sheet of an .xlsx file into a web page with the sheet's own colours, borders, widths and number formats. */
object SheetHtml {
    private const val MAX_ROWS = 5000
    private const val MAX_COLS = 256
    private const val MAX_CELLS = 150_000

    fun convert(file: File): List<OfficePage> = OfficePackage(file).use { Converter(it).run() }

    private class Look(val css: String, val format: CellFormat, val align: String?, val wrap: Boolean, val size: Double, val right: Boolean, val bottom: Boolean)
    private class Cell(val style: Int, val raw: String, val type: String?)
    private class Row(val height: Double?, val hidden: Boolean, val cells: java.util.TreeMap<Int, Cell> = java.util.TreeMap())
    private class Area(val r1: Int, val c1: Int, val r2: Int, val c2: Int) {
        operator fun contains(at: Pair<Int, Int>) = at.first in r1..r2 && at.second in c1..c2
    }
    private class Rule(val areas: List<Area>, val e: Element, val priority: Int)

    private class Converter(val pack: OfficePackage) {
        val theme = OfficeTheme(pack.xml("xl/theme/theme1.xml"))
        val styles = pack.xml("xl/styles.xml")
        val palette = styles?.child("colors")?.child("indexedColors")?.children()?.mapNotNull { it.at("rgb")?.takeLast(6) }
        val formats = styles?.child("numFmts")?.children().orEmpty().associate { it.at("numFmtId") to it.at("formatCode").orEmpty() }
        val fonts = styles?.child("fonts")?.children("font").orEmpty()
        val fills = styles?.child("fills")?.children("fill").orEmpty()
        val borders = styles?.child("borders")?.children("border").orEmpty()
        val looks: List<Look> = styles?.child("cellXfs")?.children("xf").orEmpty().map(::look).ifEmpty { listOf(Look("", CellFormat("General"), null, false, 11.0, false, false)) }
        val dxfs = styles?.child("dxfs")?.children("dxf").orEmpty().map(::dxf)
        val shared: List<String> by lazy { sharedStrings() }
        var date1904 = false

        fun color(e: Element?): String? {
            if (e == null) return null
            val base = e.at("rgb")?.let { hex(it.takeLast(6)) }
                ?: e.at("theme")?.toIntOrNull()?.let { theme.colors[THEME_ORDER.getOrNull(it)] }
                ?: e.at("indexed")?.toIntOrNull()?.let { hex(palette?.getOrNull(it) ?: INDEXED.getOrNull(if (it < 8) it + 8 else it)) }
                ?: return null
            return tinted(base, e.at("tint")?.toDoubleOrNull()?.coerceIn(-1.0, 1.0) ?: 0.0)
        }

        fun on(e: Element?) = e != null && e.at("val") !in setOf("0", "false")

        fun fontCss(f: Element?): String {
            if (f == null) return ""
            val out = StringBuilder()
            if (on(f.child("b"))) out.append("font-weight:bold;")
            if (on(f.child("i"))) out.append("font-style:italic;")
            val lines = listOfNotNull("underline".takeIf { f.child("u") != null && f.child("u")?.at("val") != "none" }, "line-through".takeIf { on(f.child("strike")) })
            if (lines.isNotEmpty()) out.append("text-decoration:${lines.joinToString(" ")};")
            color(f.child("color"))?.let { out.append("color:#$it;") }
            f.child("sz")?.at("val")?.toDoubleOrNull()?.let { out.append("font-size:${num(it.coerceIn(1.0, 200.0))}pt;") }
            (f.child("name") ?: f.child("rFont"))?.at("val")?.let { out.append("font-family:${fontCss(it)};") }
            return out.toString()
        }

        fun borderCss(b: Element?): String = listOf("left", "right", "top", "bottom").mapNotNull { side ->
            val line = b?.child(side) ?: return@mapNotNull null
            val kind = when (val s = line.at("style")) {
                null, "none" -> return@mapNotNull null
                "thick" -> "2.25pt solid"; "double" -> "2.25pt double"; "dotted", "hair" -> ".75pt dotted"; "dashed", "dashDot", "dashDotDot" -> ".75pt dashed"
                else -> if (s.startsWith("medium")) "1.5pt ${if ("ash" in s) "dashed" else "solid"}" else ".75pt solid"
            }
            "border-$side:$kind #${color(line.child("color")) ?: "000000"};"
        }.joinToString("")

        fun fillCss(f: Element?, dxf: Boolean = false): String {
            f?.child("gradientFill")?.let { g ->
                val stops = g.children("stop").mapNotNull { color(it.child("color")) }
                return if (stops.size < 2) "" else "background:linear-gradient(${(g.at("degree")?.toDoubleOrNull() ?: 0.0).toInt() + 90}deg,${stops.joinToString(",") { "#$it" }});"
            }
            val p = f?.child("patternFill") ?: return ""
            val type = p.at("patternType")
            if (type == "none" || (type == null && !dxf)) return ""
            // in conditional formats a plain fill keeps its colour in bgColor
            val c = (if (dxf) color(p.child("bgColor")) ?: color(p.child("fgColor")) else color(p.child("fgColor"))) ?: (if (type?.startsWith("gray") == true) "D9D9D9" else return "")
            return "background:#$c;"
        }

        fun look(xf: Element): Look {
            val fontId = xf.at("fontId")?.toIntOrNull() ?: 0
            val font = fonts.getOrNull(fontId)
            val line = borders.getOrNull(xf.at("borderId")?.toIntOrNull() ?: 0)
            val fill = fillCss(fills.getOrNull(xf.at("fillId")?.toIntOrNull() ?: 0))
            val a = xf.child("alignment")
            val css = StringBuilder(if (fontId == 0) "" else fontCss(font)).append(fill).append(borderCss(line))
            val align = when (a?.at("horizontal")) { "center", "centerContinuous", "distributed" -> "center"; "right" -> "right"; "left" -> "left"; "justify" -> "justify"; else -> null }
            when (a?.at("vertical")) { "center" -> css.append("vertical-align:middle;"); "top" -> css.append("vertical-align:top;") }
            a?.at("indent")?.toIntOrNull()?.takeIf { it in 1..50 }?.let { css.append("padding-${if (align == "right") "right" else "left"}:${it * 7 + 2}pt;") }
            a?.at("textRotation")?.toIntOrNull()?.takeIf { it == 90 || it == 180 || it == 255 }?.let { css.append("writing-mode:vertical-rl;${if (it == 90) "transform:rotate(180deg);" else ""}") }
            val id = xf.at("numFmtId")?.toIntOrNull() ?: 0
            return Look(css.toString(), CellFormat(formats["$id"] ?: CellFormat.BUILT_IN[id] ?: "General"), align, a?.at("wrapText") in setOf("1", "true") || align == "justify",
                font?.child("sz")?.at("val")?.toDoubleOrNull() ?: 11.0, line?.child("right")?.at("style") !in setOf(null, "none"), line?.child("bottom")?.at("style") !in setOf(null, "none"))
        }

        fun dxf(e: Element) = fontCss(e.child("font")) + fillCss(e.child("fill"), true) + borderCss(e.child("border"))

        fun richText(si: Element): String {
            val runs = si.children("r")
            if (runs.isEmpty()) return escape(si.child("t")?.textContent.orEmpty())
            return runs.joinToString("") { r ->
                val css = fontCss(r.child("rPr"))
                val t = escape(r.child("t")?.textContent.orEmpty())
                if (css.isEmpty()) t else "<span style=\"$css\">$t</span>"
            }
        }

        fun sharedStrings(): List<String> = pack.xml("xl/sharedStrings.xml")?.children("si").orEmpty().map(::richText)

        fun run(): List<OfficePage> {
            val main = "xl/workbook.xml"
            val book = pack.xml(main) ?: throw java.io.IOException("The file is damaged: the workbook is missing")
            date1904 = book.child("workbookPr")?.at("date1904") in setOf("1", "true")
            val links = pack.links(main)
            return book.child("sheets")?.children("sheet").orEmpty()
                .filter { it.at("state") !in setOf("hidden", "veryHidden") }
                .mapNotNull { s ->
                    val part = links[s.getAttribute("r:id")] ?: return@mapNotNull null
                    if ("/worksheets/" !in part || !pack.has(part)) null else sheet(s.getAttribute("name"), part)
                }
        }

        private fun sheet(name: String, part: String): OfficePage {
            val rows = java.util.TreeMap<Int, Row>()
            val widths = HashMap<Int, Double>(); val hiddenCols = HashSet<Int>()
            val merges = ArrayList<Area>()
            val extras = StringBuilder() // conditional formats, read again as a small document
            var defaultWidth = 8.43; var defaultHeight = 15.0; var grid = true; var cut = false; var total = 0
            var frozenRows = 0; var frozenCols = 0; val tables = ArrayList<String>(); var pictures = false

            val handler = object : DefaultHandler() {
                var row: Row? = null; var rowIndex = -1; var col = -1; var style = 0; var type: String? = null
                val value = StringBuilder(); var inValue = false; var inExtra = 0; var hasCell = false
                override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) {
                    val tag = qName.substringAfter(':')
                    if (inExtra > 0 || tag == "conditionalFormatting") {
                        // the x14 copies sit inside extLst and repeat rules in another shape
                        if (inExtra == 0 && ':' in qName && qName.startsWith("x14")) return
                        inExtra++
                        extras.append('<').append(tag)
                        for (i in 0 until a.length) if (!a.getQName(i).startsWith("xmlns")) extras.append(' ').append(a.getQName(i).substringAfter(':')).append("=\"").append(escape(a.getValue(i))).append('"')
                        extras.append('>')
                        return
                    }
                    when (tag) {
                        "sheetFormatPr" -> {
                            a.getValue("defaultColWidth")?.toDoubleOrNull()?.let { defaultWidth = it }
                            a.getValue("defaultRowHeight")?.toDoubleOrNull()?.let { defaultHeight = it.coerceIn(3.0, 400.0) }
                        }
                        "sheetView" -> if (a.getValue("showGridLines") in setOf("0", "false")) grid = false
                        "pane" -> if (a.getValue("state")?.startsWith("frozen") == true) {
                            frozenRows = a.getValue("ySplit")?.toDoubleOrNull()?.toInt() ?: 0; frozenCols = a.getValue("xSplit")?.toDoubleOrNull()?.toInt() ?: 0
                        }
                        "col" -> {
                            val from = (a.getValue("min")?.toIntOrNull() ?: return) - 1
                            val to = minOf((a.getValue("max")?.toIntOrNull() ?: return) - 1, MAX_COLS)
                            for (c in from..to) {
                                a.getValue("width")?.toDoubleOrNull()?.let { widths[c] = it }
                                if (a.getValue("hidden") in setOf("1", "true")) hiddenCols += c
                            }
                        }
                        "row" -> {
                            rowIndex = a.getValue("r")?.toIntOrNull()?.minus(1) ?: (rowIndex + 1); col = -1
                            row = if (rowIndex >= MAX_ROWS || total >= MAX_CELLS) { cut = true; null }
                            else Row(a.getValue("ht")?.toDoubleOrNull()?.coerceIn(0.0, 409.0), a.getValue("hidden") in setOf("1", "true")).also { rows[rowIndex] = it }
                        }
                        "c" -> {
                            col = a.getValue("r")?.let(::columnOf) ?: (col + 1)
                            style = a.getValue("s")?.toIntOrNull() ?: 0; type = a.getValue("t"); value.setLength(0); hasCell = true
                        }
                        "v", "t" -> inValue = hasCell
                        "mergeCell" -> area(a.getValue("ref"))?.let { if (merges.size < 20000) merges += it }
                        "drawing" -> pictures = true
                    }
                }
                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (inExtra > 0) extras.append(escape(String(ch, start, length))) else if (inValue) value.append(ch, start, length)
                }
                override fun endElement(uri: String?, localName: String?, qName: String) {
                    val tag = qName.substringAfter(':')
                    if (inExtra > 0) { extras.append("</").append(tag).append('>'); inExtra--; return }
                    when (tag) {
                        "v", "t" -> inValue = false
                        "c" -> { hasCell = false; if (col in 0 until MAX_COLS) row?.let { it.cells[col] = Cell(style, value.toString(), type); total++ } else if (value.isNotEmpty()) cut = true }
                    }
                }
            }
            SAXParserFactory.newInstance().newSAXParser().parse(ByteArrayInputStream(pack.checked(part)), handler)

            val rules = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(ByteArrayInputStream("<x>$extras</x>".toByteArray())).documentElement.children().flatMap { cf ->
                    val areas = cf.getAttribute("sqref").split(' ').mapNotNull(::area)
                    cf.children("cfRule").map { Rule(areas, it, it.getAttribute("priority").toIntOrNull() ?: 9999) }
                }.sortedBy { it.priority }
            for (target in pack.links(part).values) if ("/tables/" in target) tables += target
            val banded = tables.mapNotNull { pack.xml(it) }.mapNotNull(::tableStyle)

            // ---- size of the sheet ----
            val used = rows.filterValues { r -> r.cells.isNotEmpty() }
            val lastRow = maxOf(used.keys.maxOrNull() ?: 0, merges.maxOfOrNull { minOf(it.r2, MAX_ROWS - 1) } ?: 0)
            val lastCol = maxOf(used.values.maxOfOrNull { r -> r.cells.lastKey() } ?: 0, merges.maxOfOrNull { minOf(it.c2, MAX_COLS - 1) } ?: 0)
            val starts = HashMap<Pair<Int, Int>, Area>(); val covered = HashSet<Long>()
            var work = 0
            for (m in merges) {
                starts[m.r1 to m.c1] = m
                for (r in m.r1..minOf(m.r2, lastRow)) for (c in m.c1..minOf(m.c2, lastCol)) if ((r != m.r1 || c != m.c1) && work++ < 500_000) covered += r * 1000L + c
            }

            // ---- text of every cell ----
            class Ready(val html: String, val plain: Int, val number: Double?, val color: String?, val align: String)
            val ready = HashMap<Long, Ready>(total * 2)
            val need = HashMap<Int, Double>()
            for ((r, row) in rows) for ((c, cell) in row.cells) {
                val look = looks.getOrNull(cell.style) ?: looks[0]
                if (cell.raw.isEmpty() && cell.type != "str") continue
                var number: Double? = null; var color: String? = null; var align = "left"
                val html: String; val length: Int
                when (cell.type) {
                    "s" -> { val t = shared.getOrNull(cell.raw.toIntOrNull() ?: -1).orEmpty(); val s = if ('<' in t) null else look.format.text(unescape(t)); html = s?.let { escape(it.text) } ?: t; color = s?.color; length = TAGS.replace(html, "").length }
                    "b" -> { html = if (cell.raw == "1") "TRUE" else "FALSE"; align = "center"; length = html.length }
                    "e" -> { html = escape(cell.raw); align = "center"; length = html.length }
                    "str", "inlineStr", "d" -> { val s = look.format.text(cell.raw); html = escape(s.text); color = s.color; length = s.text.length }
                    else -> {
                        number = cell.raw.toDoubleOrNull()
                        val s = number?.let { look.format.number(it, date1904) }
                        html = escape(s?.text ?: cell.raw); color = s?.color; align = "right"; length = html.length
                        // never cut a number short: a wider column is safer than missing digits
                        if (r * 1000L + c !in covered && (r to c) !in starts) need[c] = maxOf(need[c] ?: 0.0, length * look.size * 0.56 + 7)
                    }
                }
                ready[r * 1000L + c] = Ready(html.replace("\n", "<br>"), length, number, color, look.align ?: align)
            }
            fun width(c: Int): Double = if (c in hiddenCols) 0.0 else maxOf((((widths[c] ?: defaultWidth).coerceIn(0.0, 255.0)) * 7 + 5) * 0.75, if (widths[c] == 0.0) 0.0 else need[c] ?: 0.0)
            val colWidths = DoubleArray(lastCol + 1) { width(it) }
            val visible = (0..lastCol).filter { colWidths[it] > 0 }

            // ---- conditional formats that compare with the whole range ----
            fun inside(rule: Rule) = ready.entries.filter { (k, v) -> v.number != null && rule.areas.any { a -> ((k / 1000).toInt() to (k % 1000).toInt()) in a } }.map { it.value.number!! }
            val scales = rules.filter { it.e.getAttribute("type") in setOf("colorScale", "dataBar", "top10", "aboveAverage") }.associateWith { inside(it).sorted() }

            val classes = LinkedHashMap<String, Int>()
            fun css(text: String) = classes.getOrPut(text) { classes.size }
            val body = StringBuilder()
            val headWidth = 30.0
            val tableWidth = headWidth + colWidths.sum()
            body.append("<table style=\"width:${num(tableWidth)}pt\"><colgroup><col class=\"h\" style=\"width:${num(headWidth)}pt\">")
            for (c in visible) body.append("<col style=\"width:${num(colWidths[c])}pt\">")
            body.append("</colgroup><thead><tr class=\"h\"><th class=\"corner\"></th>")
            for (c in visible) body.append("<th>${columnName(c)}</th>")
            body.append("</tr></thead><tbody>")
            val frozenLeft = HashMap<Int, Double>()
            if (colWidths.take(frozenCols).sum() < 260) { var x = headWidth; for (c in visible) if (c < frozenCols) { frozenLeft[c] = x; x += colWidths[c] } }
            var frozenTop = 15.0
            for (r in 0..lastRow) {
                val row = rows[r]
                if (row?.hidden == true || row?.height == 0.0) continue
                val height = row?.height ?: defaultHeight
                val sticky = r < frozenRows && frozenTop < 220
                body.append("<tr style=\"height:${num(height)}pt\"><th${if (sticky) " style=\"top:${num(frozenTop)}pt;z-index:4\"" else ""}>${r + 1}</th>")
                for ((i, c) in visible.withIndex()) {
                    val key = r * 1000L + c
                    if (key in covered) continue
                    val cell = row?.cells?.get(c)
                    val look = cell?.let { looks.getOrNull(it.style) }
                    val merge = starts[r to c]
                    val text = ready[key]
                    val style = StringBuilder()
                    banded.firstOrNull { (r to c) in it.area }?.let { style.append(it.css(r, c)) }
                    // the cell's own colours win over the table style's
                    look?.let { style.append(it.css) }
                    // a line shared by two cells is stored in both; draw it once
                    if (look != null) {
                        fun other(r2: Int, c2: Int) = rows[r2]?.cells?.get(c2)?.let { looks.getOrNull(it.style) }
                        if ("border-left" in look.css && c > 0 && other(r, c - 1)?.right == true) style.append("border-left:0;")
                        if ("border-top" in look.css && r > 0 && other(r - 1, c)?.bottom == true) style.append("border-top:0;")
                    }
                    text?.color?.let { style.append("color:#$it;") }
                    var bar = ""
                    if (rules.isNotEmpty()) for (rule in rules.asReversed()) if (rule.areas.any { (r to c) in it }) {
                        val x = conditional(rule, text?.number, text?.let { unescape(TAGS.replace(it.html, "")) }.orEmpty(), scales[rule], ready.size, r, c)
                        if (x.startsWith("bar:")) bar = x.drop(4) else style.append(x)
                    }
                    if (text != null && text.align != "left") style.append("text-align:${text.align};")
                    val area = merge ?: Area(r, c, r, c)
                    if (look?.wrap == true || (text != null && "<br>" in text.html)) style.append("white-space:pre-wrap;overflow-wrap:break-word;")
                    else if (text != null && text.number == null && text.align == "left" && merge == null) {
                        // long text runs on over empty neighbours, as in Excel, and stops at a filled one
                        val next = visible.getOrNull(i + 1)
                        if (next == null || ready.containsKey(r * 1000L + next)) style.append("overflow:hidden;")
                    }
                    if (sticky || c in frozenLeft) {
                        style.append("position:sticky;")
                        if (sticky) style.append("top:${num(frozenTop)}pt;")
                        frozenLeft[c]?.let { style.append("left:${num(it)}pt;") }
                        style.append("z-index:${if (sticky && c in frozenLeft) 3 else 2};")
                        if ("background" !in style) style.append("background:#fff;")
                    }
                    body.append("<td")
                    if (style.isNotEmpty()) body.append(" class=\"c${css(style.toString())}\"")
                    if (merge != null) {
                        val across = visible.count { it in area.c1..area.c2 }
                        val down = (area.r1..minOf(area.r2, lastRow)).count { k -> rows[k]?.hidden != true && rows[k]?.height != 0.0 }
                        if (across > 1) body.append(" colspan=\"$across\"")
                        if (down > 1) body.append(" rowspan=\"$down\"")
                    }
                    if (bar.isNotEmpty()) body.append(" style=\"$bar\"")
                    body.append('>').append(text?.html.orEmpty()).append("</td>")
                }
                if (sticky) frozenTop += height
                body.append("</tr>")
            }
            body.append("</tbody></table>")
            if (cut) body.append("<p class=\"note\">This sheet is very large. Only its first part is shown.</p>")
            if (pictures) body.append("<p class=\"note\">Charts and pictures on this sheet are not shown.</p>")

            val base = fontCss(fonts.firstOrNull()).ifEmpty { "font-size:11pt;font-family:sans-serif;" }
            val line = if (grid) "#d9d9d9" else "transparent"
            val css = StringBuilder("html{background:#fff}body{margin:0;$base}table{border-collapse:separate;border-spacing:0;table-layout:fixed}" +
                "td{border-right:.75pt solid $line;border-bottom:.75pt solid $line;padding:0 2pt;white-space:pre;vertical-align:bottom;line-height:1.2;box-sizing:border-box}" +
                "th{background:#f0f0f0;color:#555;font:9pt sans-serif;border-right:.75pt solid #c8c8c8;border-bottom:.75pt solid #c8c8c8;padding:0;position:sticky;left:0;z-index:3;box-sizing:border-box}" +
                "thead th{top:0;left:auto;height:15pt;z-index:5}thead th.corner{left:0;z-index:6}.note{color:#666;font:10pt sans-serif;padding:8pt}" +
                "*{-webkit-print-color-adjust:exact;print-color-adjust:exact}@media print{th,.h{display:none}td{position:static!important}tr{break-inside:avoid}}")
            for ((text, id) in classes) css.append(".c$id{$text}")
            val html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><style>$css</style></head><body>$body</body></html>"
            // a PDF page as wide as the sheet, so no column is cut off
            val w = maxOf(842.0, tableWidth - headWidth + 60).coerceAtMost(14000.0)
            return OfficePage(name, html, w.toFloat(), (w * 0.707).toFloat(), listOf(28f, 28f, 28f, 28f))
        }

        // ---- built-in table styles: Excel only stores their names ----

        private inner class TableLook(val area: Area, val accent: String, val kind: String, val number: Int, val header: Boolean, val total: Boolean, val stripes: Boolean, val firstCol: Boolean) {
            fun css(r: Int, c: Int): String {
                val band = stripes && (r - area.r1 - (if (header) 1 else 0)) % 2 == 0
                val isHeader = header && r == area.r1
                val isTotal = total && r == area.r2
                val bold = if (isHeader || isTotal || (firstCol && c == area.c1)) "font-weight:bold;" else ""
                val edge = "border-bottom:.75pt solid #"
                return bold + when {
                    kind == "Light" && number <= 7 -> if (isHeader) "$edge$accent;" else if (isTotal) "border-top:.75pt solid #$accent;" else if (band) "background:#${tinted(accent, 0.8)};" else ""
                    kind == "Light" -> if (isHeader && number <= 14) "background:#$accent;color:#fff;" else if (band && number > 14) "background:#${tinted(accent, 0.8)};$edge$accent;" else "$edge$accent;"
                    kind == "Dark" -> if (isHeader) "background:#000000;color:#fff;" else "background:#${tinted(accent, if (band) -0.25 else 0.0)};color:#fff;"
                    isHeader -> if (number in 22..28) "background:#${tinted(accent, 0.8)};" else "background:#$accent;color:#fff;"
                    number <= 7 -> (if (band) "background:#${tinted(accent, 0.8)};" else "") + "$edge${tinted(accent, 0.4)};" + if (isTotal) "border-top:2.25pt double #$accent;" else ""
                    number <= 14 -> "background:#${tinted(accent, if (band) 0.6 else 0.8)};$edge#FFFFFF;".replace("##", "#")
                    number <= 21 -> if (band) "background:#D9D9D9;" else ""
                    else -> "background:#${tinted(accent, if (band) 0.6 else 0.8)};$edge$accent;"
                }
            }
        }

        private fun tableStyle(t: Element): TableLook? {
            val info = t.child("tableStyleInfo") ?: return null
            val m = Regex("TableStyle(Light|Medium|Dark)(\\d+)").matchEntire(info.at("name").orEmpty()) ?: return null
            val n = m.groupValues[2].toIntOrNull() ?: return null
            val i = (n - 1) % 7
            val accent = (if (i == 0) "000000" else theme.colors["accent$i"]) ?: "4472C4"
            return TableLook(area(t.at("ref")) ?: return null, accent, m.groupValues[1], n, t.at("headerRowCount") != "0", (t.at("totalsRowCount")?.toIntOrNull() ?: 0) > 0, info.at("showRowStripes") == "1", info.at("showFirstColumn") == "1")
        }

        // ---- conditional formatting ----

        private fun conditional(rule: Rule, number: Double?, text: String, sorted: List<Double>?, size: Int, r: Int, c: Int): String {
            val e = rule.e
            val css = e.getAttribute("dxfId").toIntOrNull()?.let { dxfs.getOrNull(it) }.orEmpty()
            val formulas = e.children("formula").map { it.textContent.trim() }
            fun constant(f: String?): Any? = f?.let { it.toDoubleOrNull() ?: if (it.length >= 2 && it.startsWith("\"") && it.endsWith("\"")) it.drop(1).dropLast(1).replace("\"\"", "\"") else null }
            val needle = e.getAttribute("text")
            val match = when (e.getAttribute("type")) {
                "cellIs" -> {
                    val a = constant(formulas.getOrNull(0)); val b = constant(formulas.getOrNull(1))
                    val order: Int? = if (a is Double && number != null) number.compareTo(a) else if (a is String && number == null) text.compareTo(a, true) else null
                    when (e.getAttribute("operator")) {
                        "equal" -> order == 0
                        "notEqual" -> a != null && order != 0
                        "greaterThan" -> order != null && order > 0
                        "greaterThanOrEqual" -> order != null && order >= 0
                        "lessThan" -> order != null && order < 0
                        "lessThanOrEqual" -> order != null && order <= 0
                        "between" -> a is Double && b is Double && number != null && number in minOf(a, b)..maxOf(a, b)
                        "notBetween" -> a is Double && b is Double && number != null && number !in minOf(a, b)..maxOf(a, b)
                        else -> false
                    }
                }
                "containsText" -> needle.isNotEmpty() && text.contains(needle, true)
                "notContainsText" -> needle.isNotEmpty() && !text.contains(needle, true)
                "beginsWith" -> needle.isNotEmpty() && text.startsWith(needle, true)
                "endsWith" -> needle.isNotEmpty() && text.endsWith(needle, true)
                "containsBlanks" -> text.isBlank()
                "notContainsBlanks" -> text.isNotBlank()
                "top10" -> if (number == null || sorted.isNullOrEmpty()) false else {
                    val rank = e.getAttribute("rank").toIntOrNull() ?: 10
                    val n = (if (e.getAttribute("percent") == "1") sorted.size * rank / 100 else rank).coerceIn(1, sorted.size)
                    if (e.getAttribute("bottom") == "1") number <= sorted[n - 1] else number >= sorted[sorted.size - n]
                }
                "aboveAverage" -> number != null && !sorted.isNullOrEmpty() && if (e.getAttribute("aboveAverage") == "0") number < sorted.average() else number > sorted.average()
                "expression" -> expression(formulas.firstOrNull().orEmpty(), rule, number, text, r, c)
                "colorScale", "dataBar" -> {
                    if (number == null || sorted.isNullOrEmpty()) return ""
                    val scale = e.children().first()
                    val stops = scale.children("cfvo").map { point(it, sorted) }
                    val colors = scale.children("color").map { color(it) ?: "FFFFFF" }
                    if (stops.size < 2 || colors.isEmpty()) return ""
                    if (e.getAttribute("type") == "dataBar") {
                        val low = minOf(stops[0], if (sorted[0] >= 0) minOf(0.0, sorted[0]) else sorted[0]); val high = maxOf(stops[1], low + 1e-9)
                        val part = ((number - low) / (high - low) * 100).coerceIn(0.0, 100.0)
                        return "bar:background-image:linear-gradient(90deg,#${colors[0]}99 ${num(part)}%,transparent ${num(part)}%)"
                    }
                    if (colors.size < stops.size) return ""
                    val i = (1 until stops.size).firstOrNull { number <= stops[it] } ?: (stops.size - 1)
                    val t = if (stops[i] == stops[i - 1]) 1.0 else ((number - stops[i - 1]) / (stops[i] - stops[i - 1])).coerceIn(0.0, 1.0)
                    return "background:#${mix(colors[i - 1], colors[i], t)};"
                }
                else -> false
            }
            return if (match) css else ""
        }

        /** Only the simplest formulas: this cell, or one of its row, compared with a fixed value. Others are left alone. */
        private fun expression(f: String, rule: Rule, number: Double?, text: String, r: Int, c: Int): Boolean {
            val m = Regex("\\$?([A-Z]{1,3})\\$?(\\d+)\\s*(=|<>|>=|<=|>|<)\\s*(\"[^\"]*\"|-?[\\d.]+)").matchEntire(f) ?: return false
            val first = rule.areas.firstOrNull() ?: return false
            val column = columnOf(m.groupValues[1]) + if (f.startsWith("$")) 0 else c - first.c1
            if (column != c || m.groupValues[2].toInt() - 1 != first.r1) return false
            val want = m.groupValues[4]
            val order = if (want.startsWith("\"")) text.compareTo(want.trim('"'), true) else number?.compareTo(want.toDoubleOrNull() ?: return false) ?: return false
            return when (m.groupValues[3]) { "=" -> order == 0; "<>" -> order != 0; ">" -> order > 0; "<" -> order < 0; ">=" -> order >= 0; else -> order <= 0 }
        }

        private fun point(e: Element, sorted: List<Double>): Double {
            val v = e.getAttribute("val").toDoubleOrNull() ?: 0.0
            return when (e.getAttribute("type")) {
                "min", "autoMin" -> sorted.first(); "max", "autoMax" -> sorted.last()
                "percent" -> sorted.first() + (sorted.last() - sorted.first()) * v / 100
                "percentile" -> { val p = (sorted.size - 1) * v.coerceIn(0.0, 100.0) / 100; val i = p.toInt(); sorted[i] + (sorted[minOf(i + 1, sorted.size - 1)] - sorted[i]) * (p - i) }
                else -> v
            }
        }
    }

    private val TAGS = Regex("<[^>]*>")
    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")

    private fun mix(a: String, b: String, t: Double): String = (0..2).joinToString("") { i ->
        val x = a.substring(i * 2, i * 2 + 2).toInt(16); val y = b.substring(i * 2, i * 2 + 2).toInt(16)
        Math.round(x + (y - x) * t).toString(16).padStart(2, '0')
    }

    private fun columnOf(ref: String): Int = ref.takeWhile { it.isLetter() }.fold(0) { n, c -> n * 26 + (c.uppercaseChar() - 'A' + 1) } - 1
    private fun columnName(c: Int): String = if (c < 26) ('A' + c).toString() else columnName(c / 26 - 1) + ('A' + c % 26)
    private fun area(ref: String?): Area? {
        val parts = ref?.replace("$", "")?.split(':') ?: return null
        fun row(s: String) = s.dropWhile { it.isLetter() }.toIntOrNull()?.minus(1)
        val a = parts[0]; val b = parts.getOrElse(1) { a }
        return Area(row(a) ?: 0, columnOf(a).coerceAtLeast(0), row(b) ?: 1_048_575, columnOf(b).let { if (it < 0) 16383 else it })
    }

    private val THEME_ORDER = listOf("lt1", "dk1", "lt2", "dk2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink")
    private val INDEXED: List<String?> = List(8) { null } + listOf(
        "000000", "FFFFFF", "FF0000", "00FF00", "0000FF", "FFFF00", "FF00FF", "00FFFF", "800000", "008000", "000080", "808000", "800080", "008080", "C0C0C0", "808080",
        "9999FF", "993366", "FFFFCC", "CCFFFF", "660066", "FF8080", "0066CC", "CCCCFF", "000080", "FF00FF", "FFFF00", "00FFFF", "800080", "800000", "008080", "0000FF",
        "00CCFF", "CCFFFF", "CCFFCC", "FFFF99", "99CCFF", "FF99CC", "CC99FF", "FFCC99", "3366FF", "33CCCC", "99CC00", "FFCC00", "FF9900", "FF6600", "666699", "969696",
        "003366", "339966", "003300", "333300", "993300", "993366", "333399", "333333"
    )
}
