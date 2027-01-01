package com.bspblueprint.kaiyedu.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** An open PDF that draws one page at a time, when the screen needs it. So any number of pages can be shown. */
class PdfPages private constructor(private val renderer: PdfRenderer) {
    val count: Int = renderer.pageCount
    private val lock = Mutex() // PdfRenderer allows only one open page at a time
    private var closed = false

    suspend fun render(index: Int, widthPx: Int = 1080): Bitmap? = withContext(Dispatchers.IO) {
        lock.withLock {
            if (closed) return@withLock null
            renderer.openPage(index).use { page ->
                val height = (widthPx.toLong() * page.height / page.width).coerceIn(1, 6000).toInt()
                val bitmap = Bitmap.createBitmap(widthPx, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            }
        }
    }

    fun close() {
        CoroutineScope(Dispatchers.IO).launch { lock.withLock { if (!closed) { closed = true; renderer.close() } } }
    }

    companion object {
        suspend fun open(file: File): PdfPages = withContext(Dispatchers.IO) {
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                PdfPages(PdfRenderer(descriptor))
            } catch (e: SecurityException) {
                descriptor.close()
                throw IOException("This PDF is locked with a password, which the app can't open yet.")
            } catch (e: Exception) {
                descriptor.close()
                throw IOException("This PDF is damaged and can't be opened.", e)
            }
        }
    }
}
