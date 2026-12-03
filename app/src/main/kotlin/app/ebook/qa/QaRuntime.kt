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
    private val crashPromptState = MutableStateFlow(false)
    val crashPrompt: StateFlow<Boolean> = crashPromptState.asStateFlow()
    private val sharePromptState = MutableStateFlow(false)
    val sharePrompt: StateFlow<Boolean> = sharePromptState.asStateFlow()

    private var log: QaSessionLog? = null
    private var stepsStore: QaStepStore? = null
    private var sampler: Thread? = null
    private var resumed = false

    fun install(dir: File) {
        log = QaSessionLog(dir)
        val store = QaStepStore(dir)
        stepsStore = store
        val saved = store.load() ?: return
        val parsed = QaStepList.parse(saved.text)
        stepsState.value = parsed
        val last = (parsed.size - 1).coerceAtLeast(0)
        cursorState.value = saved.cursor.coerceIn(0, last)
    }

    /**
     * Opens the session that was still active when the process died.
     * A crash-handler flag asks the user to continue or end. Any other exit just resumes.
     */
    fun recover(exitReason: String) {
        if (resumed) return
        resumed = true
        val session = log ?: return
        if (!session.isRunning()) {
            session.clearCrash()
            return
        }
        session.resume(exitReason)
        runningState.value = true
        marked.clear()
        marked.addAll(session.markedIds())
        startSampler()
        crashPromptState.value = session.crashPending()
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

    fun noteCrash(message: String) {
        log?.noteCrash()
        log?.event("crash", mapOf("message" to message.take(160)))
    }

    fun continueAfterCrash() {
        log?.clearCrash()
        crashPromptState.value = false
    }

    fun endAfterCrash() {
        endAbnormally()
        crashPromptState.value = false
    }

    fun requestShare() {
        sharePromptState.value = true
    }

    fun dismissShare() {
        sharePromptState.value = false
    }

    fun filesToShare(): List<File> = log?.filesToShare().orEmpty()

    /**
     * Records the mark. Starts a session first when none is open, so the mark is not dropped.
     * T98 and T99, marked PASS, end the session and ask to share the files.
     */
    fun markStep(stepId: String, result: QaMark, note: String, context: Context): Boolean {
        val id = stepId.trim().take(40)
        if (id.isEmpty()) return false
        if (log?.isRunning() != true) start(context)
        log?.mark(id, result, note)
        if (stepsState.value.any { it.id == id }) {
            marked += id
            val next = QaStepList.nextUnmarked(stepsState.value, marked, cursorState.value + 1)
            cursorState.value = next
            stepsStore?.saveCursor(next)
        }
        if (result != QaMark.PASS) return false
        return when (QaStepList.action(id)) {
            QaStepAction.FINALIZE_CRASH -> {
                if (log?.isRunning() == true) endAbnormally()
                requestShare()
                true
            }
            QaStepAction.END_AND_SHARE -> {
                if (log?.isRunning() == true) end()
                requestShare()
                true
            }
            else -> false
        }
    }

    fun loadSteps(context: Context, text: String) {
        val parsed = QaStepList.parse(text)
        stepsState.value = parsed
        marked.clear()
        cursorState.value = 0
        stepsStore?.save(text, 0)
        if (parsed.isNotEmpty() && log?.isRunning() != true) start(context)
    }

    fun moveStep(delta: Int) {
        val list = stepsState.value
        if (list.isEmpty()) return
        cursorState.value = (cursorState.value + delta).coerceIn(0, list.lastIndex)
        stepsStore?.saveCursor(cursorState.value)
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

    fun importFinished(fileName: String, bytes: Long, durationMs: Long, outcome: String, reason: String = "") {
        event("import", mapOf(
            "name" to QaSessionLog.fileName(fileName),
            "bytes" to bytes.toString(),
            "durationMs" to durationMs.toString(),
            "outcome" to outcome,
            "reason" to reason.take(160),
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
