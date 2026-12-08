// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.qa

import java.io.File
import java.util.LinkedHashMap

enum class QaMark { PASS, FAIL, SKIP }

data class QaEnvironment(
    val versionName: String,
    val versionCode: Long,
    val gitSha: String,
    val deviceModel: String,
    val androidVersion: String,
    val startedAtMs: Long,
    val memoryClassMb: Int,
)

data class QaSessionFiles(val events: File, val summary: File)

/**
 * App-private QA log. JSON Lines for events, plus a readable summary.
 * The files stay on the device. Book text is not accepted; callers pass a file name only.
 */
class QaSessionLog(
    private val dir: File,
    private val maxEventBytes: Long = MAX_EVENT_BYTES,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val active = File(dir, "qa-active.json")
    private val events = File(dir, "qa-events.jsonl")
    private val rotated = File(dir, "qa-events.jsonl.1")
    private val summary = File(dir, "qa-summary.txt")

    private var pass = 0
    private var fail = 0
    private var skip = 0
    private var crashes = 0
    private var peakJava = 0L
    private var peakNative = 0L
    private val slowOpens = ArrayList<OpenSample>()
    private val marks = LinkedHashMap<String, QaMark>()
    private var environment: QaEnvironment? = null
    private val crashed = File(dir, "qa-crashed")

    fun isRunning(): Boolean = active.isFile

    fun start(env: QaEnvironment) {
        if (active.isFile) {
            loadActive()
            rebuildMarks()
            return
        }
        dir.mkdirs()
        pass = 0
        fail = 0
        skip = 0
        crashes = 0
        peakJava = 0L
        peakNative = 0L
        slowOpens.clear()
        marks.clear()
        crashed.delete()
        environment = env
        events.writeText("")
        rotated.delete()
        writeActive()
        append("start", mapOf(
            "versionName" to env.versionName,
            "versionCode" to env.versionCode.toString(),
            "gitSha" to env.gitSha,
            "model" to env.deviceModel,
            "android" to env.androidVersion,
            "memoryClassMb" to env.memoryClassMb.toString(),
        ), env.startedAtMs)
    }

    fun event(kind: String, fields: Map<String, String>, atMs: Long = clock()) {
        if (!active.isFile) return
        when (kind) {
            "open" -> rememberOpen(fields)
            "crash" -> crashes++
            "heap" -> rememberHeap(fields)
        }
        append(kind, fields, atMs)
        writeActive()
    }

    fun mark(stepId: String, result: QaMark, note: String, atMs: Long = clock()) {
        if (!active.isFile) return
        val id = stepId.take(40)
        append("mark", mapOf(
            "step" to id,
            "result" to result.name,
            "note" to note.take(200),
        ), atMs)
        val previous = marks.put(id, result)
        if (previous == null) {
            count(result, 1)
        } else if (previous != result) {
            count(previous, -1)
            count(result, 1)
        }
        writeActive()
    }

    fun markedIds(): Set<String> = marks.keys.toSet()

    fun heap(javaBytes: Long, nativeBytes: Long, atMs: Long = clock()) {
        event("heap", mapOf("java" to javaBytes.toString(), "native" to nativeBytes.toString()), atMs)
    }

    fun end(atMs: Long = clock()): QaSessionFiles? {
        if (!active.isFile) return null
        return finish(atMs, abnormal = false)
    }

    fun endAbnormally(atMs: Long = clock()): QaSessionFiles? {
        if (!active.isFile) return null
        return finish(atMs, abnormal = true)
    }

    /** Keeps the open session after the process died. Does not write an end record. */
    fun resume(reason: String, atMs: Long = clock()) {
        if (!active.isFile) return
        loadActive()
        rebuildMarks()
        event("process restarted", mapOf("reason" to reason.ifBlank { "UNKNOWN" }), atMs)
    }

    fun noteCrash() {
        dir.mkdirs()
        crashed.writeText("1")
    }

    fun crashPending(): Boolean = crashed.isFile

    fun clearCrash() {
        crashed.delete()
    }

    fun filesToShare(): List<File> = listOf(events, rotated, summary).filter { it.isFile && it.length() > 0L }

    private fun finish(atMs: Long, abnormal: Boolean): QaSessionFiles {
        val outcome = if (abnormal) "ended abnormally" else "completed"
        append("end", mapOf("outcome" to outcome), atMs)
        summary.writeText(summaryText(outcome))
        active.delete()
        crashed.delete()
        environment = null
        return QaSessionFiles(events, summary)
    }

    fun summaryText(): String = if (summary.isFile) summary.readText() else ""

    private fun rememberOpen(fields: Map<String, String>) {
        val ms = fields["firstPageMs"]?.toLongOrNull() ?: return
        val name = fields["name"].orEmpty().ifBlank { "book" }
        slowOpens += OpenSample(name, ms)
        slowOpens.sortByDescending { it.ms }
        while (slowOpens.size > 5) slowOpens.removeAt(slowOpens.lastIndex)
    }

    private fun rememberHeap(fields: Map<String, String>) {
        val java = fields["java"]?.toLongOrNull() ?: 0L
        val native = fields["native"]?.toLongOrNull() ?: 0L
        if (java > peakJava) peakJava = java
        if (native > peakNative) peakNative = native
    }

    private fun append(kind: String, fields: Map<String, String>, atMs: Long) {
        dir.mkdirs()
        rotateIfNeeded()
        val line = buildString {
            append("{\"t\":").append(atMs).append(",\"kind\":").append(json(kind))
            for ((key, value) in fields) {
                append(',').append(json(key)).append(':').append(json(value))
            }
            append("}\n")
        }
        events.appendText(line)
    }

    private fun rotateIfNeeded() {
        if (!events.isFile || events.length() < maxEventBytes) return
        rotated.delete()
        if (!events.renameTo(rotated)) {
            events.writeText("")
        }
    }

    private fun writeActive() {
        val env = environment
        val body = buildString {
            append("{\"running\":true")
            if (env != null) {
                append(",\"versionName\":").append(json(env.versionName))
                append(",\"versionCode\":").append(env.versionCode)
                append(",\"gitSha\":").append(json(env.gitSha))
                append(",\"model\":").append(json(env.deviceModel))
                append(",\"android\":").append(json(env.androidVersion))
                append(",\"startedAtMs\":").append(env.startedAtMs)
                append(",\"memoryClassMb\":").append(env.memoryClassMb)
            }
            append(",\"pass\":").append(pass)
            append(",\"fail\":").append(fail)
            append(",\"skip\":").append(skip)
            append(",\"crashes\":").append(crashes)
            append(",\"peakJava\":").append(peakJava)
            append(",\"peakNative\":").append(peakNative)
            append(",\"slow\":[")
            slowOpens.forEachIndexed { index, sample ->
                if (index > 0) append(',')
                append("{\"name\":").append(json(sample.name)).append(",\"ms\":").append(sample.ms).append('}')
            }
            append("]}\n")
        }
        val tmp = File(dir, "qa-active.json.tmp")
        tmp.writeText(body)
        if (!tmp.renameTo(active)) {
            active.writeText(body)
            tmp.delete()
        }
    }

    private fun loadActive() {
        if (!active.isFile) return
        val text = active.readText()
        environment = QaEnvironment(
            versionName = field(text, "versionName"),
            versionCode = field(text, "versionCode").toLongOrNull() ?: 0L,
            gitSha = field(text, "gitSha"),
            deviceModel = field(text, "model"),
            androidVersion = field(text, "android"),
            startedAtMs = field(text, "startedAtMs").toLongOrNull() ?: 0L,
            memoryClassMb = field(text, "memoryClassMb").toIntOrNull() ?: 0,
        )
        pass = field(text, "pass").toIntOrNull() ?: 0
        fail = field(text, "fail").toIntOrNull() ?: 0
        skip = field(text, "skip").toIntOrNull() ?: 0
        crashes = field(text, "crashes").toIntOrNull() ?: 0
        peakJava = field(text, "peakJava").toLongOrNull() ?: 0L
        peakNative = field(text, "peakNative").toLongOrNull() ?: 0L
        slowOpens.clear()
        rebuildMarks()
        Regex("\\{\"name\":\"((?:\\\\.|[^\"\\\\])*)\",\"ms\":(\\d+)\\}").findAll(text).forEach { match ->
            slowOpens += OpenSample(unescape(match.groupValues[1]), match.groupValues[2].toLong())
        }
    }

    private fun count(result: QaMark, delta: Int) {
        when (result) {
            QaMark.PASS -> pass += delta
            QaMark.FAIL -> fail += delta
            QaMark.SKIP -> skip += delta
        }
        if (pass < 0) pass = 0
        if (fail < 0) fail = 0
        if (skip < 0) skip = 0
    }

    /** The latest mark for each step id. Every mark line in the log is kept; only the tally uses this. */
    private fun rebuildMarks() {
        marks.clear()
        for (file in listOf(rotated, events)) {
            if (!file.isFile) continue
            file.useLines { lines ->
                for (line in lines) {
                    if (!line.contains("\"kind\":\"mark\"")) continue
                    val step = field(line, "step")
                    val result = runCatching { QaMark.valueOf(field(line, "result")) }.getOrNull() ?: continue
                    if (step.isNotEmpty()) marks[step] = result
                }
            }
        }
        pass = marks.values.count { it == QaMark.PASS }
        fail = marks.values.count { it == QaMark.FAIL }
        skip = marks.values.count { it == QaMark.SKIP }
    }

    private fun summaryText(outcome: String): String {
        val env = environment
        return buildString {
            append("QA session\n")
            append("outcome: ").append(outcome).append('\n')
            if (env != null) {
                append("version: ").append(env.versionName).append(" (").append(env.versionCode).append(")\n")
                append("git: ").append(env.gitSha).append('\n')
                append("device: ").append(env.deviceModel).append('\n')
                append("android: ").append(env.androidVersion).append('\n')
                append("memory class: ").append(env.memoryClassMb).append(" MB\n")
                append("started: ").append(env.startedAtMs).append('\n')
            }
            append("PASS ").append(pass).append("  FAIL ").append(fail).append("  SKIP ").append(skip).append('\n')
            append("peak heap java=").append(peakJava).append(" native=").append(peakNative).append('\n')
            append("crashes: ").append(crashes).append('\n')
            append("slowest opens:\n")
            if (slowOpens.isEmpty()) append("  (none)\n")
            for (sample in slowOpens) {
                append("  ").append(sample.name).append(' ').append(sample.ms).append(" ms\n")
            }
        }
    }

    private data class OpenSample(val name: String, val ms: Long)

    companion object {
        const val MAX_EVENT_BYTES = 256L * 1024L

        fun json(value: String): String = buildString {
            append('"')
            for (c in value) {
                when (c) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> if (c.code < 32) append("\\u%04x".format(c.code)) else append(c)
                }
            }
            append('"')
        }

        fun fileName(raw: String?): String {
            val leaf = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\').substringBefore('?')
            val cleaned = leaf.filter { it != '\n' && it != '\r' }.take(80)
            return cleaned.ifBlank { "book" }
        }

        private fun field(json: String, key: String): String {
            val quoted = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
            val plain = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*(-?\\d+)")
            quoted.find(json)?.let { return unescape(it.groupValues[1]) }
            return plain.find(json)?.groupValues?.get(1).orEmpty()
        }

        private fun unescape(value: String): String = value
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }
}
