// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ImportCancelTest {
    @Test fun cancelStopsBackgroundTextWork() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val job = CoroutineScope(Dispatchers.Default).launch { gate.await() }
        ImportScheduler.track(job)
        ImportScheduler.cancel()
        assertTrue(job.isCancelled)
        gate.cancel()
    }
}
