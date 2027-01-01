package android.print

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.View
import android.webkit.WebView
import com.bspblueprint.kaiyedu.engine.OfficePage
import com.bspblueprint.kaiyedu.engine.OfficeWeb
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Saves a formatted page as a PDF with Android's own web page printing, without the print screen.
 * It lives in this package because the two callbacks it needs can only be made from here.
 */
object PagePrinter {
    private var stage = ""
    private fun at(what: String) { stage = what; Log.i("PagePrinter", what) }

    suspend fun save(context: Context, pages: List<OfficePage>, targets: List<File>) = withContext(Dispatchers.Main) {
        var view = OfficeWeb.create(context)
        try {
            for ((original, target) in pages.zip(targets)) {
                val page = withMargins(original)
                if (!attempt(view, page, target)) {
                    // now and then a web view stops answering; a new one works
                    view.destroy()
                    view = OfficeWeb.create(context)
                    if (!attempt(view, page, target)) throw IOException("The PDF could not be made: the phone did not answer ($stage).")
                }
            }
        } finally {
            view.destroy()
        }
    }

    /**
     * The margins go into the page's own style. Android's print margins can't be trusted: some versions make them
     * four times too large, and with Word's usual margins that leaves no page at all and printing never ends.
     */
    private fun withMargins(page: OfficePage): OfficePage {
        val style = "@page{margin:" + page.margins.joinToString(" ") { String.format(Locale.ROOT, "%.1fpt", it) } + "}"
        return OfficePage(page.name, page.html.replaceFirst("</style>", "$style</style>"), page.width, page.height, page.margins)
    }

    private suspend fun attempt(view: WebView, page: OfficePage, target: File): Boolean = withTimeoutOrNull(25_000) {
        at("loading")
        // it is never on screen, so it has to be given a size before it lays anything out
        val width = (page.width * 96 / 72).toInt().coerceIn(300, 4000)
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, 1200)
        val loaded = CompletableDeferred<Unit>()
        OfficeWeb.load(view, page) { loaded.complete(Unit) }
        loaded.await()
        at("loaded")
        delay(300)
        print(view, page, target)
        true
    } ?: false

    private suspend fun print(view: WebView, page: OfficePage, target: File) = suspendCancellableCoroutine<Unit> { wait ->
        fun mils(points: Float) = (points / 72 * 1000).toInt()
        val look = PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize("page", "page", mils(page.width), mils(page.height)))
            .setResolution(PrintAttributes.Resolution("pdf", "pdf", 300, 300))
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .build()
        val adapter = view.createPrintDocumentAdapter("document")
        val stop = CancellationSignal()
        wait.invokeOnCancellation { stop.cancel() }
        fun fail(why: CharSequence?) { if (wait.isActive) wait.resumeWithException(IOException("The PDF could not be made" + (why?.let { ": $it" } ?: "."))) }
        at("layout")
        adapter.onStart()
        adapter.onLayout(null, look, stop, object : PrintDocumentAdapter.LayoutResultCallback() {
            override fun onLayoutFinished(info: PrintDocumentInfo?, changed: Boolean) {
                at("writing")
                val file = ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)
                adapter.onWrite(arrayOf(PageRange.ALL_PAGES), file, stop, object : PrintDocumentAdapter.WriteResultCallback() {
                    override fun onWriteFinished(pages: Array<out PageRange>?) {
                        at("written")
                        runCatching { file.close() }
                        adapter.onFinish()
                        if (wait.isActive) wait.resume(Unit)
                    }
                    override fun onWriteFailed(error: CharSequence?) { runCatching { file.close() }; fail(error) }
                    override fun onWriteCancelled() { runCatching { file.close() }; fail(null) }
                })
            }
            override fun onLayoutFailed(error: CharSequence?) = fail(error)
            override fun onLayoutCancelled() = fail(null)
        }, Bundle())
    }
}
