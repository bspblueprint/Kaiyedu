package com.bspblueprint.kaiyedu

import android.print.PagePrinter
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.kaiyedu.engine.OfficePage
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ProbeTest {
    @Test fun probe() = runBlocking<Unit> {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val out = StringBuilder()
        suspend fun go(name: String, css: String, m: List<Float>, w: Float = 595f, h: Float = 842f) {
            val t = System.currentTimeMillis()
            val f = File(c.cacheDir, "probe.pdf")
            val html = "<html><head><style>$css body{margin:0}</style></head><body><div style='background:#f00;height:40pt'>x</div>" + (1..90).joinToString("") { "<p>line $it</p>" } + "</body></html>"
            val r = runCatching { PagePrinter.save(c, listOf(OfficePage(name, html, w, h, m)), listOf(f)) }
            val place = if (r.isSuccess) { val p = com.bspblueprint.kaiyedu.engine.PdfPages.open(f); val b = p.render(0, 1000)!!
                fun red(x: Int, y: Int) = b.getPixel(x, y).let { android.graphics.Color.red(it) > 200 && android.graphics.Color.green(it) < 60 }
                val y = (0 until b.height).firstOrNull { red(500, it) } ?: -1
                val x = if (y < 0) -1 else (0 until 1000).first { red(it, y + 3) }; val x2 = if (y < 0) -1 else (999 downTo 0).first { red(it, y + 3) }
                "n${p.count} x$x-$x2 y$y/${b.height}" } else "HANG"
            out.append("$name $place ${System.currentTimeMillis() - t}ms; ")
        }
        fun all(v: Float) = listOf(v, v, v, v)
        for (v in listOf(0f, 28f, 36f, 54f, 71f, 72f, 73f, 90f)) go("m$v", "", all(v))
        go("m72 letter", "", all(72f), 612f, 792f)
        go("css72", "@page{margin:72pt}", all(0f))
        go("css mixed", "@page{margin:72pt 54pt 90pt 36pt}", all(0f))
        go("css72 letter", "@page{margin:72pt}", all(0f), 612f, 792f)
        go("css size", "@page{size:595pt 842pt;margin:72pt}", all(0f))
        go("wide", "", all(28f), 1655f, 1170f)
        throw AssertionError(out.toString())
    }
}
