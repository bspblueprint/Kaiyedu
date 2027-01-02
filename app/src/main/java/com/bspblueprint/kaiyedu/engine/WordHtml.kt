package com.bspblueprint.kaiyedu.engine

import org.w3c.dom.Element
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap

/** Turns a .docx file into a web page that looks like the document: styles, lists, tables, colours and pictures. */
object WordHtml {
    fun convert(file: File): OfficePage = OfficePackage(file).use { Converter(it).run(file.name) }

    private class Style(val para: Map<String, String>, val run: Map<String, String>, val element: Element?, val base: Style?)
    private class Level(val format: String, val text: String, val start: Int, val para: Map<String, String>, val run: Map<String, String>, val suffix: String)

    private class Converter(val pack: OfficePackage) {
        val theme = OfficeTheme(pack.xml("word/theme/theme1.xml"))
        val styleRoot = pack.xml("word/styles.xml")
        val styleElements = styleRoot?.children("style").orEmpty().associateBy { it.at("styleId").orEmpty() }
        val defaultRun = runProps(styleRoot?.child("docDefaults")?.child("rPrDefault")?.child("rPr"))
        val defaultPara = paraProps(styleRoot?.child("docDefaults")?.child("pPrDefault")?.child("pPr"))
        val defaultStyle = styleElements.values.firstOrNull { it.at("type") == "paragraph" && it.at("default") in YES }?.at("styleId")
        val styles = HashMap<String, Style>()
        val levels = HashMap<String, Map<Int, Level>>()
        val abstractOf = HashMap<String, String>()
        val counters = HashMap<String, IntArray>()
        val restarted = HashSet<String>()
        val notes = ArrayList<String>()
        var links: Map<String, String> = emptyMap()

        val fromPage = IdentityHashMap<Element, Int>()
        val markers = LinkedHashMap<String, String>()
        // the field being read: its code, and after the code whether it shows a page number
        var fieldCode: StringBuilder? = null
        var pageField: String? = null

        init { readNumbering() }

        fun index(body: Element) { for (tag in listOf("p", "r", "tbl", "tc")) body.all(tag).forEachIndexed { i, e -> fromPage[e] = i } }
        fun data(name: String, e: Element) = fromPage[e]?.let { " data-$name=\"$it\"" }.orEmpty()

        fun run(name: String): OfficePage {
            val main = "word/document.xml"
            val body = pack.xml(main)?.child("body") ?: throw IOException("The file is damaged: the document is missing")
            index(body)
            val sections = body.all("sectPr")
            val page = sections.firstOrNull { it.child("pgSz") != null }
            val width = twips(page?.child("pgSz")?.at("w")) ?: 595.3
            val height = twips(page?.child("pgSz")?.at("h")) ?: 841.9
            val mar = page?.child("pgMar")
            val m = listOf("top", "right", "bottom", "left").map { Math.abs(twips(mar?.at(it)) ?: 72.0) }
            val mainLinks = pack.links(main)
            fun part(kind: String, type: String = "default"): String {
                val ref = sections.firstNotNullOfOrNull { s -> s.children(kind).firstOrNull { it.at("type") == type } } ?: return ""
                val target = mainLinks[ref.getAttribute("r:id")] ?: return ""
                val root = pack.xml(target) ?: return ""
                links = pack.links(target)
                val html = blocks(root)
                return if (root.all("t").all { it.textContent.isBlank() } && "<img" !in html) "" else html
            }
            val header = part("headerReference")
            val footer = part("footerReference")
            val firstDiffers = page?.child("titlePg")?.let(::on) == true
            val firstHeader = if (firstDiffers) part("headerReference", "first") else header
            val firstFooter = if (firstDiffers) part("footerReference", "first") else footer
            links = mainLinks
            val content = blocks(body)
            val footnotes = notes.toList().joinToString("") { it }
            val sheet = "width:${num(width)}pt;padding:${m.joinToString(" ") { num(it) + "pt" }};min-height:${num(height)}pt"
            val css = "html{background:#525659}body{margin:0;${runCss(defaultRun, null)}}" +
                ".page{box-sizing:border-box;background:#fff;color:#000;margin:0 auto;overflow-wrap:break-word;position:relative;$sheet}" +
                ".header,.footer{color:#555;min-height:1em}.header{margin-top:-${num(maxOf(0.0, m[0] - 36))}pt;min-height:${num(maxOf(12.0, m[0] - 36))}pt}.footer{margin-top:16pt}" +
                "p{margin:0;white-space:pre-wrap;tab-size:36pt}img{max-width:100%}table{border-collapse:collapse}td{vertical-align:top}" +
                "[data-m]::before{content:attr(data-m);display:inline-block;text-indent:0;white-space:pre}" + markers.entries.joinToString("") { (css, name) -> ".$name::before{$css}" } +
                ".brk{margin:18pt -${num(m[1])}pt 18pt -${num(m[3])}pt;height:10pt;background:#525659}" +
                ".lead{display:flex;align-items:baseline}.lead i{flex:1;margin:0 3pt;min-width:12pt}.lead i.dot{border-bottom:1pt dotted #555}" +
                ".box{border:.75pt solid #999;padding:4pt;text-indent:0;display:inline-block;vertical-align:top;white-space:normal}.gone{border:1pt dashed #999;color:#666;padding:6pt;display:inline-block;font-size:9pt;text-indent:0}" +
                ".notes{border-top:.75pt solid #888;margin-top:18pt;padding-top:4pt;font-size:9pt}" +
                "*{-webkit-print-color-adjust:exact;print-color-adjust:exact}@media print{html{background:#fff}.page{width:auto;padding:0;min-height:0}.header{margin-top:0}.brk{height:0;margin:0;break-after:page}tr,img{break-inside:avoid}.lead{break-inside:avoid}}"
            val html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=${(width * 96 / 72).toInt()}\">" +
                "<style>$css</style></head><body><div class=\"page\">" +
                (if (header.isEmpty()) "" else "<div class=\"header\">$header</div>") + content +
                (if (footnotes.isEmpty()) "" else "<div class=\"notes\">$footnotes</div>") +
                (if (footer.isEmpty()) "" else "<div class=\"footer\">$footer</div>") + "</div></body></html>"
            val edge = listOf("header", "footer").map { Math.abs(twips(mar?.at(it)) ?: 36.0) }
            val editor = { script: String ->
                fun px(v: Double) = num(v * 96 / 72)
                val pageCss = "html,body{margin:0;background:#525659}body{${runCss(defaultRun, null)}}" + css.substringAfter("position:relative;$sheet}").substringBefore("*{-webkit-print") + EDITOR_CSS
                "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src data:; style-src 'unsafe-inline'; script-src 'nonce-kaiyedu'\">" +
                    "<meta name=\"viewport\" content=\"width=${(width * 96 / 72).toInt() + 16}\"><style>$pageCss</style></head><body><div id=\"paper\"><div id=\"flow\"><div id=\"floats\"></div><div id=\"doc\">$content</div>" +
                    (if (footnotes.isEmpty()) "" else "<div class=\"notes\">$footnotes</div>") + "</div></div>" +
                    "<template id=\"h1\">$firstHeader</template><template id=\"h\">$header</template><template id=\"f1\">$firstFooter</template><template id=\"f\">$footer</template>" +
                    "<script nonce=\"kaiyedu\">const SHEET={w:${px(width)},h:${px(height)},m:[${m.joinToString(",") { px(it) }}],edge:[${edge.joinToString(",") { px(it) }}]},LISTS=${listsJs()},STYLES=${stylesJs()};\n$script</script></body></html>"
            }
            return OfficePage(name, html, width.toFloat(), height.toFloat(), m.map { it.toFloat() }, editor)
        }

        fun js(text: String) = "\"" + text.map { c -> if (c.isLetterOrDigit() && c < '\u0080' || c in " .,:;-()%#") c.toString() else "\\u%04x".format(java.util.Locale.ROOT, c.code) }.joinToString("") + "\""

        /** What the page needs to number lists again after an edit. */
        fun listsJs() = levels.entries.joinToString(",", "{", "}") { (id, own) ->
            js(id) + ":{g:" + js(abstractOf[id].orEmpty()) + ",l:{" + own.entries.joinToString(",") { (i, l) ->
                "$i:[" + js(l.format) + "," + js(if (l.format == "bullet") l.text.map { symbol(it, l.run["font"]) }.joinToString("") else l.text) + ",${l.start}]"
            } + "}}"
        }

        /** The styles the person can choose from, as far as this document has them. */
        fun stylesJs() = listOf("normal" to "Normal", "title" to "Title", "heading 1" to "Heading 1", "heading 2" to "Heading 2", "heading 3" to "Heading 3").mapNotNull { (name, label) ->
            val id = styleElements.entries.firstOrNull { (_, e) -> e.at("type") == "paragraph" && e.child("name")?.at("val")?.lowercase() == name }?.key ?: return@mapNotNull null
            val st = style(id) ?: return@mapNotNull null
            "{id:${js(id)},name:${js(label)},css:${js(paraCss(defaultPara + st.para - "num", defaultRun + st.run, true, true))}}"
        }.joinToString(",", "[", "]")

        // ---- properties ----

        fun on(e: Element): Boolean = e.at("val")?.let { it !in NO } ?: true

        fun color(e: Element?, value: String = "val", themeKey: String = "themeColor", tint: String = "themeTint", shade: String = "themeShade"): String? {
            if (e == null) return null
            val named = e.at(themeKey)?.let { theme.colors[THEME_NAMES[it] ?: it] }
            if (named != null) {
                e.at(tint)?.toIntOrNull(16)?.let { return tinted(named, 1 - it / 255.0) }
                e.at(shade)?.toIntOrNull(16)?.let { return tinted(named, it / 255.0 - 1) }
                return named
            }
            return hex(e.at(value))
        }

        fun shade(e: Element?): String? {
            if (e == null) return null
            if (e.at("val") == "solid") color(e, "color", "themeColor")?.let { return it }
            return color(e, "fill", "themeFill", "themeFillTint", "themeFillShade") ?: if (e.at("fill") == "auto") "auto" else null
        }

        fun border(e: Element?): String? {
            val kind = e?.at("val") ?: return null
            if (kind == "nil" || kind == "none") return "none"
            val size = ((e.at("sz")?.toDoubleOrNull() ?: 4.0) / 8).coerceIn(0.5, 6.0)
            val line = when { "double" in kind -> "double"; "dash" in kind || "Dash" in kind -> "dashed"; "dot" in kind -> "dotted"; else -> "solid" }
            return "${num(if (line == "double") maxOf(size * 3, 2.25) else size)}pt $line #${color(e, "color") ?: "000000"}"
        }

        fun runProps(e: Element?): Map<String, String> {
            val out = HashMap<String, String>()
            for (c in e?.children().orEmpty()) when (c.tag) {
                "b", "i", "caps", "smallCaps", "strike", "dstrike", "vanish" -> out[if (c.tag == "dstrike") "strike" else c.tag] = if (on(c)) "1" else "0"
                "u" -> out["u"] = c.at("val") ?: "single"
                "color" -> out["color"] = color(c) ?: "auto"
                "sz" -> c.at("val")?.toDoubleOrNull()?.let { out["sz"] = num((it / 2).coerceIn(1.0, 400.0)) }
                "rFonts" -> (c.at("asciiTheme")?.let { theme.fonts[if (it.startsWith("major")) "major" else "minor"] } ?: c.at("ascii") ?: c.at("hAnsi"))?.let { out["font"] = it }
                "highlight" -> out["hl"] = HIGHLIGHTS[c.at("val")] ?: "none"
                "shd" -> shade(c)?.let { out["shd"] = it }
                "vertAlign" -> out["va"] = c.at("val").orEmpty()
                "rStyle" -> out["rStyle"] = c.at("val").orEmpty()
            }
            return out
        }

        fun paraProps(e: Element?): Map<String, String> {
            val out = HashMap<String, String>()
            for (c in e?.children().orEmpty()) when (c.tag) {
                "jc" -> out["jc"] = when (c.at("val")) { "center" -> "center"; "right", "end" -> "right"; "both", "distribute" -> "justify"; else -> "left" }
                "spacing" -> {
                    twips(c.at("before"))?.let { out["before"] = num(it) }
                    twips(c.at("after"))?.let { out["after"] = num(it) }
                    if (c.at("beforeAutospacing") in YES) out["before"] = "14"
                    if (c.at("afterAutospacing") in YES) out["after"] = "14"
                    c.at("line")?.toDoubleOrNull()?.let {
                        out["line"] = when (c.at("lineRule")) { "exact" -> num(it / 20) + "pt"; "atLeast" -> ""; else -> num(it / 240 * 1.2) }
                    }
                }
                "ind" -> {
                    (c.at("left") ?: c.at("start")).let(::twips)?.let { out["left"] = num(it) }
                    (c.at("right") ?: c.at("end")).let(::twips)?.let { out["right"] = num(it) }
                    twips(c.at("firstLine"))?.let { out["first"] = num(it) }
                    twips(c.at("hanging"))?.let { out["first"] = num(-it) }
                }
                "shd" -> shade(c)?.let { out["shd"] = it }
                "pBdr" -> for (b in c.children()) border(b)?.let { out["b-" + b.tag] = it + "|" + (b.at("space")?.toIntOrNull()?.coerceIn(0, 31) ?: 1) }
                "keepNext" -> out["keep"] = if (on(c)) "1" else "0"
                "contextualSpacing" -> out["ctx"] = if (on(c)) "1" else "0"
                "pageBreakBefore" -> out["pbb"] = if (on(c)) "1" else "0"
                "tabs" -> c.children("tab").lastOrNull { it.at("val") in setOf("right", "end") }?.let { out["tab"] = if (it.at("leader") in setOf(null, "none")) "blank" else "dot" }
                "numPr" -> { c.child("numId")?.at("val")?.let { out["num"] = it }; c.child("ilvl")?.at("val")?.let { out["ilvl"] = it } }
                "pStyle" -> out["pStyle"] = c.at("val").orEmpty()
            }
            return out
        }

        fun style(id: String?, depth: Int = 0): Style? {
            if (id == null || depth > 20) return null
            styles[id]?.let { return it }
            val e = styleElements[id] ?: return null
            val base = style(e.child("basedOn")?.at("val"), depth + 1)
            return Style(base?.para.orEmpty() + paraProps(e.child("pPr")), base?.run.orEmpty() + runProps(e.child("rPr")), e, base).also { styles[id] = it }
        }

        fun runCss(p: Map<String, String>, parent: Map<String, String>?): String {
            val out = StringBuilder()
            fun changed(key: String) = p[key].takeIf { it != parent?.get(key) }
            changed("b")?.let { out.append("font-weight:${if (it == "1") "bold" else "normal"};") }
            changed("i")?.let { out.append("font-style:${if (it == "1") "italic" else "normal"};") }
            changed("color")?.let { out.append(if (it == "auto") (if (parent != null) "color:inherit;" else "") else "color:#$it;") }
            changed("font")?.let { out.append("font-family:${fontCss(it)};") }
            if (p["sz"] != parent?.get("sz") || parent == null) out.append("font-size:${p["sz"] ?: "10"}pt;")
            val lines = listOfNotNull("underline".takeIf { p["u"] != null && p["u"] != "none" }, "line-through".takeIf { p["strike"] == "1" })
            if (lines.isNotEmpty()) out.append("text-decoration:${lines.joinToString(" ")}${if (p["u"] == "double") " double" else ""};")
            if (p["caps"] == "1") out.append("text-transform:uppercase;")
            if (p["smallCaps"] == "1") out.append("font-variant:small-caps;")
            (p["hl"]?.takeIf { it != "none" } ?: p["shd"]?.takeIf { it != "auto" && p["shd"] != parent?.get("shd") })?.let { out.append("background:#$it;") }
            when (p["va"]) { "superscript" -> out.append("vertical-align:super;font-size:65%;"); "subscript" -> out.append("vertical-align:sub;font-size:65%;") }
            return out.toString()
        }

        // ---- lists ----

        fun readNumbering() {
            val root = pack.xml("word/numbering.xml") ?: return
            fun level(l: Element) = Level(
                l.child("numFmt")?.at("val") ?: "decimal", l.child("lvlText")?.at("val").orEmpty(), l.child("start")?.at("val")?.toIntOrNull() ?: 1,
                paraProps(l.child("pPr")), runProps(l.child("rPr")), l.child("suff")?.at("val") ?: "tab"
            )
            val abstracts = root.children("abstractNum").associate { a ->
                a.at("abstractNumId").orEmpty() to a.children("lvl").associate { (it.at("ilvl")?.toIntOrNull() ?: 0) to level(it) }
            }
            for (n in root.children("num")) {
                val id = n.at("numId") ?: continue
                val base = n.child("abstractNumId")?.at("val").orEmpty()
                val own = abstracts[base].orEmpty().toMutableMap()
                var changed = false
                for (o in n.children("lvlOverride")) {
                    val i = o.at("ilvl")?.toIntOrNull() ?: continue
                    o.child("lvl")?.let { own[i] = level(it) }
                    o.child("startOverride")?.at("val")?.toIntOrNull()?.let { s ->
                        own[i]?.let { own[i] = Level(it.format, it.text, s, it.para, it.run, it.suffix) }
                        changed = true
                    }
                }
                levels[id] = own
                // lists that share a definition go on counting together, unless one restarts
                abstractOf[id] = if (changed) "n$id" else "a$base"
            }
        }

        fun marker(id: String, ilvl: Int): Pair<Level, String>? {
            val own = levels[id] ?: return null
            val level = own[ilvl] ?: return null
            val count = counters.getOrPut(abstractOf[id].orEmpty()) { IntArray(10) { -1 } }
            count[ilvl] = if (count[ilvl] < 0) level.start else count[ilvl] + 1
            for (i in ilvl + 1..9) count[i] = -1
            if (level.format == "none") return level to ""
            if (level.format == "bullet") return level to level.text.map { symbol(it, level.run["font"]) }.joinToString("")
            val text = Regex("%(\\d)").replace(level.text) { m ->
                val i = m.groupValues[1].toInt() - 1
                val l = own[i]
                listNumber(if (i !in 0..8) 0 else if (count[i] < 0) l?.start ?: 1 else count[i], l?.format ?: "decimal")
            }
            return level to text
        }

        fun listNumber(n: Int, format: String): String = when (format) {
            "lowerLetter", "upperLetter" -> if (n < 1) "$n" else (('a' + (n - 1) % 26).toString().repeat(((n - 1) / 26 + 1).coerceAtMost(5))).let { if (format[0] == 'u') it.uppercase() else it }
            "lowerRoman", "upperRoman" -> {
                var left = n.coerceIn(0, 3999); val out = StringBuilder()
                for ((v, s) in ROMAN) while (left >= v) { out.append(s); left -= v }
                if (format[0] == 'u') out.toString().uppercase() else out.toString()
            }
            "decimalZero" -> n.toString().padStart(2, '0')
            "ordinal" -> "$n" + when { n % 100 in 11..13 -> "th"; n % 10 == 1 -> "st"; n % 10 == 2 -> "nd"; n % 10 == 3 -> "rd"; else -> "th" }
            else -> "$n"
        }

        /** Bullets and ticks are often letters of the Symbol and Wingdings fonts, which phones don't have. */
        fun symbol(c: Char, font: String?): String {
            val code = if (c.code in 0xF000..0xF0FF) c.code - 0xF000 else c.code
            val name = font.orEmpty().lowercase()
            return when {
                "wingdings" in name -> WINGDINGS[code] ?: "•"
                "symbol" in name || c.code in 0xF000..0xF0FF -> SYMBOLS[code] ?: "•"
                else -> c.toString()
            }
        }

        // ---- text ----

        fun blocks(parent: Element, tablePara: Map<String, String> = emptyMap(), tableRun: Map<String, String> = emptyMap()): String {
            val items = ArrayList<Element>()
            fun collect(e: Element) {
                for (c in e.children()) when (c.tag) {
                    "p", "tbl" -> items.add(c)
                    "sdt" -> c.child("sdtContent")?.let(::collect)
                    "customXml", "ins", "moveTo", "smartTag" -> collect(c)
                }
            }
            collect(parent)
            val out = StringBuilder()
            fun styleOf(e: Element?) = if (e?.tag == "p") e.child("pPr")?.child("pStyle")?.at("val") ?: defaultStyle.orEmpty() else null
            items.forEachIndexed { i, e ->
                if (e.tag == "tbl") out.append(table(e))
                else paragraph(out, e, tablePara, tableRun, styleOf(items.getOrNull(i - 1)) == styleOf(e), styleOf(items.getOrNull(i + 1)) == styleOf(e))
            }
            return out.toString()
        }

        fun paraCss(p: Map<String, String>, run: Map<String, String>, before: Boolean, after: Boolean): String {
            val left = p["left"]?.toDouble() ?: 0.0
            val first = p["first"]?.toDouble() ?: 0.0
            val css = StringBuilder(runCss(run, defaultRun))
            p["jc"]?.takeIf { it != "left" }?.let { css.append("text-align:$it;") }
            if (before) p["before"]?.takeIf { it != "0" }?.let { css.append("margin-top:${it}pt;") }
            if (after) p["after"]?.takeIf { it != "0" }?.let { css.append("margin-bottom:${it}pt;") }
            css.append("line-height:${p["line"]?.ifEmpty { null } ?: "1.2"};")
            if (left != 0.0) css.append("margin-left:${num(left)}pt;")
            p["right"]?.takeIf { it != "0" }?.let { css.append("margin-right:${it}pt;") }
            if (first != 0.0) css.append("text-indent:${num(first)}pt;")
            val back = p["shd"]?.takeIf { it != "auto" }
            if (back != null) css.append("background:#$back;" + if (isDark(back) && run["color"] in setOf(null, "auto")) "color:#fff;" else "")
            for (side in listOf("top", "bottom", "left", "right")) p["b-$side"]?.split('|')?.let { (line, space) -> if (line != "none") css.append("border-$side:$line;padding-$side:${space}pt;") }
            return css.toString()
        }

        fun paragraph(out: StringBuilder, e: Element, tablePara: Map<String, String>, tableRun: Map<String, String>, sameBefore: Boolean, sameAfter: Boolean) {
            val direct = paraProps(e.child("pPr"))
            val style = style(direct["pStyle"]) ?: style(defaultStyle)
            var p = defaultPara + tablePara + style?.para.orEmpty()
            val numId = direct["num"] ?: p["num"]
            val mark = if (numId != null && numId != "0") marker(numId, (direct["ilvl"] ?: p["ilvl"])?.toIntOrNull()?.coerceIn(0, 8) ?: 0) else null
            if (mark != null) p = p + mark.first.para
            p = p + direct
            val run = defaultRun + tableRun + style?.run.orEmpty()

            val css = paraCss(p, run, !(p["ctx"] == "1" && sameBefore), !(p["ctx"] == "1" && sameAfter))
            val first = p["first"]?.toDouble() ?: 0.0
            var attributes = data("p", e)
            var name = ""
            if (p["keep"] == "1") attributes += " data-k=\"1\""
            direct["pStyle"]?.takeIf { it in styleElements }?.let { attributes += " data-s=\"${escape(it)}\"" }
            if (mark != null) {
                val (level, text) = mark
                val font = level.run.filterKeys { it != "font" }
                val paraMark = runProps(e.child("pPr")?.child("rPr")).filterKeys { it in setOf("b", "i", "color", "sz") }
                val markRun = run + (if (level.format == "bullet") emptyMap() else paraMark) + font
                val width = if (level.suffix == "tab") "min-width:${num(if (first < 0) -first else 18.0)}pt;" else ""
                name = markers.getOrPut(width + runCss(markRun - "u", run)) { "k${markers.size}" }
                attributes += " data-n=\"${escape(numId.orEmpty())}\" data-l=\"${(direct["ilvl"] ?: p["ilvl"])?.toIntOrNull()?.coerceIn(0, 8) ?: 0}\" data-m=\"${escape(text)}${if (level.suffix == "space") " " else ""}\""
            }
            // parts of a line that can't be written back piece by piece
            if (e.children().any { it.tag in setOf("oMath", "oMathPara", "ins", "del", "moveTo", "moveFrom", "sdt", "smartTag", "fldSimple", "customXml") }) attributes += " data-lock=\"1\""
            val content = StringBuilder()
            inline(content, e, run)
            if (p["pbb"] == "1" && out.isNotEmpty()) out.append("<div class=\"brk\"></div>")
            // a break before the words starts a new page for them; any other ends the page after this paragraph
            val breaks = BREAK in content
            val early = breaks && content.toString().substringBefore(BREAK).replace(TAGS, "").isBlank()
            val html = content.toString().replace(BREAK, "")
            val tab = p["tab"]
            if (breaks && mark == null && html.replace(TAGS, "").isEmpty() && "<img" !in html && "data-o" !in html) {
                out.append("<div class=\"brk\"${data("p", e)}></div>")
                return
            }
            if (early) { out.append("<div class=\"brk\" data-k=\"b\"></div>"); attributes += " data-b=\"b\"" } else if (breaks) attributes += " data-b=\"a\""
            if (tab != null && mark == null && html.count { it == '\t' } == 1 && "<br>" !in html && "<img" !in html) {
                // contents lists: text, dots, page number at the right edge
                val at = html.indexOf('\t')
                val open = html.lastIndexOf("<span", at).takeIf { it >= 0 && it > html.lastIndexOf("</span>", at) }
                val again = open?.let { html.substring(it, html.indexOf('>', it) + 1) }.orEmpty()
                val close = if (open == null) "" else "</span>"
                out.append("<p class=\"lead\" style=\"$css\"$attributes><span>${html.substring(0, at)}$close</span><i class=\"$tab\"></i><span>$again${html.substring(at + 1)}</span></p>")
            } else out.append("<p ${if (name.isEmpty()) "" else "class=\"$name\" "}style=\"$css\"$attributes>${html.ifEmpty { "<br>" }}</p>")
            if (breaks && !early) out.append("<div class=\"brk\" data-k=\"a\"></div>")
        }

        fun inline(out: StringBuilder, parent: Element, paraRun: Map<String, String>) {
            for (c in parent.children()) when (c.tag) {
                "r" -> run(out, c, paraRun)
                "hyperlink", "ins", "moveTo", "smartTag", "customXml", "sdtContent", "dir", "bdo" -> inline(out, c, paraRun)
                "fldSimple" -> { pageField = pageKind(c.at("instr").orEmpty()); inline(out, c, paraRun); pageField = null }
                "sdt" -> c.child("sdtContent")?.let { inline(out, it, paraRun) }
                "oMath", "oMathPara" -> out.append("<i>${escape(c.all("t").joinToString("") { it.textContent })}</i>")
            }
        }

        fun pageKind(code: String) = when (code.trim().substringBefore(' ').uppercase()) { "PAGE" -> "pn"; "NUMPAGES" -> "np"; else -> null }

        fun run(out: StringBuilder, e: Element, paraRun: Map<String, String>) {
            val own = runProps(e.child("rPr"))
            val props = paraRun + style(own["rStyle"])?.run.orEmpty() + own
            if (props["vanish"] == "1") return
            val html = StringBuilder()
            var whole = false // can only be kept or removed as one thing
            fun content(parent: Element) {
                for (c in parent.children()) when (c.tag) {
                    "t" -> html.append(escape(c.textContent))
                    "tab" -> html.append('\t')
                    "br" -> if (c.at("type") == "page") html.append(BREAK) else if (c.at("type") != "column") html.append("<br>")
                    "cr" -> html.append("<br>")
                    "noBreakHyphen" -> html.append('\u2011')
                    "sym" -> c.at("char")?.toIntOrNull(16)?.takeIf { it in 32..0xFFFF }?.let { html.append(escape(symbol(it.toChar(), c.at("font")))) }
                    "fldChar" -> {
                        whole = true
                        when (c.at("fldCharType")) { "begin" -> fieldCode = StringBuilder(); "separate" -> { pageField = pageKind(fieldCode?.toString().orEmpty()); fieldCode = null }; "end" -> { pageField = null; fieldCode = null } }
                    }
                    "instrText" -> { whole = true; fieldCode?.append(c.textContent) }
                    "drawing", "pict", "object" -> { whole = true; picture(html, c) }
                    "AlternateContent" -> { whole = true; (c.child("Choice") ?: c.child("Fallback"))?.let(::content) }
                    "footnoteReference", "endnoteReference" -> { whole = true; note(html, c) }
                }
            }
            content(e)
            val number = data("r", e)
            if (html.isEmpty()) { if (whole && number.isNotEmpty()) out.append("<span class=\"z\"$number data-o=\"1\"></span>"); return }
            val css = runCss(props, paraRun)
            val kind = pageField?.let { " class=\"$it\"" }.orEmpty()
            if (css.isEmpty() && number.isEmpty() && kind.isEmpty()) out.append(html)
            else out.append("<span$kind${if (css.isEmpty()) "" else " style=\"$css\""}$number${if (whole) " data-o=\"1\"" else ""}>").append(html).append("</span>")
        }

        fun note(out: StringBuilder, ref: Element) {
            val kind = if (ref.tag.startsWith("end")) "endnote" else "footnote"
            val body = pack.xml("word/${kind}s.xml")?.children(kind)?.firstOrNull { it.at("id") == ref.at("id") } ?: return
            val n = notes.size + 1
            notes.add("") // keeps the number while the note itself is read
            notes[n - 1] = "<div><sup>$n</sup> ${blocks(body)}</div>"
            out.append("<sup>$n</sup>")
        }

        fun picture(out: StringBuilder, e: Element) {
            val frame = e.child("inline") ?: e.child("anchor")
            val extent = frame?.child("extent")
            var w = extent?.getAttribute("cx")?.toDoubleOrNull()?.div(12700)
            var h = extent?.getAttribute("cy")?.toDoubleOrNull()?.div(12700)
            val shape = e.first("shape")?.getAttribute("style").orEmpty()
            if (w == null) w = Regex("(?:^|;)\\s*width:([\\d.]+)pt").find(shape)?.groupValues?.get(1)?.toDoubleOrNull()
            if (h == null) h = Regex("(?:^|;)\\s*height:([\\d.]+)pt").find(shape)?.groupValues?.get(1)?.toDoubleOrNull()
            val size = (w?.let { "width:${num(it)}pt;" } ?: "")
            val wrap = frame?.takeIf { it.tag == "anchor" }?.let { a ->
                if (a.child("wrapSquare") != null || a.child("wrapTight") != null || a.child("wrapThrough") != null) {
                    if (a.child("positionH")?.first("align")?.textContent == "right") "float:right;margin:0 0 6pt 9pt;" else "float:left;margin:0 9pt 6pt 0;"
                } else null
            }.orEmpty()
            val boxes = e.all("txbxContent")
            val pictures = (e.all("blip").map { it.getAttribute("r:embed") } + e.all("imagedata").map { it.getAttribute("r:id") }).filter { it.isNotEmpty() }
            for (id in pictures) {
                val source = links[id]?.let(pack::picture)
                // one picture keeps the size from the document; in a group each finds its own
                if (source != null) out.append("<img src=\"$source\" style=\"${if (pictures.size == 1) size else ""}$wrap\">")
                else out.append("<span class=\"gone\" style=\"$size$wrap\">Picture in a format the phone can't show</span>")
            }
            for (b in boxes.take(20)) out.append("<span class=\"box\" style=\"${if (boxes.size == 1) size else ""}max-width:100%;box-sizing:border-box;$wrap\">${blocks(b).replace("<p ", "<span class=\"bp\" ").let { inBox(it) }}</span>")
            if (pictures.isEmpty() && boxes.isEmpty() && (e.first("chart") != null || e.first("relIds") != null)) {
                out.append("<span class=\"gone\" style=\"$size${h?.let { "height:${num(it)}pt;" } ?: ""}box-sizing:border-box;max-width:100%\">Chart or diagram (not shown)</span>")
            }
        }

        /** A paragraph may not hold another one in HTML, so the paragraphs of a text box become blocks. */
        fun inBox(html: String) = html.replace("class=\"bp\" style=\"", "style=\"display:block;white-space:pre-wrap;").replace("class=\"bp\" ", "").replace("</p>", "</span>")

        // ---- tables ----

        fun table(t: Element): String {
            val props = t.child("tblPr")
            val chain = generateSequence(style(props?.child("tblStyle")?.at("val"))) { it.base }.toList().asReversed()
            val look = props?.child("tblLook")
            val bits = look?.at("val")?.toIntOrNull(16) ?: 0x04A0
            fun flag(name: String, bit: Int) = look?.at(name)?.let { it in YES } ?: (bits and bit != 0)
            val firstRow = flag("firstRow", 0x20); val lastRow = flag("lastRow", 0x40)
            val firstCol = flag("firstColumn", 0x80); val lastCol = flag("lastColumn", 0x100)
            val rowBands = !flag("noHBand", 0x200); val colBands = !flag("noVBand", 0x400)
            val parts = HashMap<String, MutableList<Element>>()
            for (s in chain) for (c in s.element?.children("tblStylePr").orEmpty()) parts.getOrPut(c.at("type").orEmpty()) { ArrayList() }.add(c)

            val borders = HashMap<String, String>()
            val margins = HashMap<String, Double>().apply { put("left", 5.4); put("right", 5.4); put("top", 0.0); put("bottom", 0.0) }
            fun side(name: String) = when (name) { "start" -> "left"; "end" -> "right"; else -> name }
            fun readMargins(e: Element?, into: HashMap<String, Double>) { for (c in e?.children().orEmpty()) twips(c.at("w"))?.let { into[side(c.tag)] = it } }
            for (pr in chain.map { it.element?.child("tblPr") } + props) {
                for (b in pr?.child("tblBorders")?.children().orEmpty()) border(b)?.let { borders[side(b.tag)] = it }
                readMargins(pr?.child("tblCellMar"), margins)
            }
            val basePara = chain.fold(emptyMap<String, String>()) { m, s -> m + paraProps(s.element?.child("pPr")) }
            val baseRun = chain.fold(emptyMap<String, String>()) { m, s -> m + runProps(s.element?.child("rPr")) }

            val grid = t.child("tblGrid")?.children("gridCol").orEmpty().map { twips(it.at("w")) ?: 0.0 }
            val rows = ArrayList<Element>()
            fun collect(e: Element) { for (c in e.children()) when (c.tag) { "tr" -> rows.add(c); "sdt" -> c.child("sdtContent")?.let(::collect); "ins", "customXml" -> collect(c) } }
            collect(t)

            class Cell(val e: Element, val col: Int, val span: Int, val merge: String?) { var down = 1 }
            val table = rows.map { r ->
                var col = r.child("trPr")?.child("gridBefore")?.at("val")?.toIntOrNull()?.coerceIn(0, 200) ?: 0
                val cells = ArrayList<Element>()
                fun find(e: Element) { for (c in e.children()) when (c.tag) { "tc" -> cells.add(c); "sdt" -> c.child("sdtContent")?.let(::find); "ins", "customXml" -> find(c) } }
                find(r)
                cells.map { c ->
                    val pr = c.child("tcPr")
                    val span = pr?.child("gridSpan")?.at("val")?.toIntOrNull()?.coerceIn(1, 200) ?: 1
                    Cell(c, col, span, pr?.child("vMerge")?.let { it.at("val") ?: "continue" }).also { col += span }
                }
            }
            table.forEachIndexed { r, cells ->
                for (c in cells) if (c.merge == "restart") {
                    var k = r + 1
                    while (k < table.size && table[k].any { it.col == c.col && it.merge == "continue" }) { c.down++; k++ }
                }
            }
            val columns = maxOf(grid.size, table.maxOfOrNull { row -> row.maxOfOrNull { it.col + it.span } ?: 0 } ?: 0)

            val out = StringBuilder()
            val css = StringBuilder()
            val total = grid.sum()
            val width = props?.child("tblW")
            when {
                width?.at("type") == "pct" -> css.append("width:${num(((width.at("w")?.trimEnd('%')?.toDoubleOrNull() ?: 5000.0) / if (width.at("w")?.endsWith("%") == true) 1.0 else 50.0).coerceIn(1.0, 100.0))}%;")
                total > 0 -> css.append("width:${num(total)}pt;table-layout:fixed;")
            }
            when (props?.child("jc")?.at("val")) { "center" -> css.append("margin-left:auto;margin-right:auto;"); "right", "end" -> css.append("margin-left:auto;") 
                else -> twips(props?.child("tblInd")?.at("w"))?.let { css.append("margin-left:${num(it)}pt;") } }
            out.append("<table style=\"$css\"${data("t", t)}>")
            if (total > 0) out.append("<colgroup>").append(grid.joinToString("") { "<col style=\"width:${num(it)}pt\">" }).append("</colgroup>")
            table.forEachIndexed { r, cells ->
                val rowPr = rows[r].child("trPr")
                val rowHeight = twips(rowPr?.child("trHeight")?.at("val"))
                out.append("<tr${rowHeight?.let { " style=\"height:${num(it)}pt\"" } ?: ""}>")
                val before = cells.firstOrNull()?.col ?: 0
                if (before > 0) out.append("<td colspan=\"$before\"></td>")
                for (c in cells) {
                    if (c.merge == "continue" && r > 0 && table[r - 1].any { it.col == c.col && it.merge != null }) continue
                    // the style's special parts, weakest first
                    val kinds = ArrayList<String>()
                    val dataRow = if (firstRow) r - 1 else r
                    val dataCol = if (firstCol) c.col - 1 else c.col
                    if (colBands && dataCol >= 0) kinds += if (dataCol % 2 == 0) "band1Vert" else "band2Vert"
                    if (rowBands && dataRow >= 0) kinds += if (dataRow % 2 == 0) "band1Horz" else "band2Horz"
                    val isLastCol = c.col + c.span >= columns
                    if (firstCol && c.col == 0) kinds += "firstCol"
                    if (lastCol && isLastCol) kinds += "lastCol"
                    if (firstRow && r == 0) kinds += "firstRow"
                    if (lastRow && r == table.size - 1 && table.size > 1) kinds += "lastRow"
                    val special = kinds.flatMap { parts[it].orEmpty() }
                    val bottomRow = r + c.down >= table.size
                    val line = HashMap<String, String?>()
                    line["top"] = borders[if (r == 0) "top" else "insideH"]
                    line["bottom"] = borders[if (bottomRow) "bottom" else "insideH"]
                    line["left"] = borders[if (c.col == 0) "left" else "insideV"]
                    line["right"] = borders[if (isLastCol) "right" else "insideV"]
                    var fill: String? = null
                    var para = basePara; var run = baseRun
                    val pad = HashMap(margins)
                    for (pr in chain.map { it.element?.child("tcPr") }) shade(pr?.child("shd"))?.let { fill = it }
                    for (s in special) {
                        para = para + paraProps(s.child("pPr")); run = run + runProps(s.child("rPr"))
                        val pr = s.child("tcPr")
                        shade(pr?.child("shd"))?.let { fill = it }
                        for (b in pr?.child("tcBorders")?.children().orEmpty()) border(b)?.let {
                            when (b.tag) { "insideH" -> if (!bottomRow) line["bottom"] = it; "insideV" -> if (!isLastCol) line["right"] = it; else -> line[side(b.tag)] = it }
                        }
                    }
                    val own = c.e.child("tcPr")
                    for (b in own?.child("tcBorders")?.children().orEmpty()) border(b)?.let { line[side(b.tag)] = it }
                    shade(own?.child("shd"))?.let { fill = it }
                    readMargins(own?.child("tcMar"), pad)
                    val td = StringBuilder("padding:${listOf("top", "right", "bottom", "left").joinToString(" ") { num(pad[it] ?: 0.0) + "pt" }};")
                    for ((s, v) in line) if (v != null && v != "none") td.append("border-$s:$v;")
                    fill?.takeIf { it != "auto" }?.let { td.append("background:#$it;" + if (isDark(it)) "color:#fff;" else "") }
                    when (own?.child("vAlign")?.at("val")) { "center" -> td.append("vertical-align:middle;"); "bottom" -> td.append("vertical-align:bottom;") }
                    if (own?.child("textDirection")?.at("val") in setOf("btLr", "tbRl")) td.append("writing-mode:vertical-rl;")
                    out.append("<td style=\"$td\"${data("c", c.e)}")
                    if (c.span > 1) out.append(" colspan=\"${c.span}\"")
                    if (c.down > 1) out.append(" rowspan=\"${c.down}\"")
                    out.append('>').append(blocks(c.e, para, run)).append("</td>")
                }
                out.append("</tr>")
            }
            return out.append("</table>").toString()
        }
    }

    private fun twips(value: String?): Double? = value?.toDoubleOrNull()?.div(20)?.coerceIn(-2000.0, 4000.0)

    private val TAGS = Regex("<[^>]*>")
    private const val EDITOR_CSS = ".z{display:none}#paper{position:relative;margin:8px auto;background:#fff;color:#000;box-sizing:border-box;overflow-wrap:break-word}#flow{display:flow-root;position:relative}" +
        "#floats{height:0}.fp{float:left;clear:both;width:0}.fg{float:left;clear:both;width:100%;position:relative}.cover{position:absolute;left:0;right:0;background:#fff;z-index:2;pointer-events:none}.strip{position:absolute;left:0;right:0;background:#525659;height:12px}p[data-k],p[data-n],p[style*=\"text-indent:-\"]{padding-top:var(--push,0)}" +
        ".hf{position:absolute;z-index:3;pointer-events:none;color:#555;overflow:hidden}.tw{position:relative}.tw>table{position:absolute;left:0}.tw>table.mid{right:0}tr.gap>td{border:0!important;padding:0!important;background:none!important}" +
        ".brk{position:relative;background:none;margin:0;height:0;overflow:hidden;-webkit-user-select:none;user-select:none}#doc{outline:none}#doc.on{-webkit-user-modify:read-write}#doc.on .brk::after{content:'Page break';position:absolute;top:1px;left:0;right:0;text-align:center;font:10px sans-serif;color:#888;border-top:1px dashed #aaa}" +
        "#doc.on [data-lock]{background:#f3f4f6}.kb::before{content:'\u2022';display:inline-block;text-indent:0;min-width:18pt}.kn::before{min-width:18pt}"
    private const val BREAK = "\u0001"
    private val YES = setOf("1", "true", "on")
    private val NO = setOf("0", "false", "off", "none")
    private val ROMAN = listOf(1000 to "m", 900 to "cm", 500 to "d", 400 to "cd", 100 to "c", 90 to "xc", 50 to "l", 40 to "xl", 10 to "x", 9 to "ix", 5 to "v", 4 to "iv", 1 to "i")
    private val THEME_NAMES = mapOf(
        "text1" to "dk1", "dark1" to "dk1", "text2" to "dk2", "dark2" to "dk2", "background1" to "lt1", "light1" to "lt1",
        "background2" to "lt2", "light2" to "lt2", "hyperlink" to "hlink", "followedHyperlink" to "folHlink"
    )
    private val HIGHLIGHTS = mapOf(
        "yellow" to "FFFF00", "green" to "00FF00", "cyan" to "00FFFF", "magenta" to "FF00FF", "blue" to "0000FF", "red" to "FF0000",
        "darkBlue" to "000080", "darkCyan" to "008080", "darkGreen" to "008000", "darkMagenta" to "800080", "darkRed" to "800000",
        "darkYellow" to "808000", "darkGray" to "808080", "lightGray" to "C0C0C0", "black" to "000000"
    )
    private val SYMBOLS = mapOf(0xB7 to "•", 0xA7 to "▪", 0xA8 to "♦", 0xAE to "→", 0xB0 to "°", 0xB1 to "±", 0xB3 to "≥", 0xA3 to "≤", 0xB4 to "×", 0x2D to "−", 0x6D to "μ", 0x57 to "Ω", 0x44 to "Δ")
    private val WINGDINGS = mapOf(
        0x6C to "●", 0x6E to "■", 0x6F to "□", 0x71 to "❑", 0x75 to "◆", 0x76 to "❖", 0x77 to "⬥", 0x9F to "•", 0xA7 to "▪", 0xA8 to "☐",
        0xD8 to "➢", 0xE0 to "→", 0xE8 to "➔", 0xF0 to "⇨", 0xFB to "✗", 0xFC to "✓", 0xFD to "☒", 0xFE to "☑", 0x4A to "☺", 0x46 to "☞"
    )
}
