// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.testlog

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * In-app diagnostics journal.
 *
 * Report format (plain text, version 1), which [TestReplay] parses:
 *
 *     TEST LOG 1
 *     version: 0.2.0 (42)
 *     commit: abcdef
 *     mapping: none
 *     device: Pixel 6
 *     android: 34
 *     tts: device voice
 *     book: EPUB href=spine/0.xhtml page=0 offset=12
 *     settings: highlight=pill
 *     note: what went wrong
 *     ---
 *     #12 1000 tap x=10 y=20 word=third expected=start at offset 152 actual=started at 152 OK
 *     #13 1100 arrow expected=page 2 actual=page 1 MISMATCH
 *     ---
 *     CRASH 1200 main
 *     java.lang.IllegalStateException: boom
 *         at ...
 *     ---
 *
 * A line that starts with `#` is an event. `expected=` and `actual=` run to the next
 * known key or the verdict word at the end. Coordinates, when present, are `x=` and `y=`.
 * Snippets are at most [SNIPPET] characters. The journal does not store a book body.
 */
enum class TestVerdict { OK, MISMATCH, INFO, WARN, ERROR }

data class TestEvent(
    val seq: Long,
    val atMs: Long,
    val action: String,
    val detail: String,
    val expected: String,
    val actual: String,
    val verdict: TestVerdict,
)

data class TestCrash(val atMs: Long, val thread: String, val trace: String)

data class TestReportHeader(
    val versionName: String,
    val versionCode: Long,
    val commit: String,
    val mappingId: String,
    val device: String,
    val androidVersion: String,
    val tts: String,
    val book: String,
    val settings: String,
)

class TestJournal(
    private val capacity: Int = CAPACITY,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onMismatch: (String) -> Unit = {},
    private val timeoutMs: Long = 3_000,
) {
    private val events = ArrayDeque<TestEvent>()
    private val crashes = ArrayDeque<TestCrash>()
    private val lock = Any()
    private var nextSeq = 1L

    fun begin(action: String, detail: String, expected: String): Long = synchronized(lock) {
        expirePending(clock())
        val event = TestEvent(
            seq = nextSeq++,
            atMs = clock(),
            action = sanitize(action),
            detail = sanitize(detail),
            expected = sanitize(expected),
            actual = "",
            verdict = TestVerdict.INFO,
        )
        push(event)
        event.seq
    }

    fun finish(id: Long, actual: String) {
        synchronized(lock) {
            val index = events.indexOfFirst { it.seq == id }
            if (index < 0) return
            val current = events[index]
            if (current.actual.isNotEmpty() && current.verdict != TestVerdict.INFO) return
            val verdict = TestMatch.judge(current.expected, actual)
            val updated = current.copy(actual = sanitize(actual), verdict = verdict)
            events[index] = updated
            if (verdict == TestVerdict.MISMATCH) onMismatch("${updated.action} expected=${updated.expected} actual=${updated.actual}")
        }
    }

    fun breadcrumb(action: String, detail: String) = synchronized(lock) {
        push(TestEvent(nextSeq++, clock(), sanitize(action), sanitize(detail), "", "", TestVerdict.INFO))
    }

    fun event(action: String, detail: String, expected: String, actual: String): TestEvent = synchronized(lock) {
        expirePending(clock())
        val verdict = TestMatch.judge(expected, actual)
        val event = TestEvent(nextSeq++, clock(), sanitize(action), sanitize(detail), sanitize(expected), sanitize(actual), verdict)
        push(event)
        if (verdict == TestVerdict.MISMATCH) onMismatch("${event.action} expected=${event.expected} actual=${event.actual}")
        event
    }

    fun warn(action: String, detail: String) = note(action, detail, TestVerdict.WARN)

    fun error(action: String, detail: String) = note(action, detail, TestVerdict.ERROR)

    fun crash(thread: String, error: Throwable) = synchronized(lock) {
        val writer = StringWriter()
        error.printStackTrace(PrintWriter(writer))
        val trace = writer.toString().take(8_000)
        crashes.addLast(TestCrash(clock(), sanitize(thread), trace))
        while (crashes.size > 20) crashes.removeFirst()
        onMismatch("crash ${error.javaClass.simpleName}: ${error.message.orEmpty().take(SNIPPET)}")
    }

    fun events(): List<TestEvent> = synchronized(lock) { events.toList() }

    fun crashes(): List<TestCrash> = synchronized(lock) { crashes.toList() }

    fun clear() = synchronized(lock) {
        events.clear()
        crashes.clear()
    }

    fun restore(saved: List<TestEvent>, savedCrashes: List<TestCrash>) = synchronized(lock) {
        events.clear()
        saved.groupBy { it.seq }.map { it.value.last() }.sortedBy { it.seq }.takeLast(capacity).forEach { events.addLast(it) }
        crashes.clear()
        savedCrashes.takeLast(20).forEach { crashes.addLast(it) }
        nextSeq = (events.maxOfOrNull { it.seq } ?: 0L) + 1L
    }

    private fun note(action: String, detail: String, verdict: TestVerdict) = synchronized(lock) {
        val event = TestEvent(nextSeq++, clock(), sanitize(action), sanitize(detail), "", "", verdict)
        push(event)
        if (verdict == TestVerdict.ERROR || verdict == TestVerdict.WARN) {
            onMismatch("${event.action} ${event.detail}")
        }
    }

    private fun expirePending(now: Long) {
        for (index in events.indices) {
            val event = events[index]
            if (event.verdict == TestVerdict.INFO && event.expected.isNotEmpty() && event.actual.isEmpty() && now - event.atMs >= timeoutMs) {
                val updated = event.copy(actual = "timeout", verdict = TestVerdict.MISMATCH)
                events[index] = updated
                onMismatch("${updated.action} expected=${updated.expected} actual=timeout")
            }
        }
    }

    private fun push(event: TestEvent) {
        events.addLast(event)
        while (events.size > capacity) events.removeFirst()
    }

    companion object {
        const val CAPACITY = 5_000
        const val SNIPPET = 40

        fun snippet(text: String): String = sanitize(text).take(SNIPPET)

        fun sanitize(value: String): String = value
            .replace('\t', ' ')
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
    }
}

object TestMatch {
    fun judge(expected: String, actual: String): TestVerdict {
        if (actual.isBlank() || actual == "timeout" || actual == "none") {
            return if (expected.isBlank()) TestVerdict.OK else TestVerdict.MISMATCH
        }
        val expectedOffset = offset(expected)
        val actualOffset = offset(actual)
        if (expectedOffset != null && actualOffset != null) {
            val drift = kotlin.math.abs(expectedOffset - actualOffset)
            return if (drift <= OFFSET_TOLERANCE) TestVerdict.OK else TestVerdict.MISMATCH
        }
        val expectedPage = page(expected)
        val actualPage = page(actual)
        if (expectedPage != null && actualPage != null) {
            return if (expectedPage == actualPage) TestVerdict.OK else TestVerdict.MISMATCH
        }
        return if (expected.trim() == actual.trim()) TestVerdict.OK else TestVerdict.MISMATCH
    }

    /** A highlight on the same line as the playhead is not a mismatch. */
    const val OFFSET_TOLERANCE = 48

    /** Accepts `offset 12` and `offset=12`. */
    fun offset(text: String): Int? =
        Regex("offset\\s*[=:]?\\s*(-?\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()

    fun page(text: String): Int? = Regex("page\\s+(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()
}

fun stampedCommit(context: android.content.Context, fallback: String): String {
    val fromAsset = runCatching {
        context.assets.open("git-sha.txt").bufferedReader().use { it.readText().trim() }
    }.getOrNull()
    val usable = fromAsset?.takeIf { raw ->
        val body = raw.removePrefix("merge ").trim()
        body.length >= 7 && body.all { ch -> ch.isLetterOrDigit() }
    }
    return usable ?: fallback
}

object TestReport {
    fun format(
        header: TestReportHeader,
        events: List<TestEvent>,
        crashes: List<TestCrash>,
        note: String = "",
        last: Int = 200,
    ): String = buildString {
        append("TEST LOG 1\n")
        append("version: ").append(header.versionName).append(" (").append(header.versionCode).append(")\n")
        append("commit: ").append(header.commit).append('\n')
        append("mapping: ").append(header.mappingId).append('\n')
        append("device: ").append(header.device).append('\n')
        append("android: ").append(header.androidVersion).append('\n')
        append("tts: ").append(header.tts).append('\n')
        append("book: ").append(header.book).append('\n')
        append("settings: ").append(header.settings).append('\n')
        if (note.isNotBlank()) append("note: ").append(TestJournal.sanitize(note).take(200)).append('\n')
        append("---\n")
        for (event in events.takeLast(last)) {
            append('#').append(event.seq).append(' ').append(event.atMs).append(' ').append(event.action)
            if (event.detail.isNotEmpty()) append(' ').append(event.detail)
            if (event.expected.isNotEmpty()) append(" expected=").append(event.expected)
            if (event.actual.isNotEmpty()) append(" actual=").append(event.actual)
            append(' ').append(event.verdict.name).append('\n')
        }
        append("---\n")
        for (crash in crashes) {
            append("CRASH ").append(crash.atMs).append(' ').append(crash.thread).append('\n')
            append(crash.trace)
            if (!crash.trace.endsWith("\n")) append('\n')
        }
        append("---\n")
    }
}

data class ReplayStep(val action: String, val x: Int?, val y: Int?, val detail: String)

object TestReplay {
    fun parse(report: String): List<ReplayStep> = report.lineSequence().mapNotNull { line ->
        if (!line.startsWith("#")) return@mapNotNull null
        val body = line.substringAfter(' ').substringAfter(' ')
        val action = body.substringBefore(' ').ifBlank { return@mapNotNull null }
        if (action !in ACTIONS) return@mapNotNull null
        ReplayStep(action, number(body, "x"), number(body, "y"), body)
    }.toList()

    fun adbScript(steps: List<ReplayStep>): String = buildString {
        append("# reproduced from a Test log report\n")
        for (step in steps) {
            when (step.action) {
                "tap" -> append("adb shell input tap ").append(step.x ?: 540).append(' ').append(step.y ?: 1200).append('\n')
                "arrow" -> {
                    val forward = !step.detail.contains("back") && !step.detail.contains("delta=-1")
                    append("adb shell input tap ").append(if (forward) "964 1064" else "116 1064").append('\n')
                }
                "swipe" -> append("adb shell input swipe 900 1200 200 1200 200\n")
                "scroll" -> append("adb shell input swipe 540 1400 540 600 250\n")
                "play", "pause" -> append("adb shell input tap 540 1736\n")
                "prev" -> append("adb shell input tap 201 1736\n")
                "next" -> append("adb shell input tap 879 1736\n")
                "open" -> append("# open the book from the library\nadb shell input tap 138 391\n")
                "seek" -> append("# seek\n").append("# ").append(step.detail.take(80)).append('\n')
                else -> Unit
            }
        }
    }

    private fun number(text: String, key: String): Int? =
        Regex("$key=(-?\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()

    private val ACTIONS = setOf("tap", "arrow", "swipe", "scroll", "play", "pause", "prev", "next", "seek", "open")
}

/**
 * Appends events as single lines under an app-private directory.
 * The file is rewritten down to the ring when it grows past the cap.
 */
class TestLogStore(private val directory: File, private val journal: TestJournal) {
    private val eventsFile = File(directory, "events.tsv")
    private val crashesFile = File(directory, "crashes.txt")

    fun load() {
        directory.mkdirs()
        val events = if (eventsFile.isFile) {
            eventsFile.readLines().mapNotNull { parseEvent(it) }
        } else {
            emptyList()
        }
        val crashes = if (crashesFile.isFile) parseCrashes(crashesFile.readText()) else emptyList()
        journal.restore(events, crashes)
    }

    fun append(event: TestEvent) {
        directory.mkdirs()
        eventsFile.appendText(formatEvent(event) + "\n")
        if (eventsFile.length() > MAX_BYTES) compact()
    }

    fun appendCrash(crash: TestCrash) {
        directory.mkdirs()
        crashesFile.appendText("CRASH ${crash.atMs} ${crash.thread}\n${crash.trace}\n")
    }

    fun clear() {
        eventsFile.delete()
        crashesFile.delete()
    }

    private fun compact() {
        val kept = journal.events().takeLast(journalCapacity())
        eventsFile.writeText(kept.joinToString("\n") { formatEvent(it) }.let { if (it.isEmpty()) "" else it + "\n" })
    }

    private fun journalCapacity(): Int = TestJournal.CAPACITY

    companion object {
        const val MAX_BYTES = 1_500_000

        fun formatEvent(event: TestEvent): String = listOf(
            event.seq.toString(),
            event.atMs.toString(),
            event.action,
            event.detail,
            event.expected,
            event.actual,
            event.verdict.name,
        ).joinToString("\t")

        fun parseEvent(line: String): TestEvent? {
            val parts = line.split('\t')
            if (parts.size < 7) return null
            val verdict = runCatching { TestVerdict.valueOf(parts[6]) }.getOrNull() ?: return null
            return TestEvent(
                seq = parts[0].toLongOrNull() ?: return null,
                atMs = parts[1].toLongOrNull() ?: return null,
                action = parts[2],
                detail = parts[3],
                expected = parts[4],
                actual = parts[5],
                verdict = verdict,
            )
        }

        fun parseCrashes(text: String): List<TestCrash> {
            if (text.isBlank()) return emptyList()
            val out = mutableListOf<TestCrash>()
            var at = 0L
            var thread = ""
            val body = StringBuilder()
            fun flush() {
                if (thread.isNotEmpty() && body.isNotEmpty()) out += TestCrash(at, thread, body.toString())
                body.clear()
            }
            for (line in text.lineSequence()) {
                if (line.startsWith("CRASH ")) {
                    flush()
                    val rest = line.removePrefix("CRASH ").split(' ', limit = 2)
                    at = rest.getOrNull(0)?.toLongOrNull() ?: 0L
                    thread = rest.getOrNull(1).orEmpty()
                } else {
                    body.append(line).append('\n')
                }
            }
            flush()
            return out
        }
    }
}

/** Process-wide journal. Recording is a few string copies and one appended line. */
object TestLog {
    private val journal = TestJournal(onMismatch = { message ->
        try {
            android.util.Log.w("EbookTts", message)
        } catch (_: Throwable) {
        }
    })
    private var store: TestLogStore? = null

    fun install(directory: File) {
        val next = TestLogStore(directory, journal)
        next.load()
        store = next
    }

    private var pendingCheck = 0L

    fun begin(action: String, detail: String, expected: String): Long {
        val id = journal.begin(action, detail, expected)
        pendingCheck = id
        journal.events().lastOrNull { it.seq == id }?.let { store?.append(it) }
        return id
    }

    fun finishPending(actual: String) {
        val id = pendingCheck
        if (id == 0L) return
        pendingCheck = 0L
        finish(id, actual)
    }

    fun finish(id: Long, actual: String) {
        journal.finish(id, actual)
        journal.events().lastOrNull { it.seq == id }?.let { store?.append(it) }
    }

    fun event(action: String, detail: String, expected: String, actual: String) {
        store?.append(journal.event(action, detail, expected, actual))
    }

    fun breadcrumb(action: String, detail: String) {
        journal.breadcrumb(action, detail)
        journal.events().lastOrNull()?.let { store?.append(it) }
    }

    @Volatile var sessionId: String = java.util.UUID.randomUUID().toString().take(8)
    @Volatile var livePlayhead: Int = 0
    @Volatile var liveWord: String = ""
    @Volatile var liveLocator: String = ""
    @Volatile var liveTap: String = "none"
    @Volatile var liveRender: String = ""

    fun warn(action: String, detail: String) {
        journal.warn(action, detail)
        journal.events().lastOrNull()?.let { store?.append(it) }
    }

    fun error(action: String, detail: String) {
        journal.error(action, detail)
        journal.events().lastOrNull()?.let { store?.append(it) }
    }

    fun crash(thread: Thread, error: Throwable) {
        journal.crash(thread.name, error)
        journal.crashes().lastOrNull()?.let { store?.appendCrash(it) }
    }

    fun events(): List<TestEvent> = journal.events()

    fun crashes(): List<TestCrash> = journal.crashes()

    fun clear() {
        journal.clear()
        store?.clear()
    }

    fun report(header: TestReportHeader, note: String): String =
        TestReport.format(header, journal.events(), journal.crashes(), note)
}
