package com.bspblueprint.kaiyedu.engine

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** How the text at the cursor looks, for the toolbar. */
data class WordLook(
    val undo: Boolean = false, val redo: Boolean = false, val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false, val strike: Boolean = false,
    val size: Double = 0.0, val align: String = "", val list: String = "", val style: String = ""
)

/**
 * A Word document shown as separate pages, which can be edited on the page. The page itself is assets/word-page.js:
 * the only script that runs here, as everything from the document is escaped and the page's rules block other scripts.
 * Make and use it on the main thread.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class WordPage(context: Context, private val file: File, page: OfficePage) {
    private val main = Handler(Looper.getMainLooper())
    private val folder = context.cacheDir
    // the page's numbers belong to the file as it was opened, so each save starts from that version
    private val opened = File.createTempFile("word", ".docx", folder).also { file.copyTo(it, overwrite = true) }
    private val kept = File.createTempFile("word", ".docx", folder).also { file.copyTo(it, overwrite = true) }
    private val lock = Any()
    private var waiting: ((String?) -> Unit)? = null
    private var quiet = false

    var place by mutableStateOf(""); private set
    var ready by mutableStateOf(false); private set
    var changed by mutableStateOf(false); private set
    var styles by mutableStateOf(emptyList<String>()); private set
    var look by mutableStateOf(WordLook()); private set
    var failed by mutableStateOf(false); private set

    val view: WebView = OfficeWeb.create(context).apply {
        settings.javaScriptEnabled = true
        addJavascriptInterface(this@WordPage, "Host")
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                failed = true
                finish("The page ran out of memory.")
                return true
            }
        }
        val script = context.assets.open("word-page.js").use { it.readBytes().decodeToString() }
        loadDataWithBaseURL(null, (page.editor ?: throw IOException("This document can't be shown as pages."))(script), "text/html", "utf-8", null)
    }

    /** Called by the page, on a thread of its own. */
    @JavascriptInterface
    fun event(type: String, value: String) {
        if (type == "content") {
            val problem = synchronized(lock) { write(value) }
            main.post { finish(problem) }
            return
        }
        main.post {
            when (type) {
                "page" -> place = value.replace("/", " of ")
                "changed" -> changed = true
                "ready" -> { styles = JSONArray(value).let { a -> List(a.length()) { a.getString(it) } }; ready = true }
                "state" -> JSONObject(value).let { o ->
                    look = WordLook(
                        o.optBoolean("undo"), o.optBoolean("redo"), o.optBoolean("b"), o.optBoolean("i"), o.optBoolean("u"), o.optBoolean("x"),
                        o.optDouble("size", 0.0), o.optString("align"), o.optString("list"), o.optString("style")
                    )
                }
            }
        }
    }

    private fun write(state: String): String? {
        val fresh = File.createTempFile("word", ".docx", folder)
        return try {
            WordSaver.save(opened, state, fresh)
            WordHtml.convert(fresh) // the new file must open again before it may replace the old one
            if (!fresh.renameTo(file)) fresh.copyTo(file, overwrite = true)
            null
        } catch (e: Exception) {
            (e as? IOException)?.message ?: "The document could not be saved."
        } catch (e: OutOfMemoryError) {
            "The phone ran out of memory for this file."
        } catch (e: StackOverflowError) {
            "The document could not be saved."
        } finally {
            fresh.delete()
        }
    }

    private fun finish(problem: String?) {
        if (problem == null && !quiet) {
            changed = false
            view.evaluateJavascript("K.saved()", null)
            file.copyTo(kept, overwrite = true)
        }
        val done = waiting
        waiting = null
        done?.invoke(problem)
    }

    fun edit(on: Boolean) {
        if (on) view.requestFocus()
        view.evaluateJavascript("K.edit($on)", null)
    }

    fun run(name: String, value: String = "") = view.evaluateJavascript("K.run(${JSONObject.quote(name)},${JSONObject.quote(value)})", null)

    /** [done] gets null, or what went wrong. */
    fun save(done: (String?) -> Unit) {
        quiet = false
        waiting = done
        view.evaluateJavascript("K.save()", null)
    }

    /** The app goes to the background: what was typed must not be lost if Android closes it. */
    fun saveQuietly() {
        if (!changed || waiting != null || failed) return
        quiet = true
        view.evaluateJavascript("K.save()", null)
    }

    /** Puts the file back as it was at the last save. */
    fun discard() = synchronized(lock) { kept.copyTo(file, overwrite = true); changed = false }

    fun close() {
        view.destroy()
        opened.delete()
        kept.delete()
    }
}
