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
        val long = (1..150).joinToString("") { "<p>line $it</p>" }
        val adjust = "<style>*{-webkit-print-color-adjust:exact}</style>"
        val cases = listOf(
            "one" to "<p>hi</p>", "one again" to "<p>hi</p>", "long" to long, "long again" to long,
            "brk0" to "<p>a</p><div style='height:0;break-after:page'></div><p>b</p>",
            "brk10" to "<p>a</p><div style='height:10pt;break-after:page'></div><p>b</p>",
            "brkbefore" to "<p>a</p><p style='break-before:page'>b</p>",
            "adjust long" to adjust + long, "one last" to "<p>hi</p>"
        )
        val out = StringBuilder()
        for ((name, html) in cases) for (margin in listOf(72f, 28f)) {
            val t = System.currentTimeMillis()
            val f = File(c.cacheDir, "probe.pdf")
            val r = runCatching { PagePrinter.save(c, listOf(OfficePage(name, "<html><body>$html</body></html>", 595f, 842f, listOf(margin, margin, margin, margin))), listOf(f)) }
            out.append("$name/$margin ${if (r.isSuccess) "ok" else r.exceptionOrNull()?.message} ${f.length()} ${System.currentTimeMillis() - t}ms; ")
        }
        throw AssertionError(out.toString())
    }
}
