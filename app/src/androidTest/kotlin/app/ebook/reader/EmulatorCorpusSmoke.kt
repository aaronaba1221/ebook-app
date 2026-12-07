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
import app.ebook.MainActivity
import app.ebook.core.model.Book
import app.ebook.importing.DeviceBookImporter
import app.ebook.tts.bundledVoicePreferences
import app.ebook.feature.player.readAloudDisclosurePreferences
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * One public-domain book per format on a KVM emulator.
 * The phone profile walks every file. The tablet profile opens the EPUB3
 * and checks paged rotation plus playback that stops at the page end.
 */
@RunWith(AndroidJUnit4::class)
class EmulatorCorpusSmoke {
    @Test fun corpus() {
        val args = InstrumentationRegistry.getArguments()
        val profile = args.getString("profile") ?: "phone"
        val corpus = File(args.getString("corpus") ?: "/data/user/0/app.ebook.reader.fdroid/files/ebook-corpus")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        resultsDir = File(target.filesDir, "ebook-results").apply { mkdirs() }
        runBlocking {
            target.bundledVoicePreferences().setEnabled(false)
            target.readAloudDisclosurePreferences().markExplainerGotIt()
            target.readAloudDisclosurePreferences().setContinueWhileTurning(false)
        }
        val names = args.getString("books").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val checks = args.getString("checks").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val files = corpus.listFiles { file -> file.isFile }
            ?.sortedBy { it.name }
            .orEmpty()
            .filter { it.isFile && it.name != "checksums.txt" }
        val wanted = files.filter { names.isEmpty() || it.name in names }
        check(wanted.isNotEmpty()) { "no books in ${corpus.absolutePath}" }
        val importer = DeviceBookImporter(target)
        val shelf = mutableListOf<Pair<File, Book>>()
        val rows = mutableListOf<String>()
        val echo = shell("echo hello")
        rows += "CHECK shell-$profile ${if (echo.contains("hello")) "PASS" else "FAIL out=${echo.take(60).replace('\n', ' ')}"}"
        for (file in wanted) {
            val dest = File(target.cacheDir, file.name)
            dest.writeBytes(file.readBytes())
            val message = try {
                runBlocking { withTimeout(40_000) { importer.importAll(listOf(Uri.fromFile(dest))) } }
            } catch (_: TimeoutCancellationException) {
                "timed out"
            }
            val book = importer.books().maxByOrNull { it.addedAtEpochMs }
            if (message != null || book == null || shelf.any { it.second.id == book.id }) {
                rows += "FORMAT ${file.name} FAIL import ${message ?: "no shelf row"}"
            } else {
                shelf += file to book
            }
        }
        try {
            launch()
            val libraryBy = System.nanoTime() + 20_000_000_000L
            if (!waitForLibrary(libraryBy)) {
                rows += "CHECK library FAIL labels=${lastLabels.take(240)}"
                resultsDir.resolve("ui.xml").writeText(lastDump)
            }
            if ("scroll" in checks) {
                val epub = shelf.firstOrNull { it.first.name == "alice-epub3.epub" }
                if (epub != null) rows += scrollDefault(epub.second)
            }
            for ((file, book) in shelf) {
                rows += try {
                    smokeBook(file, book, checks)
                } catch (error: Throwable) {
                    "FORMAT ${file.name} FAIL ${error.javaClass.simpleName} ${error.message?.take(140)?.replace('\n', ' ')}"
                }
            }
            val epub = shelf.firstOrNull { it.first.name == "alice-epub3.epub" }?.second
            if ("rotation" in checks) {
                rows += if (epub == null) "CHECK paged-rotation FAIL no epub" else runCheck("paged-rotation") { pagedRotation(epub) }
            }
            if ("continue" in checks) {
                rows += if (epub == null) "CHECK continue-off FAIL no epub" else runCheck("continue-off") { continueOff(epub) }
            }
            val crashes = crashes()
            if (crashes.isNotEmpty()) rows += "CHECK process FAIL $crashes"
            val renderGone = appLog().contains("webview-render-gone")
            rows += "CHECK webview-render-gone ${if (renderGone) "SEEN" else "NOT-SEEN"}"
        } finally {
            val report = rows.joinToString("\n") + "\n"
            resultsDir.resolve("results.txt").writeText(report)
        }
        val report = rows.joinToString("\n")
        assertTrue(report, rows.none { it.contains(" FAIL") })
    }

    private fun smokeBook(file: File, book: Book, checks: Set<String>): String {
        val deadline = System.nanoTime() + 22_000_000_000L
        val marked = markBook(file.name)
        if (!openBook(book, deadline)) return "FORMAT ${file.name} FAIL open labels=${lastLabels.take(180)}"
        shot(file.name + "-open")
        val notes = mutableListOf<String>()
        if ("tap" in checks && file.name == "alice-text.pdf") notes += pdfTap(deadline)
        val playBy = minOf(deadline, System.nanoTime() + 12_000_000_000L)
        if (!tapText("Play", playBy)) {
            back()
            return "FORMAT ${file.name} FAIL play labels=${lastLabels.take(120)} ${notes.joinToString(" ")}"
        }
        val highlight = waitHighlight(minOf(deadline, System.nanoTime() + 12_000_000_000L), marked)
        shot(file.name + "-play")
        if ("reopen" in checks && (file.name == "alice-fb2.fb2" || file.name == "alice-xps.xps")) {
            back()
            val reopenMark = markBook(file.name + "-reopen")
            val reopenBy = System.nanoTime() + 45_000_000_000L
            if (!openBook(book, reopenBy)) return "FORMAT ${file.name} FAIL reopen labels=${lastLabels.take(180)}"
            val restore = waitLog("restore href=", reopenBy, reopenMark)
            val log = logSince(reopenMark)
            val offset = Regex("restore href=\\S* offset=(\\d+)").find(log)?.groupValues?.get(1)?.toIntOrNull() ?: -1
            val synthetic = Regex("restore href=\\S*(spine|page)/\\d+\\.xhtml").containsMatchIn(log)
            notes += if (restore && offset > 0 && !synthetic) "reopen PASS offset=$offset" else "reopen FAIL offset=$offset synthetic=$synthetic"
        }
        back()
        val crash = crashes()
        resultsDir.resolve(file.name + ".log").writeText(logSince(marked))
        val status = if (highlight && crash.isEmpty() && notes.none { it.contains("FAIL") }) "PASS" else "FAIL"
        val why = buildString {
            append(if (highlight) "highlight" else "highlight-stuck")
            if (crash.isNotEmpty()) append(" ").append(crash)
            if (notes.isNotEmpty()) append(" ").append(notes.joinToString(" "))
        }
        return "FORMAT ${file.name} $status $why"
    }

    private fun pdfTap(deadline: Long): String {
        val size = screen()
        val logBefore = appLog()
        val points = listOf(0.55f to 0.42f, 0.50f to 0.55f, 0.62f to 0.68f)
        var index = 0
        for ((xf, yf) in points) {
            if (System.nanoTime() > deadline) break
            tapAt((size.first * xf).toInt(), (size.second * yf).toInt())
            Thread.sleep(1500)
            val fresh = appLog().removePrefix(logBefore)
            val hit = Regex("offset→index offset=(\\d+) index=(\\d+)").findAll(fresh).lastOrNull()
            index = hit?.groupValues?.get(2)?.toIntOrNull() ?: 0
            if (index > 0) break
        }
        Thread.sleep(2000)
        val after = appLog()
        val turned = after.contains("page-turn") || after.contains("page-follow skip").not() && after.contains("AUTO_FOLLOW")
        val follow = after.contains("page-follow skip")
        return if (index > 0 && !after.contains("page-turn")) {
            "pdf-tap PASS index=$index followSkip=$follow"
        } else {
            "pdf-tap FAIL index=$index turned=$turned"
        }
    }

    private fun scrollDefault(book: Book): String {
        val deadline = System.nanoTime() + 60_000_000_000L
        if (!openBook(book, deadline)) return "CHECK scroll-default FAIL open labels=${lastLabels.take(180)}"
        val scroll = nodes().firstOrNull { it.text == "Scroll" }
        val checked = nodes().any { it.checkable && it.checked }
        back()
        return if (scroll != null && checked) "CHECK scroll-default PASS" else "CHECK scroll-default FAIL scroll=${scroll != null} checked=$checked"
    }

    private fun relayoutOffsets(log: String): List<Int> =
        Regex("paged-relayout href=\\S+ progression=\\S+ offset=(\\d+)")
            .findAll(log)
            .map { it.groupValues[1].toInt() }
            .toList()

    private fun pagedRotation(book: Book): String {
        val deadline = System.nanoTime() + 25_000_000_000L
        val marked = markBook("rotation")
        if (!ensureReader(book, deadline)) return "CHECK paged-rotation FAIL open labels=${lastLabels.take(180)}"
        if (!waitForPaged(marked, deadline)) return "CHECK paged-rotation FAIL not-paged labels=${lastLabels.take(120)}"
        Thread.sleep(800)
        val before = relayoutOffsets(logSince(marked)).lastOrNull()
        shell("settings put system accelerometer_rotation 0")
        val current = shell("settings get system user_rotation").trim().toIntOrNull() ?: 0
        shell("settings put system user_rotation ${if (current == 0) 1 else 0}")
        Thread.sleep(2500)
        val afterLog = logSince(marked)
        val after = relayoutOffsets(afterLog).lastOrNull()
        val text = dump()
        shell("settings put system user_rotation $current")
        val visible = text.contains("Alice") || text.contains("beginning") || text.contains("tired")
        val kept = before != null && after != null && after == before
        val crash = crashes()
        back()
        return if (kept && visible && crash.isEmpty()) {
            "CHECK paged-rotation PASS offset=$after"
        } else {
            "CHECK paged-rotation FAIL before=$before after=$after visible=$visible $crash"
        }
    }

    private fun continueOff(book: Book): String {
        val deadline = System.nanoTime() + 30_000_000_000L
        val marked = markBook("continue")
        if (!ensureReader(book, deadline)) return "CHECK continue-off FAIL open labels=${lastLabels.take(180)}"
        if (!waitForPaged(marked, deadline)) return "CHECK continue-off FAIL not-paged labels=${lastLabels.take(120)}"
        val playBy = minOf(deadline, System.nanoTime() + 8_000_000_000L)
        if (!tapText("Play", playBy)) {
            back()
            return "CHECK continue-off FAIL play labels=${lastLabels.take(120)}"
        }
        val waitUntil = minOf(deadline, System.nanoTime() + 20_000_000_000L)
        val paused = waitLog("off-page pause", waitUntil, marked)
        val crash = crashes()
        val placement = Regex("off-page check placement=(\\w+)").findAll(logSince(marked)).lastOrNull()?.groupValues?.get(1)
        back()
        return if (paused && crash.isEmpty()) {
            "CHECK continue-off PASS"
        } else {
            "CHECK continue-off FAIL paused=$paused placement=$placement $crash"
        }
    }

    private fun waitForPaged(token: String, deadline: Long): Boolean {
        repeat(3) {
            if (logSince(token).contains("reader-layout PAGED")) return true
            toggleScrollOff()
            val until = minOf(deadline, System.nanoTime() + 4_000_000_000L)
            if (waitLog("reader-layout PAGED", until, token)) return true
        }
        return logSince(token).contains("reader-layout PAGED")
    }

    private fun toggleScrollOff(): Boolean {
        val visible = nodes()
        val scroll = visible.firstOrNull { it.text == "Scroll" } ?: return false
        val switch = visible.filter { it.checkable }.minByOrNull { kotlin.math.abs(it.bounds.centerY() - scroll.bounds.centerY()) }
        if (switch != null && switch.checked) tap(switch)
        else if (switch == null) tapAt(scroll.bounds.right + 80, scroll.bounds.centerY())
        Thread.sleep(800)
        val again = nodes().filter { it.checkable }.minByOrNull { kotlin.math.abs(it.bounds.centerY() - scroll.bounds.centerY()) }
        if (again != null && again.checked) tap(again)
        return nodes().any { it.text == "Scroll" }
    }

    private fun runCheck(name: String, block: () -> String): String = try {
        block()
    } catch (error: Throwable) {
        "CHECK $name FAIL ${error.javaClass.simpleName} ${error.message?.take(140)?.replace('\n', ' ')}"
    }

    private fun inReader(): Boolean {
        val labels = dump()
        return !labels.contains("Import a book") &&
            (labels.contains("Scroll") || labels.contains("Play") || labels.contains("Pause"))
    }

    private fun ensureReader(book: Book, deadline: Long): Boolean {
        if (inReader()) return true
        return openBook(book, deadline)
    }

    private fun onLauncher(): Boolean {
        val labels = dump()
        return labels.contains("Camera") && labels.contains("Chrome") && !labels.contains("Import a book")
    }

    private fun dismissDialogs() {
        val node = nodes().firstOrNull {
            it.text == "Allow" || it.text == "Don't allow" || it.text == "Don’t allow"
        }
        if (node != null) tapAt(node.bounds.centerX(), node.bounds.centerY())
    }

    private fun backToLibrary() {
        dismissDialogs()
        for (attempt in 1..4) {
            val labels = dump()
            if (labels.contains("Allow") || labels.contains("Don’t allow") || labels.contains("Don't allow")) {
                dismissDialogs()
                Thread.sleep(400)
                continue
            }
            if (labels.contains("Import a book") || labels.contains("Accepted file types")) return
            if (onLauncher()) {
                shell("am start -n app.ebook.reader.fdroid/app.ebook.MainActivity")
                Thread.sleep(1200)
                return
            }
            val button = nodes().firstOrNull { it.text == "Back" }
            if (button != null) tapAt(button.bounds.left + 16, button.bounds.centerY())
            else return
            Thread.sleep(500)
        }
    }

    private fun openBook(book: Book, deadline: Long): Boolean {
        backToLibrary()
        if (onLauncher()) {
            shell("am start -n app.ebook.reader.fdroid/app.ebook.MainActivity")
            Thread.sleep(1200)
        }
        repeat(6) {
            if (System.nanoTime() > deadline) return false
            val visible = nodes()
            lastLabels = visible.map { it.text }.filter { it.isNotBlank() }.take(40).joinToString("|")
            val node = visible.firstOrNull { it.text == book.title && it.bounds.width() > 8 }
            if (node != null) {
                tapAt(node.bounds.left + 24, node.bounds.centerY())
                val until = minOf(deadline, System.nanoTime() + 10_000_000_000L)
                if (waitForReader(until)) return true
            }
            swipeUp()
            Thread.sleep(400)
        }
        return false
    }

    private fun waitHighlight(deadline: Long, since: String): Boolean {
        val words = mutableSetOf<Int>()
        val sentences = mutableSetOf<Int>()
        while (System.nanoTime() < deadline) {
            val log = logSince(since)
            Regex("highlight word=(-?\\d+) sentence=(-?\\d+)").findAll(log).forEach { match ->
                val word = match.groupValues[1].toInt()
                val sentence = match.groupValues[2].toInt()
                if (word >= 0) words += word
                if (sentence >= 0) sentences += sentence
            }
            if (words.size >= 2 || sentences.size >= 2) return true
            if (log.contains("System TextToSpeech unavailable") || log.contains("TTS error")) return false
            Thread.sleep(1000)
        }
        return false
    }

    private fun waitLog(needle: String, deadline: Long, since: String = ""): Boolean {
        while (System.nanoTime() < deadline) {
            val log = if (since.isEmpty()) appLog() else logSince(since)
            if (log.contains(needle)) return true
            Thread.sleep(500)
        }
        return false
    }

    private fun markBook(name: String): String {
        val token = "book-mark $name ${System.nanoTime()}"
        shell("log -t EbookTts -p i $token")
        return token
    }

    private fun appLog(): String = shell("logcat -d -t 400 -s EbookTts:I AndroidRuntime:E ActivityManager:E")

    private fun logSince(token: String): String {
        val log = appLog()
        val at = log.lastIndexOf(token)
        return if (at < 0) log else log.substring(at)
    }

    private fun waitFor(text: String, deadline: Long): Node? {
        while (System.nanoTime() < deadline) {
            val node = nodes().firstOrNull { it.text == text }
            if (node != null) return node
            Thread.sleep(500)
        }
        return null
    }

    private fun tapText(text: String, deadline: Long): Boolean {
        val node = waitFor(text, deadline) ?: return false
        tap(node)
        return true
    }

    private fun launch() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(target, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        target.startActivity(intent)
        Thread.sleep(2000)
    }

    private fun dismissOverlays() {
        listOf("Got it", "Allow", "While using the app").forEach { label ->
            nodes().firstOrNull { it.text == label }?.let { tap(it) }
        }
    }

    private fun back() {
        backToLibrary()
    }

    private fun waitForReader(deadline: Long): Boolean {
        while (System.nanoTime() < deadline) {
            val labels = dump()
            if (!labels.contains("Import a book") && (labels.contains("Play") || labels.contains("Pause"))) return true
            Thread.sleep(300)
        }
        return false
    }

    private lateinit var resultsDir: File
    private var lastLabels: String = ""
    private var lastDump: String = ""

    private fun waitForLibrary(deadline: Long): Boolean {
        while (System.nanoTime() < deadline) {
            dismissOverlays()
            val labels = nodes().map { it.text }.filter { it.isNotBlank() }
            lastLabels = labels.take(40).joinToString("|")
            if (labels.any { it == "Import a book" || it == "Library" || it.startsWith("Alice") || it.startsWith("alice") }) {
                return true
            }
            Thread.sleep(1000)
        }
        return false
    }

    private fun shot(name: String) {
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        resultsDir.resolve("$safe.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun crashes(): String {
        val log = appLog()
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
        val line = shell("wm size")
        val match = Regex("(\\d+)x(\\d+)").find(line)
        val width = match?.groupValues?.get(1)?.toIntOrNull() ?: 1080
        val height = match?.groupValues?.get(2)?.toIntOrNull() ?: 2400
        return width to height
    }

    private fun dump(): String {
        val labels = nodes().map { it.text }.filter { it.isNotBlank() }
        lastDump = labels.joinToString("|")
        lastLabels = lastDump
        return lastDump
    }

    private fun tap(node: Node) {
        tapAt(node.bounds.centerX(), node.bounds.centerY())
    }

    private fun swipeUp() {
        val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow
        val bounds = Rect(0, 0, 1080, 2400)
        root?.getBoundsInScreen(bounds)
        val x = bounds.centerX()
        val start = bounds.top + (bounds.height() * 0.72f).toInt()
        val end = bounds.top + (bounds.height() * 0.32f).toInt()
        shell("input swipe $x $start $x $end 250")
    }

    private fun tapAt(x: Int, y: Int) {
        shell("input tap $x $y")
        Thread.sleep(600)
    }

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
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { walk(it, out) }
        }
    }

    private fun shell(command: String): String {
        // Closing the ParcelFileDescriptor before the stream hits EOF kills the
        // command and returns an empty dump, so every title lookup misses.
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
    }

    private data class Node(val text: String, val bounds: Rect, val checkable: Boolean, val checked: Boolean)
}
