// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Imports off the Activity coroutine so a long PDF or OCR job is not cancelled when the
 * user leaves the library screen, and the UI thread is not blocked.
 */
object ImportScheduler {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val status = MutableStateFlow<String?>(null)

    fun enqueue(context: Context, uris: List<Uri>) {
        val app = context.applicationContext
        status.value = "Importing…"
        scope.launch {
            val message = try {
                DeviceBookImporter(app).importAll(uris)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                error.message ?: "Couldn't import that file."
            }
            status.value = message
        }
    }
}
