// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class PdfRenderGateTest {
    @Test
    fun aStuckDrawIsCancelledAndTheNextCallRuns() {
        val pdf = File.createTempFile("stuck", ".pdf")
        val started = CountDownLatch(1)
        assertThrows(IllegalStateException::class.java) {
            PdfRenderGate.call(pdf, 40) {
                started.countDown()
                Thread.sleep(30_000)
                "late"
            }
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertEquals("ready", PdfRenderGate.call(pdf, 1_000) { "ready" })
        pdf.delete()
    }

    @Test
    fun releaseKeepsTheReadiumTapListenerFieldNames() {
        val rules = File("proguard-rules.pro").readText()
        assertTrue(rules.contains("inputListener"))
        assertTrue(rules.contains("CompositeInputListener"))
        assertTrue(rules.contains("java.util.List listeners"))
        assertTrue(rules.contains("EpubNavigatorFragment"))
        assertTrue(rules.contains("androidx.fragment.app.Fragment"))
    }

    @Test
    fun playPdfiumGoesThroughTheSameGate() {
        val source = File("src/play/kotlin/app/ebook/importing/FlavorPdfPages.kt").readText()
        val bitmap = source.substringAfter("fun renderBitmap")
        assertTrue(bitmap.contains("PdfRenderGate.call"))
        assertTrue(bitmap.contains("renderBitmapNow"))
    }
}
