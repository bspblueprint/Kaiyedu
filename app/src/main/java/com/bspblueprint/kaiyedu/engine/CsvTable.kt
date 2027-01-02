package com.bspblueprint.kaiyedu.engine

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Shows a .csv or .tsv file as a table, like a sheet. */
object CsvTable {
    private const val MAX_ROWS = 5000
    private const val MAX_COLS = 256

    /** Text files don't say how their letters are stored: UTF-8 if it fits, else the old Windows way. */
    fun decode(bytes: ByteArray): String {
        fun starts(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it].toInt() and 255 == b[it] }
        return when {
            starts(0xEF, 0xBB, 0xBF) -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            starts(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            starts(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> try {
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            } catch (e: CharacterCodingException) {
                String(bytes, Charset.forName("windows-1252"))
            }
        }
    }

    /** The character between the values: the one that splits the first lines most evenly. */
    internal fun separator(text: String): Char {
        val sample = text.lineSequence().filter { it.isNotBlank() }.take(20).map { it.replace(Regex("\"[^\"]*\""), "") }.toList()
        return listOf(',', ';', '\t', '|').maxByOrNull { c ->
            val counts = sample.map { line -> line.count { it == c } }
            val usual = counts.groupingBy { it }.eachCount().filterKeys { it > 0 }.maxByOrNull { it.value } ?: return@maxByOrNull 0
            usual.value * 1000 + usual.key.coerceAtMost(999)
        } ?: ','
    }

    fun rows(source: String, limit: Int = Int.MAX_VALUE): List<List<String>> {
        var text = source
        var sep = separator(text)
        // Excel writes its separator in a first line such as "sep=;"
        Regex("^sep=(.)\\r?\\n").find(text)?.let { sep = it.groupValues[1][0]; text = text.substring(it.range.last + 1) }
        val out = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val value = StringBuilder()
        var quoted = false
        var i = 0
        fun endValue() { row.add(value.toString()); value.setLength(0) }
        fun endRow() { endValue(); if (row.size > 1 || row[0].isNotEmpty()) out.add(row); row = ArrayList() }
        while (i < text.length && out.size < limit) {
            val c = text[i]
            when {
                quoted -> if (c != '"') value.append(c) else if (i + 1 < text.length && text[i + 1] == '"') { value.append('"'); i++ } else quoted = false
                c == '"' && value.isBlank() -> { value.setLength(0); quoted = true }
                c == sep -> endValue()
                c == '\n' -> endRow()
                c == '\r' -> if (i + 1 >= text.length || text[i + 1] != '\n') endRow()
                else -> value.append(c)
            }
            i++
        }
        if (out.size < limit && (value.isNotEmpty() || row.isNotEmpty())) endRow()
        return out
    }

    private val NUMBER = Regex("[-+(]?[₹$€£]?\\s?-?[\\d,]*\\.?\\d+\\s?%?\\)?")

    fun convert(name: String, bytes: ByteArray): OfficePage {
        val all = rows(decode(bytes), MAX_ROWS + 1)
        val rows = all.take(MAX_ROWS)
        val columns = (rows.maxOfOrNull { it.size } ?: 1).coerceIn(1, MAX_COLS)
        val cut = all.size > MAX_ROWS || rows.any { it.size > MAX_COLS }
        // wide enough for nearly all values; very long ones wrap
        val widths = (0 until columns).map { c -> (rows.maxOfOrNull { it.getOrNull(c)?.lines()?.maxOf { l -> l.length } ?: 0 } ?: 0).coerceIn(5, 45) * 6.3 + 8 }
        val body = StringBuilder("<table style=\"width:${num(30 + widths.sum())}pt\"><colgroup><col class=\"h\" style=\"width:30pt\">")
        widths.forEach { body.append("<col style=\"width:${num(it)}pt\">") }
        body.append("</colgroup><thead><tr class=\"h\"><th class=\"corner\"></th>")
        for (c in 0 until columns) body.append("<th>${letters(c)}</th>")
        body.append("</tr></thead><tbody>")
        rows.forEachIndexed { r, row ->
            body.append("<tr><th>${r + 1}</th>")
            for (c in 0 until columns) {
                val v = row.getOrNull(c).orEmpty().trim()
                body.append(if (NUMBER.matches(v)) "<td class=\"n\">" else "<td>").append(escape(v)).append("</td>")
            }
            body.append("</tr>")
        }
        body.append("</tbody></table>")
        if (cut) body.append("<p class=\"note\">This file is very large. Only its first part is shown.</p>")
        val css = "*{-webkit-print-color-adjust:exact;print-color-adjust:exact}html{background:#fff}body{margin:0;font:11pt sans-serif}table{border-collapse:separate;border-spacing:0;table-layout:fixed}" +
            "td{border-right:.75pt solid #d9d9d9;border-bottom:.75pt solid #d9d9d9;padding:2pt 3pt;white-space:pre-wrap;overflow-wrap:break-word;vertical-align:top;line-height:1.2;box-sizing:border-box}.n{text-align:right}" +
            "th{background:#f0f0f0;color:#555;font:9pt sans-serif;border-right:.75pt solid #c8c8c8;border-bottom:.75pt solid #c8c8c8;padding:0;position:sticky;left:0;z-index:3;box-sizing:border-box}" +
            "thead th{top:0;left:auto;height:15pt;z-index:5}thead th.corner{left:0;z-index:6}.note{color:#666;font:10pt sans-serif;padding:8pt}" +
            "@media print{th,.h{display:none}tr{break-inside:avoid}}"
        val html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><style>$css</style></head><body>$body</body></html>"
        val w = maxOf(842.0, widths.sum() + 60).coerceAtMost(14000.0)
        return OfficePage(name, html, w.toFloat(), (w * 0.707).toFloat(), listOf(28f, 28f, 28f, 28f))
    }

    private fun letters(c: Int): String = if (c < 26) ('A' + c).toString() else letters(c / 26 - 1) + ('A' + c % 26)
}
