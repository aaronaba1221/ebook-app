// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.qa

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import app.ebook.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.LinkedHashSet

/** Process-wide QA session. Does nothing until [start]. Writes only under app-private storage. */
object QaRuntime {
    private val runningState = MutableStateFlow(false)
    val running: StateFlow<Boolean> = runningState.asStateFlow()

    private val stepsState = MutableStateFlow<List<QaStep>>(emptyList())
    val steps: StateFlow<List<QaStep>> = stepsState.asStateFlow()
    private val cursorState = MutableStateFlow(0)
    val cursor: StateFlow<Int> = cursorState.asStateFlow()
    private val marked = LinkedHashSet<String>()

    private var log: QaSessionLog? = null
    private var sampler: Thread? = null

    fun install(dir: File) {
        log = QaSessionLog(dir)
    }

    fun recover(lowMemoryAtMs: List<Long> = emptyList()) {
        val session = log ?: return
        if (!session.isRunning()) return
        for (at in lowMemoryAtMs) {
            session.event("low-memory", mapOf("at" to at.toString()), at)
        }
        session.recoverIfAbandoned()
        runningState.value = false
        stopSampler()
    }

    fun start(context: Context) {
        val session = log ?: return
        val manager = context.getSystemService(ActivityManager::class.java)
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        session.start(
            QaEnvironment(
                versionName = info.versionName.orEmpty(),
                versionCode = code,
                gitSha = BuildConfig.GIT_SHA,
                deviceModel = Build.MODEL.orEmpty(),
                androidVersion = Build.VERSION.RELEASE.orEmpty(),
                startedAtMs = System.currentTimeMillis(),
                memoryClassMb = manager?.memoryClass ?: 0,
            ),
        )
        runningState.value = true
        startSampler()
    }

    fun end(): QaSessionFiles? {
        stopSampler()
        val files = log?.end()
        runningState.value = false
        return files
    }

    fun latestSummary(): String = log?.summaryText().orEmpty()

    fun event(kind: String, fields: Map<String, String> = emptyMap()) {
        log?.event(kind, fields)
    }

    fun mark(stepId: String, result: QaMark, note: String) {
        log?.mark(stepId, result, note)
    }

    /** Applies T00, T98 and T99 when the mark is PASS. Returns text to share, if the step asks for it. */
    fun markStep(stepId: String, result: QaMark, note: String, context: Context): String? {
        val id = stepId.trim().take(40)
        if (id.isEmpty()) return null
        if (result == QaMark.PASS && QaStepList.action(id) == QaStepAction.START && log?.isRunning() != true) {
            start(context)
        }
        log?.mark(id, result, note)
        if (stepsState.value.any { it.id == id }) {
            marked += id
            cursorState.value = QaStepList.nextUnmarked(stepsState.value, marked, cursorState.value + 1)
        }
        if (result != QaMark.PASS) return null
        return when (QaStepList.action(id)) {
            QaStepAction.FINALIZE_CRASH -> {
                if (log?.isRunning() == true) endAbnormally()
                latestSummary().ifBlank { null }
            }
            QaStepAction.END_AND_SHARE -> {
                if (log?.isRunning() == true) end()
                latestSummary().ifBlank { null }
            }
            else -> null
        }
    }

    fun loadSteps(text: String) {
        val parsed = QaStepList.parse(text)
        stepsState.value = parsed
        marked.clear()
        cursorState.value = QaStepList.nextUnmarked(parsed, marked, 0)
    }

    fun moveStep(delta: Int) {
        val list = stepsState.value
        if (list.isEmpty()) return
        cursorState.value = (cursorState.value + delta).coerceIn(0, list.lastIndex)
    }

    private fun endAbnormally() {
        stopSampler()
        log?.endAbnormally()
        runningState.value = false
    }

    fun bookOpen(format: String, fileName: String, bytes: Long, firstPageMs: Long) {
        event("open", mapOf(
            "format" to format,
            "name" to QaSessionLog.fileName(fileName),
            "bytes" to bytes.toString(),
            "firstPageMs" to firstPageMs.toString(),
        ))
    }

    fun imported(fileName: String, bytes: Long, durationMs: Long) {
        event("import", mapOf(
            "name" to QaSessionLog.fileName(fileName),
            "bytes" to bytes.toString(),
            "durationMs" to durationMs.toString(),
        ))
    }

    fun error(where: String, message: String) {
        event("error", mapOf("where" to where.take(40), "message" to message.take(160)))
    }

    private fun startSampler() {
        stopSampler()
        val thread = Thread({
            while (!Thread.currentThread().isInterrupted && runningState.value) {
                val runtime = Runtime.getRuntime()
                log?.heap(runtime.totalMemory() - runtime.freeMemory(), Debug.getNativeHeapAllocatedSize())
                try {
                    Thread.sleep(30_000)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "qa-heap")
        thread.isDaemon = true
        sampler = thread
        thread.start()
    }

    private fun stopSampler() {
        sampler?.interrupt()
        sampler = null
    }
}
