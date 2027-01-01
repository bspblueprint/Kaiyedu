package com.bspblueprint.kaiyedu.engine

import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import java.io.ByteArrayOutputStream
import kotlin.math.ceil

/** Draws text with the phone's own fonts, which have every letter, Tamil and ₹ included. */
object PhoneTextDrawer : TextDrawer {
    private fun paint(look: TextLook) = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(look.family, (if (look.bold) Typeface.BOLD else 0) or (if (look.italic) Typeface.ITALIC else 0))
        textSize = look.sizePt
        color = look.color or (0xFF shl 24)
    }

    override fun width(text: String, look: TextLook): Float = paint(look).measureText(text)

    override fun draw(texts: List<DrawnText>, width: Float, height: Float): ByteArray {
        val pdf = PdfDocument()
        try {
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(ceil(width).toInt(), ceil(height).toInt(), 1).create())
            for (t in texts) page.canvas.drawText(t.text, t.x, t.baseline, paint(t.look))
            pdf.finishPage(page)
            return ByteArrayOutputStream().also(pdf::writeTo).toByteArray()
        } finally {
            pdf.close()
        }
    }
}
