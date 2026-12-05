// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.reader

import android.graphics.Bitmap
import android.os.Build
import android.view.MotionEvent
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.ebook.feature.reader.PageTap
import app.ebook.feature.reader.WebViewTaps
import app.ebook.feature.reader.WordTap
import app.ebook.importing.PlatformPageText
import app.ebook.importing.PlatformPdfPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Loads a real WebView and a real text PDF. A tap at a known word's rectangle
 * must resolve to that word's offset, and the first line must sit at the top
 * of the bitmap rather than its mirror.
 */
@RunWith(AndroidJUnit4::class)
class TapOnWordInstrumentedTest {
    @Test fun aTapOnTheSecondWebViewResolvesThatWord() {
        val chapter = "Alpha word sits in the first resource. Beta"
        val html = """
            <html><body style="margin:0;font-size:28px">
            <p id="beta" style="font-size:48px;margin:0">Beta</p>
            </body></html>
        """.trimIndent()
        val scenario = ActivityScenario.launch<android.app.Activity>(
            android.content.Intent().setClassName("app.ebook.reader.fdroid", "app.ebook.reader.TapHostActivity"),
        )
        val tapped = AtomicReference<Pair<Float, Float>?>(null)
        val script = AtomicReference<String?>(null)
        val ready = CountDownLatch(1)
        scenario.onActivity { activity ->
            val root = activity.findViewById<FrameLayout>(android.R.id.content)
            val web = WebView(activity)
            web.settings.javaScriptEnabled = true
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    ready.countDown()
                }
            }
            root.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 800))
            WebViewTaps.attach(root) { _, x, y -> tapped.set(x to y) }
            web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        }
        assertTrue(ready.await(15, TimeUnit.SECONDS))
        val point = AtomicReference<Pair<Float, Float>?>(null)
        val pointReady = CountDownLatch(1)
        scenario.onActivity { activity ->
            val web = findWeb(activity.findViewById(android.R.id.content))
            web?.evaluateJavascript(
                """
                (function() {
                  var el = document.getElementById('beta');
                  var r = el.getBoundingClientRect();
                  var dpr = window.devicePixelRatio || 1;
                  return JSON.stringify({x: (r.left + r.right) / 2 * dpr, y: (r.top + r.bottom) / 2 * dpr});
                })()
                """.trimIndent(),
            ) { raw ->
                val text = WordTap.parseScriptResult(raw).orEmpty()
                val x = Regex(""""x"\s*:\s*([0-9.]+)""").find(text)?.groupValues?.get(1)?.toFloatOrNull()
                val y = Regex(""""y"\s*:\s*([0-9.]+)""").find(text)?.groupValues?.get(1)?.toFloatOrNull()
                if (x != null && y != null) point.set(x to y)
                pointReady.countDown()
            }
        }
        assertTrue(pointReady.await(10, TimeUnit.SECONDS))
        val at = point.get()
        assertNotNull(at)
        val hit = CountDownLatch(1)
        scenario.onActivity { activity ->
            val web = findWeb(activity.findViewById(android.R.id.content))!!
            val down = System.currentTimeMillis()
            web.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, at!!.first, at.second, 0))
            web.dispatchTouchEvent(MotionEvent.obtain(down, down + 30, MotionEvent.ACTION_UP, at.first, at.second, 0))
            web.evaluateJavascript(WordTap.caretScript(at.first, at.second)) { raw ->
                script.set(raw)
                hit.countDown()
            }
        }
        assertTrue(hit.await(10, TimeUnit.SECONDS))
        assertNotNull("the touch listener did not see the second web view", tapped.get())
        val found = WordTap.resolve(chapter, script.get())
        assertEquals("Beta", found?.first)
        assertEquals(chapter.indexOf("Beta"), found?.second)
        scenario.close()
    }

    @Test fun theFirstPdfLineIsAtTheTopAndATapThereIsOffsetZero() {
        assumeTrue("PdfRenderer text needs API 35", Build.VERSION.SDK_INT >= 35)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "tap-top.pdf")
        file.writeBytes(textPdf())
        val bitmap = PlatformPdfPages.renderBitmap(file, 0, 600)
        val layout = PlatformPageText.layout(file, 0)
        assertNotNull(bitmap)
        assertNotNull(layout)
        val page = layout!!
        if (page.words.isEmpty()) {
            org.junit.Assert.fail("no words: ${page.text.replace('\n', '|')}")
        }
        val first = page.words.first()
        assertTrue("first word is not the title in '${page.text.take(40)}'", page.text.startsWith("Down"))
        assertEquals(0, first.start)
        assertTrue(
            "first line is not in the top half tops=${page.words.joinToString { "${page.text.substring(it.start, it.end)}@${it.top}" }}",
            first.top < 0.5f,
        )
        val midX = (first.left + first.right) / 2f
        val midY = (first.top + first.bottom) / 2f
        assertEquals(0, PageTap.wordStart(page.words, midX, midY))
        val lower = page.words.last()
        assertTrue(lower.start > first.start)
        assertTrue("a lower word is not lower on the page", lower.top > first.top)
        val image = bitmap!!
        val onWord = inkAt(image, midX, midY)
        val mirrored = inkAt(image, midX, 1f - midY)
        assertTrue("box center has no ink ($onWord) while its mirror does ($mirrored)", onWord > mirrored)
        assertEquals(lower.start, PageTap.wordStart(page.words, (lower.left + lower.right) / 2f, (lower.top + lower.bottom) / 2f))
    }

    private fun findWeb(root: android.view.View): WebView? {
        if (root is WebView) return root
        if (root is android.view.ViewGroup) {
            for (index in 0 until root.childCount) {
                findWeb(root.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun inkAt(bitmap: Bitmap, xFraction: Float, yFraction: Float): Int {
        val cx = (xFraction * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val cy = (yFraction * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        var dark = 0
        for (y in (cy - 4)..(cy + 4)) {
            for (x in (cx - 8)..(cx + 8)) {
                if (x !in 0 until bitmap.width || y !in 0 until bitmap.height) continue
                val pixel = bitmap.getPixel(x, y)
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                if (r < 200 || g < 200 || b < 200) dark++
            }
        }
        return dark
    }

    private fun textPdf(): ByteArray {
        // A normal page: title at the top, then paragraphs stepping down the page.
        // PDF user space grows upward, so 740 is near the top of a 792-point page.
        val stream = buildString {
            append("BT /F1 18 Tf 72 740 Td (Down the Rabbit-Hole) Tj ")
            val lines = listOf(
                "Alice was beginning to get very tired of sitting",
                "by her sister on the bank and of having nothing",
                "to do. Once or twice she had peeped into the book",
                "her sister was reading but it had no pictures",
                "or conversations in it and what is the use of a book",
                "without pictures or conversations thought Alice",
            )
            for (line in lines) append("0 -36 Td ($line) Tj ")
            append("ET")
        }
        return pdf(stream)
    }

    private fun pdf(stream: String): ByteArray {
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
            "<< /Length ${stream.length} >>\nstream\n$stream\nendstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        ).map { it.toByteArray() }
        val out = StringBuilder("%PDF-1.4\n")
        val offsets = IntArray(objects.size)
        objects.forEachIndexed { index, body ->
            offsets[index] = out.length
            out.append("${index + 1} 0 obj\n")
            out.append(body.toString(Charsets.US_ASCII))
            out.append("\nendobj\n")
        }
        val xref = out.length
        out.append("xref\n0 ${objects.size + 1}\n")
        out.append("0000000000 65535 f \n")
        offsets.forEach { offset -> out.append("%010d 00000 n \n".format(offset)) }
        out.append("trailer << /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toString().toByteArray(Charsets.US_ASCII)
    }
}
