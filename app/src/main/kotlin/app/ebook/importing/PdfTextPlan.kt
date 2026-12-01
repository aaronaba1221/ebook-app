// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import app.ebook.ocr.pdf.DocumentTextVerdict
import app.ebook.ocr.pdf.PdfTextLayerGate
import app.ebook.ocr.pdf.PdfTextProbe
import app.ebook.ocr.pdf.TextLayerAssessor

/**
 * Decides which PDF pages use the embedded text layer and which go to OCR.
 * This is the existing :ocr probe path (TextLayerAssessor + PdfTextLayerGate), not a second parser.
 */
data class PdfTextPlan(
    val verdict: DocumentTextVerdict,
    val sources: List<PdfTextLayerGate.PageSource>,
    val embedded: Map<Int, String>,
)

object PdfTextPlanBuilder {
    suspend fun build(probe: PdfTextProbe): PdfTextPlan {
        val count = probe.pageCount
        if (count <= 0) {
            return PdfTextPlan(DocumentTextVerdict.SCANNED_NO_TEXT, emptyList(), emptyMap())
        }
        val sampleIndexes = TextLayerAssessor.samplePageIndices(count)
        val samples = sampleIndexes.map { probe.sample(it) }
        val document = TextLayerAssessor.assessDocument(samples)
        val sources = PdfTextLayerGate.plan(count, document)
        val embedded = linkedMapOf<Int, String>()
        for (index in sources.indices) {
            if (sources[index] != PdfTextLayerGate.PageSource.EMBEDDED_TEXT) continue
            val text = samples.firstOrNull { it.pageIndex == index }?.text ?: probe.sample(index).text
            if (text.isNotBlank()) embedded[index] = text.trim()
        }
        return PdfTextPlan(document.verdict, sources, embedded)
    }

    fun speakable(plan: PdfTextPlan, ocrText: Map<Int, String>): String =
        plan.sources.indices.mapNotNull { index ->
            when (plan.sources[index]) {
                PdfTextLayerGate.PageSource.EMBEDDED_TEXT -> plan.embedded[index]
                PdfTextLayerGate.PageSource.OCR -> ocrText[index]
            }
        }.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
}
