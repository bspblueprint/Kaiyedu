package com.bspblueprint.kaiyedu.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/** Shows a cell's number the way its Excel format says: decimals, thousands, per cent, currency, dates, colours. */
internal class CellFormat(code: String) {
    class Shown(val text: String, val color: String?)

    private class Section(val raw: String) {
        val color: String?
        val test: Pair<String, Double>?
        val tokens = ArrayList<Pair<Char, String>>() // 'x' = literal, 'f' = format characters, '@' = the cell's text
        val isDate: Boolean
        val isGeneral: Boolean

        init {
            var c: String? = null
            var t: Pair<String, Double>? = null
            val plain = StringBuilder()
            fun flush() { if (plain.isNotEmpty()) { tokens += 'f' to plain.toString(); plain.setLength(0) } }
            fun literal(s: String) { flush(); tokens += 'x' to s }
            var i = 0
            while (i < raw.length) {
                when (val ch = raw[i]) {
                    '"' -> { val end = raw.indexOf('"', i + 1).let { if (it < 0) raw.length else it }; literal(raw.substring(i + 1, end)); i = end }
                    '\\' -> { if (i + 1 < raw.length) literal(raw[i + 1].toString()); i++ }
                    '_' -> { literal(" "); i++ }
                    '*' -> i++
                    '[' -> {
                        val end = raw.indexOf(']', i).let { if (it < 0) raw.length else it }
                        val inside = raw.substring(i + 1, end)
                        val match = Regex("(<=|>=|<>|<|>|=)(-?[\\d.]+)").matchEntire(inside)
                        when {
                            inside.lowercase() in COLORS -> c = COLORS[inside.lowercase()]
                            match != null -> t = match.groupValues[1] to (match.groupValues[2].toDoubleOrNull() ?: 0.0)
                            inside.startsWith("$") -> literal(inside.drop(1).substringBefore('-'))
                            inside.lowercase() in setOf("h", "hh", "m", "mm", "s", "ss") -> plain.append("[$inside]")
                        }
                        i = end
                    }
                    '@' -> { flush(); tokens += '@' to "" }
                    '+' -> if (plain.endsWith("E") || plain.endsWith("e")) plain.append(ch) else literal("+")
                    '$', '₹', '€', '£', '¥', ' ', '(', ')', '!', '&', '~', '{', '}', '=', '<', '>', '\'', '^' -> literal(ch.toString())
                    else -> plain.append(ch)
                }
                i++
            }
            flush()
            color = c; test = t
            val format = tokens.filter { it.first == 'f' }.joinToString("") { it.second }
            isGeneral = format.equals("General", true) || (raw.isBlank())
            isDate = !isGeneral && '0' !in format.replace(Regex("[sS][.,]0+"), "") && '#' !in format && format.any { it in "yYmMdDhHsS" }
        }
    }

    // ##\,##\,##0 is how people write lakhs and crores: commas typed between the digits
    private val sections = split(code.replace(Regex("(?<=[#0?])(?:\\\\,|\",\")(?=[#0?])"), ",")).map { Section(it) }

    /** Dates are stored as day numbers, so a cell is only known to be a date by its format. */
    val isDate: Boolean get() = sections.first().isDate

    fun text(value: String): Shown {
        val s = sections.getOrNull(3) ?: sections.singleOrNull()?.takeIf { one -> one.tokens.any { it.first == '@' } } ?: return Shown(value, null)
        return Shown(s.tokens.joinToString("") { if (it.first == '@') value else if (it.first == 'x') it.second else "" }, s.color)
    }

    fun number(value: Double, date1904: Boolean = false): Shown {
        fun fits(t: Pair<String, Double>) = when (t.first) { "<" -> value < t.second; ">" -> value > t.second; "<=" -> value <= t.second; ">=" -> value >= t.second; "=" -> value == t.second; else -> value != t.second }
        val numeric = sections.take(3)
        val s: Section
        var v = value
        if (numeric.any { it.test != null }) {
            s = numeric.firstOrNull { it.test?.let(::fits) ?: false } ?: numeric.lastOrNull { it.test == null } ?: numeric.last()
        } else if (value < 0 && numeric.size > 1) { s = numeric[1]; v = -value } // the format itself shows the minus
        else s = if (value == 0.0 && numeric.size > 2) numeric[2] else numeric[0]
        if (s.isGeneral) return Shown(s.tokens.joinToString("") { if (it.first == 'x') it.second else general(v) }.ifEmpty { general(v) }, s.color)
        if (s.isDate) return Shown(date(s, v, date1904), s.color)
        return Shown(plain(s, v), s.color)
    }

    private fun plain(s: Section, value: Double): String {
        val format = s.tokens.filter { it.first == 'f' }.joinToString("") { it.second }
        if (format.none { it in "0#?" }) return s.tokens.joinToString("") { if (it.first == '@') general(value) else it.second }
        var v = BigDecimal(value, MathContext(15)).abs()
        repeat(format.count { it == '%' }) { v = v.movePointRight(2) }
        val body = format.replace("%", "")
        if ('/' in body) return sign(value) + fraction(v, body) // such as 1 1/2
        val exponent = Regex("[eE][+-]?0+").find(body)
        val digits = if (exponent != null) body.substring(0, exponent.range.first) else body
        val lastDigit = digits.indexOfLast { it in "0#?" }
        val scale = digits.substring(lastDigit + 1).takeWhile { it == ',' }.length
        v = v.movePointLeft(3 * scale)
        val point = digits.indexOf('.')
        val whole = if (point < 0) digits else digits.substring(0, point)
        val part = if (point < 0) "" else digits.substring(point + 1)
        val most = part.count { it in "0#?" }; val least = part.lastIndexOf('0').let { at -> if (at < 0) 0 else part.substring(0, at + 1).count { it in "0#?" } }
        var tail = ""
        if (exponent != null) {
            val e = if (v.signum() == 0) 0 else v.precision() - v.scale() - 1
            v = v.movePointLeft(e)
            tail = "E" + (if (e < 0) "-" else if ('+' in exponent.value) "+" else "") + Math.abs(e).toString().padStart(exponent.value.count { it == '0' }, '0')
        }
        val text = v.setScale(most, RoundingMode.HALF_UP).toPlainString()
        var left = text.substringBefore('.').padStart(whole.count { it == '0' }, '0')
        if (left == "0" && '0' !in whole && most > 0) left = ""
        var right = text.substringAfter('.', "")
        while (right.length > least && right.endsWith('0')) right = right.dropLast(1)
        val grouped = whole.trimEnd(',').let { ',' in it }
        // ##,##,##0 groups the Indian way: thousands, then pairs
        if (grouped) left = if (Regex(",[#0?]{2},[#0?]{3}|^[#0?]{2},[#0?]{2},").containsMatchIn(whole)) pairs(left) else left.reversed().chunked(3).joinToString(",").reversed()
        val number = left + (if (right.isNotEmpty() || (point >= 0 && most > 0 && least > 0)) ".$right" else "") + tail
        val zero = number.none { it in '1'..'9' }
        // put the number where the format's digits begin, and keep the words around it
        val out = StringBuilder()
        var placed = false
        for ((kind, t) in s.tokens) when (kind) {
            'x' -> out.append(if (placed || t.isNotBlank() || out.isNotEmpty()) t else "")
            'f' -> {
                if (!placed && t.any { it in "0#?" }) {
                    out.append(t.takeWhile { it !in "0#?.," })
                    out.append(number); placed = true
                }
                out.append("%".repeat(t.count { it == '%' }))
                if (t == "-" || t == "/" || t == ":") out.append(t)
            }
            '@' -> out.append(general(value))
        }
        return (if (value < 0 && !zero) "-" else "") + out.toString().trim()
    }

    private fun sign(v: Double) = if (v < 0) "-" else ""

    private fun fraction(v: BigDecimal, format: String): String {
        val max = if (format.substringAfter('/').count { it in "#?0" } > 1) 99 else 9
        val whole = v.toBigInteger(); val rest = v.subtract(BigDecimal(whole)).toDouble()
        if (rest < 0.5 / max) return "$whole"
        val bottom = (1..max).minByOrNull { Math.abs(rest - Math.round(rest * it).toDouble() / it) + it * 1e-9 } ?: 1
        val top = Math.round(rest * bottom)
        return if (top.toInt() == bottom) "${whole.inc()}" else if (whole.signum() == 0) "$top/$bottom" else "$whole $top/$bottom"
    }

    private fun date(s: Section, serial: Double, date1904: Boolean): String {
        if (serial < 0 || serial > 2958466) return general(serial)
        val seconds = Math.round(serial * 86400)
        // Excel thinks 1900 was a leap year, so its first 59 days are one off
        val start = if (date1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, if (serial < 60) 31 else 30, 0, 0)
        val at = start.plusSeconds(seconds)
        val all = s.tokens.filter { it.first == 'f' }.joinToString("") { it.second }
        val half = Regex("(?i)am/pm|a/p").containsMatchIn(all)
        var afterHour = false
        val out = StringBuilder()
        val pattern = Regex("(?i)\\[h+]|\\[m+]|\\[s+]|am/pm|a/p|y+|m+|d+|h+|s+(?:\\.0+)?|.")
        val pieces = s.tokens.flatMap { (k, t) -> if (k == 'f') pattern.findAll(t).map { 'f' to it.value }.toList() else listOf(k to t) }
        pieces.forEachIndexed { i, (kind, t) ->
            if (kind != 'f') { out.append(t); return@forEachIndexed }
            val two = t.length > 1
            fun pad(n: Int) = if (two) n.toString().padStart(2, '0') else n.toString()
            val low = t.lowercase()
            when {
                low.startsWith("[h") -> { out.append(seconds / 3600); afterHour = true }
                low.startsWith("[m") -> out.append(seconds / 60)
                low.startsWith("[s") -> out.append(seconds)
                low == "am/pm" -> out.append(if (at.hour < 12) "AM" else "PM")
                low == "a/p" -> out.append(if (at.hour < 12) "A" else "P")
                low[0] == 'y' -> out.append(if (t.length <= 2) "%02d".format(Locale.ROOT, at.year % 100) else at.year.toString())
                low[0] == 'h' -> { out.append(pad(if (half) (at.hour + 11) % 12 + 1 else at.hour)); afterHour = true }
                low[0] == 's' -> out.append(at.second.toString().padStart(if (low.startsWith("ss")) 2 else 1, '0'))
                low[0] == 'd' -> out.append(when (t.length) { 1, 2 -> pad(at.dayOfMonth); 3 -> at.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH); else -> at.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH) })
                low[0] == 'm' -> {
                    // m is minutes after an hour or before seconds, otherwise the month
                    val next = pieces.drop(i + 1).firstOrNull { it.first == 'f' && it.second[0].isLetter() }?.second?.lowercase()
                    if (t.length <= 2 && (afterHour || next?.startsWith("s") == true)) out.append(pad(at.minute))
                    else out.append(when (t.length) { 1, 2 -> pad(at.monthValue); 3 -> at.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).take(3); 5 -> at.month.name.take(1); else -> at.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) })
                    afterHour = false
                }
                else -> out.append(t)
            }
            if (low[0] in "yd") afterHour = false
        }
        return out.toString()
    }

    companion object {
        private val COLORS = mapOf("red" to "FF0000", "blue" to "0000FF", "green" to "00B050", "black" to "000000", "white" to "FFFFFF", "yellow" to "FFFF00", "magenta" to "FF00FF", "cyan" to "00FFFF",
            "color10" to "008000", "color3" to "FF0000", "color5" to "0000FF", "color9" to "800000", "color46" to "FF6600", "color50" to "339966")

        private fun split(code: String): List<String> {
            val out = ArrayList<String>(); val part = StringBuilder(); var quoted = false; var i = 0
            while (i < code.length) {
                val c = code[i]
                if (c == '\\' && !quoted && i + 1 < code.length) { part.append(c).append(code[++i]) }
                else if (c == ';' && !quoted) { out += part.toString(); part.setLength(0) }
                else { if (c == '"') quoted = !quoted; part.append(c) }
                i++
            }
            return out + part.toString()
        }

        private fun pairs(n: String): String = if (n.length <= 3) n else n.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + n.takeLast(3)

        fun general(v: Double): String {
            val b = BigDecimal(v, MathContext(11)).stripTrailingZeros()
            if (b.signum() == 0) return "0"
            val a = Math.abs(v)
            if (a >= 1e11 || a < 1e-9) return String.format(Locale.ROOT, "%.5E", v).replace(Regex("\\.?0+E"), "E")
            val whole = b.abs().toBigInteger().toString().length
            return b.setScale(maxOf(0, minOf(b.scale(), 10 - whole)), RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        }

        val BUILT_IN = mapOf(
            1 to "0", 2 to "0.00", 3 to "#,##0", 4 to "#,##0.00", 9 to "0%", 10 to "0.00%", 11 to "0.00E+00", 12 to "# ?/?", 13 to "# ??/??",
            14 to "dd-mm-yyyy", 15 to "d-mmm-yy", 16 to "d-mmm", 17 to "mmm-yy", 18 to "h:mm AM/PM", 19 to "h:mm:ss AM/PM", 20 to "h:mm", 21 to "h:mm:ss", 22 to "dd-mm-yyyy h:mm",
            37 to "#,##0;(#,##0)", 38 to "#,##0;[Red](#,##0)", 39 to "#,##0.00;(#,##0.00)", 40 to "#,##0.00;[Red](#,##0.00)",
            41 to "#,##0;(#,##0);\"-\"", 42 to "#,##0;(#,##0);\"-\"", 43 to "#,##0.00;(#,##0.00);\"-\"", 44 to "#,##0.00;(#,##0.00);\"-\"",
            45 to "mm:ss", 46 to "[h]:mm:ss", 47 to "mm:ss.0", 48 to "##0.0E+0", 49 to "@"
        )
    }
}
