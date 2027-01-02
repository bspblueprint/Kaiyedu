package com.bspblueprint.kaiyedu.engine

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** One screen of a formatted document: a Word document, or one sheet of a workbook. Sizes are in points. */
class OfficePage(
    val name: String,
    val html: String,
    val width: Float,
    val height: Float,
    /** top, right, bottom, left */
    val margins: List<Float>,
    /** The same document as separate pages that can be edited. It is given the script from assets/word-page.js. */
    val editor: ((script: String) -> String)? = null
)

/** The zip file that a .docx or .xlsx is, and its XML parts. */
internal class OfficePackage(file: File) : Closeable {
    private val zip = ZipFile(file)
    private var pictureBytes = 0L

    fun has(part: String) = zip.getEntry(part) != null

    fun bytes(part: String, limit: Long = 64L * 1024 * 1024): ByteArray? {
        val entry = zip.getEntry(part) ?: return null
        zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > limit) throw IOException("The document is too large to open")
            }
            return out.toByteArray()
        }
    }

    fun checked(part: String): ByteArray? = bytes(part)?.also {
        // Office files never carry a DTD; refusing one blocks "entity" tricks in hostile files
        val head = String(it, 0, minOf(it.size, 4096), Charsets.ISO_8859_1).replace("\u0000", "")
        if ("<!DOCTYPE" in head) throw IOException("The file is not a valid Office document")
    }

    fun xml(part: String): Element? = checked(part)?.let { data ->
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        builder.parse(ByteArrayInputStream(data)).documentElement
    }

    /** Link id to target part, for the links of [part]. Links to the web are left out. */
    fun links(part: String): Map<String, String> {
        val folder = part.substringBeforeLast('/', "")
        val root = xml("$folder/_rels/${part.substringAfterLast('/')}.rels") ?: return emptyMap()
        return root.all("Relationship").filter { it.getAttribute("TargetMode") != "External" }
            .associate { it.getAttribute("Id") to resolve(folder, it.getAttribute("Target")) }
    }

    private fun resolve(folder: String, target: String): String {
        if (target.startsWith("/")) return target.drop(1)
        val path = ArrayDeque(folder.split('/').filter { it.isNotEmpty() })
        for (step in target.split('/')) if (step == "..") path.removeLastOrNull() else if (step != ".") path.addLast(step)
        return path.joinToString("/")
    }

    /** A picture as a data address, or null if a web view can't show its type. */
    fun picture(part: String): String? {
        val type = when (part.substringAfterLast('.').lowercase()) {
            "png" -> "png"; "jpg", "jpeg" -> "jpeg"; "gif" -> "gif"; "bmp" -> "bmp"; "webp" -> "webp"; "svg" -> "svg+xml"
            else -> return null
        }
        val data = runCatching { bytes(part, 20L * 1024 * 1024) }.getOrNull() ?: return null
        pictureBytes += data.size
        if (pictureBytes > 40L * 1024 * 1024) return null
        return "data:image/$type;base64," + java.util.Base64.getEncoder().encodeToString(data)
    }

    override fun close() = zip.close()
}

internal val Node.tag: String get() = nodeName.substringAfter(':')

internal fun Element.children(): List<Element> {
    val out = ArrayList<Element>()
    var node = firstChild
    while (node != null) { if (node is Element) out.add(node); node = node.nextSibling }
    return out
}

internal fun Element.children(name: String): List<Element> = children().filter { it.tag == name }

internal fun Element.child(name: String): Element? {
    var node = firstChild
    while (node != null) { if (node is Element && node.tag == name) return node; node = node.nextSibling }
    return null
}

internal fun Element.all(name: String): List<Element> {
    val out = ArrayList<Element>()
    fun walk(e: Element) { for (c in e.children()) { if (c.tag == name) out.add(c); walk(c) } }
    walk(this)
    return out
}

internal fun Element.first(name: String): Element? {
    for (c in children()) { if (c.tag == name) return c; c.first(name)?.let { return it } }
    return null
}

/** An attribute with or without Word's "w:" in front; null if it is not there. */
internal fun Element.at(name: String): String? = when {
    hasAttribute("w:$name") -> getAttribute("w:$name")
    hasAttribute(name) -> getAttribute(name)
    else -> null
}

internal fun escape(text: String): String {
    val out = StringBuilder(text.length + 16)
    for (c in text) when (c) {
        '<' -> out.append("&lt;"); '>' -> out.append("&gt;"); '&' -> out.append("&amp;"); '"' -> out.append("&quot;")
        else -> if (c >= ' ' || c == '\n' || c == '\t') out.append(c)
    }
    return out.toString()
}

/** Nothing from a file goes into the page's CSS unless it is exactly a colour or a number. */
internal fun hex(value: String?): String? = value?.takeIf { it.length == 6 && it.all { c -> c.isDigit() || c.lowercaseChar() in 'a'..'f' } }?.uppercase()

internal fun isDark(hex: String): Boolean {
    val n = hex.toInt(16)
    return (n shr 16 and 255) * 0.299 + (n shr 8 and 255) * 0.587 + (n and 255) * 0.114 < 110
}

/** Lighter for a positive [tint], darker for a negative one, as Office does it. */
internal fun tinted(hex: String, tint: Double): String {
    if (tint == 0.0) return hex
    val n = hex.toInt(16)
    val r = (n shr 16 and 255) / 255.0; val g = (n shr 8 and 255) / 255.0; val b = (n and 255) / 255.0
    val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
    var l = (max + min) / 2
    val s = if (d == 0.0) 0.0 else d / (1 - Math.abs(2 * l - 1))
    val h = when { d == 0.0 -> 0.0; max == r -> ((g - b) / d).mod(6.0); max == g -> (b - r) / d + 2; else -> (r - g) / d + 4 }
    l = if (tint < 0) l * (1 + tint) else l + (1 - l) * tint
    val c = (1 - Math.abs(2 * l - 1)) * s; val x = c * (1 - Math.abs(h.mod(2.0) - 1)); val m = l - c / 2
    val (r2, g2, b2) = when (h.toInt()) {
        0 -> Triple(c, x, 0.0); 1 -> Triple(x, c, 0.0); 2 -> Triple(0.0, c, x); 3 -> Triple(0.0, x, c); 4 -> Triple(x, 0.0, c); else -> Triple(c, 0.0, x)
    }
    fun part(v: Double) = Math.round((v + m) * 255).toInt().coerceIn(0, 255).toString(16).padStart(2, '0')
    return (part(r2) + part(g2) + part(b2)).uppercase()
}

/** The theme's colours (dk1, lt1, accent1...) and fonts ("major", "minor"). */
internal class OfficeTheme(root: Element?) {
    val colors: Map<String, String> = root?.first("clrScheme")?.children().orEmpty().mapNotNull { c ->
        val v = c.children().firstOrNull() ?: return@mapNotNull null
        hex(if (v.tag == "sysClr") v.getAttribute("lastClr") else v.getAttribute("val"))?.let { c.tag to it }
    }.toMap()
    val fonts: Map<String, String> = listOf("major", "minor").mapNotNull { k ->
        root?.first("${k}Font")?.child("latin")?.getAttribute("typeface")?.takeIf { it.isNotEmpty() }?.let { k to it }
    }.toMap()
}

/** The file's font first, then the nearest kind that every phone has. */
internal fun fontCss(name: String): String {
    val safe = name.filter { it.isLetterOrDigit() || it == ' ' || it == '-' }
    val low = safe.lowercase()
    val kind = when {
        listOf("courier", "consol", "mono", "menlo", "code").any { it in low } -> "monospace"
        "sans" !in low && listOf("times", "cambria", "georgia", "garamond", "serif", "roman", "book", "palatino", "latha").any { it in low } -> "serif"
        else -> "sans-serif"
    }
    return "'$safe',$kind"
}

internal fun num(v: Double): String = String.format(java.util.Locale.ROOT, "%.2f", v).trimEnd('0').trimEnd('.')
