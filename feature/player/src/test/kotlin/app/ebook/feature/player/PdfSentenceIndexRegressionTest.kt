// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.core.formats.PdfContentText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PdfSentenceIndexRegressionTest {
    @Test fun theSpokenSentenceIsTheOneThatContainsTheCharacter() {
        // WHY: a fixed regression. PDF speech picks a sentence from the character offset. A line or a word number is not that sentence.
        val pdf = textPdf("BT /F1 12 Tf 72 100 Td (Alpha ends. Beta begins.) Tj ET\n")
        val extracted = checkNotNull(PdfContentText.layout(pdf, 0)).layout.text
        val page = extracted + "\nDr. Ada wrote more."
        val plan = ReadAloudTextRequests.plan(page)
        val beta = page.indexOf("Beta")
        val ada = page.indexOf("Ada")
        val doctor = page.indexOf("Dr.")
        val wrote = page.indexOf("wrote")
        val betaSentence = checkNotNull(ReadAloudTextRequests.locate(plan, beta)).first
        val adaSentence = checkNotNull(ReadAloudTextRequests.locate(plan, ada)).first
        assertTrue(betaSentence > 0, page)
        assertEquals(adaSentence, checkNotNull(ReadAloudTextRequests.locate(plan, doctor)).first)
        assertEquals(adaSentence, checkNotNull(ReadAloudTextRequests.locate(plan, wrote)).first)
        assertNotEquals(page.substring(0, beta).count { it == '\n' }, betaSentence)
        val wordNumber = page.split(Regex("\\s+")).indexOfFirst { it.startsWith("Beta") }
        assertNotEquals(wordNumber, betaSentence)
        assertTrue(plan.utterances[betaSentence].request.text.contains("Beta"))
        assertTrue(plan.utterances[adaSentence].request.text.contains("Ada") || plan.utterances[adaSentence].request.text.contains("Doctor"))
        assertTrue(beta in plan.utterances[betaSentence].sourceRange)
    }

    private fun textPdf(stream: String): ByteArray {
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Contents 4 0 R >>",
            "<< /Length ${stream.length} >>\nstream\n${stream}endstream",
        )
        val body = StringBuilder("%PDF-1.4\n")
        objects.forEachIndexed { index, obj ->
            body.append("${index + 1} 0 obj\n").append(obj).append("\nendobj\n")
        }
        body.append("trailer << /Root 1 0 R >>\n%%EOF\n")
        return body.toString().toByteArray(Charsets.ISO_8859_1)
    }
}
