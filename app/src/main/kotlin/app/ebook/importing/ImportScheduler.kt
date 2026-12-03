// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.content.Context
import android.net.Uri
import app.ebook.CrashLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * One import notice. [id] changes on every update, including a successful import whose
 * [message] is null, so the shelf cannot miss the refresh when StateFlow conflates.
 * [message] is "Importing…", an error, or null when the book was added.
 */
data class ImportNotice(val id: Long, val message: String?)

/**
 * Imports off the Activity coroutine so a long PDF or OCR job is not cancelled when the
 * user leaves the library screen, and the UI thread is not blocked.
 * The importer here is a different [DeviceBookImporter] from the shelf. Both read the
 * same filesDir library.json. [ReadingLibrary] shares its index across those instances.
 */
object ImportScheduler {
    const val IMPORTING = "Importing…"

    private val ids = AtomicLong()
    val status = MutableStateFlow<ImportNotice?>(null)
    private val failures = CoroutineExceptionHandler { _, error ->
        status.value = ImportNotice(ids.incrementAndGet(), error.message ?: "Couldn't import that file.")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + failures)
    private val gate = Mutex()
    private var current: kotlinx.coroutines.Job? = null
    private val backgroundLock = Any()
    private val background = mutableListOf<kotlinx.coroutines.Job>()

    /** OCR and text extraction started after the book is openable. [cancel] stops these too. */
    fun track(job: kotlinx.coroutines.Job) {
        synchronized(backgroundLock) { background += job }
        job.invokeOnCompletion { synchronized(backgroundLock) { background.remove(job) } }
    }

    fun cancel() {
        current?.cancel()
        val jobs = synchronized(backgroundLock) { background.toList() }
        jobs.forEach { it.cancel() }
    }

    fun enqueue(context: Context, uris: List<Uri>) {
        val app = context.applicationContext
        status.value = ImportNotice(ids.incrementAndGet(), IMPORTING)
        current = scope.launch {
            gate.withLock {
                val message = try {
                    DeviceBookImporter(app).importAll(uris, { progress ->
                        status.value = ImportNotice(ids.incrementAndGet(), progress)
                    }) { job -> track(job) }
                } catch (cancelled: CancellationException) {
                    "Import cancelled."
                } catch (error: Throwable) {
                    CrashLog.record(File(app.filesDir, "crash.log"), Thread.currentThread(), error)
                    when (error) {
                        is OutOfMemoryError -> "That file is too large to import."
                        else -> error.message ?: "Couldn't import that file."
                    }
                }
                status.value = ImportNotice(ids.incrementAndGet(), message)
            }
        }
    }
}
