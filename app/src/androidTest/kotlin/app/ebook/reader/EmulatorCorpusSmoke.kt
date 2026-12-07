// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.reader

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.ebook.MainActivity
import app.ebook.feature.player.readAloudDisclosurePreferences
import app.ebook.importing.DeviceBookImporter
import app.ebook.tts.bundledVoicePreferences
import app.ebook.ui.theme.themePreferences
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * One book per process. The shell script force-stops the app and returns to
 * the launcher before the next instrumentation, so a dead launcher cannot
 * poison the following format.
 */
@RunWith(AndroidJUnit4::class)
class EmulatorCorpusSmoke {
    @Test fun oneBook() {
        val args = InstrumentationRegistry.getArguments()
        val name = args.getString("book") ?: error("missing book")
        val checks = args.getString("checks").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val corpus = File(args.getString("corpus") ?: "/data/user/0/app.ebook.reader.fdroid/files/ebook-corpus")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        resultsDir = File(target.filesDir, "ebook-results").apply { mkdirs() }
        val paged = checks.any { it == "rotation" || it == "continue" || it == "tap" }
        runBlocking {
            target.bundledVoicePreferences().setEnabled(false)
            target.readAloudDisclosurePreferences().markExplainerGotIt()
            target.readAloudDisclosurePreferences().setContinueWhileTurning(false)
            if (paged) target.themePreferences().setReaderLayout("PAGED")
            if (checks.any { it == "continue" || it == "rotation" }) {
                target.themePreferences().setReaderTextPercent(200)
            }
            if ("continue" in checks) {
                target.readAloudDisclosurePreferences().setPlaybackSpeed(2f)
            }
        }
        val source = File(corpus, name)
        val rows = mutableListOf<String>()
        val since = mark()
        try {
            if (!source.isFile) {
                rows += "FORMAT $name FAIL missing"
                return
            }
            val importer = DeviceBookImporter(target)
            val message = try {
                runBlocking { withTimeout(45_000) { importer.importAll(listOf(Uri.fromFile(source))) } }
            } catch (_: TimeoutCancellationException) {
                "timed out"
            }
            val book = importer.books().maxByOrNull { it.addedAtEpochMs }
            if (message != null || book == null) {
                rows += "FORMAT $name FAIL import ${message ?: "no shelf row"}"
                return
            }
            dismissAnr()
            start(book.id)
            if (!waitForReader(System.nanoTime() + 15_000_000_000L)) {
                rows += "FORMAT $name FAIL open labels=${dump().take(180)}"
                return
            }
            shot("$name-open")
            if ("scroll" in checks) {
                val last = layoutNow(since)
                rows += if (last == "SCROLL") "CHECK scroll-default PASS" else "CHECK scroll-default FAIL layout=$last"
            }
            if (paged && checks.any { it == "rotation" || it == "continue" } && !ensurePaged(since)) {
                rows += "CHECK paged FAIL layout=${layoutNow(since)} labels=${dump().take(120)}"
            }
            if (!tapPlay()) {
                rows += "FORMAT $name FAIL play labels=${dump().take(180)}"
                return
            }
            val highlight = waitHighlight(System.nanoTime() + 12_000_000_000L, since)
            shot("$name-play")
            val notes = mutableListOf<String>()
            if ("tap" in checks) notes += pdfTap(since)
            if ("rotation" in checks) notes += rotate(since)
            if ("continue" in checks) notes += continueOff(since)
            if ("reopen" in checks) notes += reopen(book.id, since)
            val crash = crashes()
            val status = if (highlight && crash.isEmpty() && notes.none { it.contains("FAIL") }) "PASS" else "FAIL"
            val why = buildString {
                append(if (highlight) "highlight" else "highlight-stuck")
                if (crash.isNotEmpty()) append(' ').append(crash)
                if (notes.isNotEmpty()) append(' ').append(notes.joinToString(" "))
            }
            rows += "FORMAT $name $status $why"
            if (appLog(since).contains("webview-render-gone")) rows += "CHECK webview-render-gone SEEN"
        } catch (error: Throwable) {
            rows += "FORMAT $name FAIL ${error.javaClass.simpleName} ${error.message?.take(140)?.replace('\n', ' ')}"
        } finally {
            if (rows.none { it.startsWith("CHECK webview-render-gone") }) {
                rows += "CHECK webview-render-gone ${if (appLog(since).contains("webview-render-gone")) "SEEN" else "NOT-SEEN"}"
            }
            resultsDir.resolve("results.txt").writeText(rows.joinToString("\n") + "\n")
            resultsDir.resolve("$name.log").writeText(appLog(since))
            assertTrue(rows.joinToString("\n"), rows.none { it.contains(" FAIL") })
        }
    }

    private fun rotate(since: String): String {
        val before = relayoutOffsets(appLog(since)).lastOrNull()
        val marked = mark()
        val current = shell("settings get system user_rotation").trim().toIntOrNull() ?: 0
        shell("settings put system accelerometer_rotation 0")
        shell("settings put system user_rotation ${if (current == 0) 1 else 0}")
        val until = System.nanoTime() + 8_000_000_000L
        var after: Int? = null
        while (System.nanoTime() < until) {
            after = relayoutOffsets(appLog(marked)).lastOrNull()
            if (after != null) break
            Thread.sleep(400)
        }
        // Read the tree before turning back. Restoring portrait first made the
        // dump land on a half-rebuilt activity, so a kept offset looked blank.
        val tree = dump()
        val visible = listOf("Alice", "beginning", "tired", "Pause", "Play").any { tree.contains(it) }
        shell("settings put system user_rotation $current")
        val moved = Regex("highlight word=(\\d+)").findAll(appLog(since)).any { (it.groupValues[1].toIntOrNull() ?: 0) > 40 }
        val kept = after != null && if (moved) after > 0 else before == null || after == before
        return if (kept && visible) {
            "rotation PASS offset=$after"
        } else {
            "rotation FAIL before=$before after=$after visible=$visible"
        }
    }

    private fun continueOff(since: String): String {
        if (!appLog(since).contains("reader-layout PAGED")) return "continue FAIL not-paged"
        // The opening of the page still fits for the whole wait. Start on a word
        // near the bottom of this page so the next words are the page boundary.
        val pause = nodes().firstOrNull { it.text == "Pause" }
        if (pause != null) tapAt(pause.bounds.centerX(), pause.bounds.centerY())
        Thread.sleep(300)
        val marked = mark()
        val size = screen()
        val chrome = nodes().filter { it.text == "Play" || it.text == "Pause" }.maxByOrNull { it.bounds.top }
        val baseY = chrome?.bounds?.top ?: (size.second * 0.72f).toInt()
        var best = -1
        var bestX = (size.first * 0.4f).toInt()
        var bestY = (baseY - 80).coerceAtLeast((size.second * 0.4f).toInt())
        for (dy in listOf(36, 90, 160, 240)) {
            val y = (baseY - dy).coerceIn((size.second * 0.32f).toInt(), size.second - 8)
            val x = (size.first * 0.38f).toInt()
            tapAt(x, y)
            val until = System.nanoTime() + 1_600_000_000L
            var offset = -1
            while (System.nanoTime() < until) {
                offset = Regex("tap-word (?:word=\\S+ )?offset=(\\d+)")
                    .findAll(appLog(marked)).lastOrNull()?.groupValues?.get(1)?.toIntOrNull() ?: -1
                if (offset >= 0) break
                Thread.sleep(200)
            }
            if (offset > best) {
                best = offset
                bestX = x
                bestY = y
            }
        }
        val last = Regex("tap-word (?:word=\\S+ )?offset=(\\d+)")
            .findAll(appLog(marked)).lastOrNull()?.groupValues?.get(1)?.toIntOrNull() ?: -1
        if (best > last) tapAt(bestX, bestY)
        val paused = waitLog("off-page pause", System.nanoTime() + 16_000_000_000L, marked)
        val log = appLog(marked)
        val turned = log.contains("page-turn") || log.contains("readium-turn") || log.contains("chapter-advance")
        val pauseAt = Regex("off-page pause at=(\\d+) sentence=(\\d+)").find(log)
        val rows = Regex("off-page check placement=(\\w+) at=(\\d+) sentence=(-?\\d+)").findAll(log).toList()
        val split = rows.groupBy { it.groupValues[3] }.any { (_, hits) ->
            val on = hits.filter { it.groupValues[1] == "on" }.mapNotNull { it.groupValues[2].toIntOrNull() }
            val off = hits.filter { it.groupValues[1] == "off" }.mapNotNull { it.groupValues[2].toIntOrNull() }
            on.isNotEmpty() && off.any { end -> on.any { start -> start < end } }
        }
        val at = pauseAt?.groupValues?.get(1)?.toIntOrNull() ?: -1
        val sentence = pauseAt?.groupValues?.get(2)?.toIntOrNull() ?: -1
        // A sentence that began on this page and later left it pauses at the
        // first off-page word. split records that case. next is a sentence that
        // was already off the page. Either way the page stays put.
        return if (paused && !turned && at >= 0) {
            "continue PASS pauseAt=$at sentence=$sentence tap=$best span=${if (split) "split" else "next"}"
        } else {
            val placement = Regex("off-page check placement=(\\w+)").findAll(log).lastOrNull()?.groupValues?.get(1)
            "continue FAIL paused=$paused turned=$turned tap=$best placement=$placement"
        }
    }

    private fun reopen(id: String, since: String): String {
        // Playback has moved. Leave the reader so the visible page is what is stored,
        // then start a fresh activity on the same book id. The restore line lands
        // after the reader chrome, so one immediate read reports offset=-1.
        finishResumed()
        Thread.sleep(600)
        val marked = mark()
        start(id)
        if (!waitForReader(System.nanoTime() + 12_000_000_000L)) return "reopen FAIL open"
        val until = System.nanoTime() + 8_000_000_000L
        var offset = -1
        var synthetic = false
        while (System.nanoTime() < until) {
            val log = appLog(marked)
            val relayout = Regex("paged-relayout href=\\S+ progression=\\S+ offset=(\\d+)")
                .findAll(log).mapNotNull { it.groupValues[1].toIntOrNull() }.lastOrNull { it > 0 }
            val restored = Regex("restore href=\\S+ progression=\\S+ offset=(\\d+)")
                .findAll(log).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
            offset = relayout ?: restored ?: offset
            synthetic = Regex("restore href=\\S*(spine|page)/\\d+\\.xhtml").containsMatchIn(log)
            if (offset > 0 && !synthetic) break
            Thread.sleep(400)
        }
        return if (offset > 0 && !synthetic) "reopen PASS offset=$offset" else "reopen FAIL offset=$offset synthetic=$synthetic"
    }

    private fun pdfTap(since: String): String {
        // Speech keeps logging offset→index for the playhead. Pause first so the
        // line we read is the tap, not the word the voice had reached.
        val pause = nodes().firstOrNull { it.text == "Pause" }
        if (pause != null) tapAt(pause.bounds.centerX(), pause.bounds.centerY())
        Thread.sleep(300)
        val marked = mark()
        val size = screen()
        // The text block sits in the upper third, under the toolbar. The first line is the
        // title word; lower lines are "tunnel" and "cupboards".
        val points = listOf(0.22f, 0.26f, 0.31f).map { y ->
            (size.first * 0.42f).toInt() to (size.second * y).toInt()
        }
        var index = 0
        var offset = 0
        for ((x, y) in points) {
            tapAt(x, y)
            val until = System.nanoTime() + 2_000_000_000L
            while (System.nanoTime() < until) {
                val hit = Regex("tap-word offset=(\\d+) sentence=(\\d+)")
                    .findAll(appLog(marked)).lastOrNull()
                if (hit != null) {
                    offset = hit.groupValues[1].toIntOrNull() ?: offset
                    index = hit.groupValues[2].toIntOrNull() ?: index
                    break
                }
                Thread.sleep(200)
            }
            if (index > 0 || offset > 40) break
        }
        val chars = Regex("page-shown chars=(\\d+)").findAll(appLog(since)).lastOrNull()
            ?.groupValues?.get(1)?.toIntOrNull() ?: -1
        val turned = appLog(marked).contains("page-turn")
        return if ((index > 0 || offset > 40) && !turned) {
            "pdf-tap PASS index=$index offset=$offset chars=$chars"
        } else {
            "pdf-tap FAIL index=$index offset=$offset chars=$chars turned=$turned"
        }
    }

    private fun relayoutOffsets(log: String): List<Int> =
        Regex("paged-relayout href=\\S+ progression=\\S+ offset=(\\d+)")
            .findAll(log).map { it.groupValues[1].toInt() }.toList()

    private fun start(id: String) {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(target, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("ebook_open_id", id)
        target.startActivity(intent)
        Thread.sleep(800)
    }

    private fun finishResumed() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .forEach { it.finish() }
        }
    }

    private fun layoutNow(since: String): String? =
        Regex("reader-layout (PAGED|SCROLL)").findAll(appLog(since)).lastOrNull()?.groupValues?.get(1)

    private fun ensurePaged(since: String): Boolean {
        val until = System.nanoTime() + 12_000_000_000L
        while (System.nanoTime() < until) {
            if (layoutNow(since) == "PAGED") return true
            val scroll = nodes().firstOrNull { it.text == "Scroll" }
            if (scroll != null) tapAt(scroll.bounds.right + 40, scroll.bounds.centerY())
            Thread.sleep(600)
        }
        return layoutNow(since) == "PAGED"
    }

    private fun tapPlay(): Boolean {
        val until = System.nanoTime() + 12_000_000_000L
        while (System.nanoTime() < until) {
            dismissAnr()
            if (nodes().any { it.text == "Pause" }) return true
            val play = nodes().filter { it.text == "Play" && it.bounds.width() > 8 }.maxByOrNull { it.bounds.top }
            if (play != null) tapAt(play.bounds.centerX(), play.bounds.centerY())
            Thread.sleep(400)
        }
        return nodes().any { it.text == "Pause" }
    }

    private fun waitForReader(deadline: Long): Boolean {
        while (System.nanoTime() < deadline) {
            dismissAnr()
            val labels = dump()
            if (!labels.contains("Import a book") &&
                (labels.contains("Play") || labels.contains("Pause") || labels.contains("Opening"))
            ) {
                return true
            }
            Thread.sleep(300)
        }
        return false
    }

    private fun waitHighlight(deadline: Long, since: String): Boolean {
        val words = mutableSetOf<Int>()
        while (System.nanoTime() < deadline) {
            Regex("highlight word=(-?\\d+)").findAll(appLog(since)).forEach { match ->
                val word = match.groupValues[1].toInt()
                if (word >= 0) words += word
            }
            if (words.size >= 2) return true
            Thread.sleep(400)
        }
        return false
    }

    private fun waitLog(needle: String, deadline: Long, since: String): Boolean {
        while (System.nanoTime() < deadline) {
            if (appLog(since).contains(needle)) return true
            Thread.sleep(400)
        }
        return false
    }

    private fun dismissAnr() {
        val label = nodes().firstOrNull {
            it.text == "Wait" || it.text == "Close app" || it.text == "Allow" ||
                it.text == "Don't allow" || it.text == "Don’t allow"
        } ?: return
        tapAt(label.bounds.centerX(), label.bounds.centerY())
        Thread.sleep(400)
    }

    private fun mark(): String {
        val token = "mark-${System.nanoTime()}"
        shell("log -t EbookTts -p i $token")
        return token
    }

    private fun appLog(token: String): String {
        // ActivityManager fills a short buffer and drops the highlight lines.
        val log = shell("logcat -d -t 16000 -s EbookTts:I AndroidRuntime:E")
        val at = log.lastIndexOf(token)
        return if (at < 0) log else log.substring(at)
    }

    private fun crashes(): String {
        val log = shell("logcat -d -t 80 -s AndroidRuntime:E ActivityManager:E")
        val fatal = log.contains("FATAL EXCEPTION") && log.contains("app.ebook.reader.fdroid")
        val anr = log.contains("ANR in app.ebook.reader.fdroid")
        return when {
            fatal && anr -> "FATAL ANR"
            fatal -> "FATAL"
            anr -> "ANR"
            else -> ""
        }
    }

    private fun screen(): Pair<Int, Int> {
        val match = Regex("(\\d+)x(\\d+)").find(shell("wm size"))
        return (match?.groupValues?.get(1)?.toIntOrNull() ?: 1080) to (match?.groupValues?.get(2)?.toIntOrNull() ?: 2400)
    }

    private lateinit var resultsDir: File

    private fun shot(name: String) {
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        resultsDir.resolve("$safe.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        bitmap.recycle()
    }

    private fun tapAt(x: Int, y: Int) {
        shell("input tap $x $y")
        Thread.sleep(400)
    }

    private fun dump(): String = nodes().map { it.text }.filter { it.isNotBlank() }.joinToString("|")

    private fun nodes(): List<Node> {
        val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow ?: return emptyList()
        val out = mutableListOf<Node>()
        walk(root, out)
        return out
    }

    private fun walk(node: AccessibilityNodeInfo, out: MutableList<Node>) {
        val label = node.text?.toString().orEmpty().ifBlank { node.contentDescription?.toString().orEmpty() }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (label.isNotBlank() || node.isClickable || node.isCheckable) {
            out += Node(label, bounds, node.isCheckable, node.isChecked)
        }
        for (index in 0 until node.childCount) node.getChild(index)?.let { walk(it, out) }
    }

    private fun shell(command: String): String {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
    }

    private data class Node(val text: String, val bounds: Rect, val checkable: Boolean, val checked: Boolean)
}
