// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import app.ebook.core.formats.PageLayout
import app.ebook.core.formats.PageSpan
import app.ebook.ocr.text.TextSpan

/** Word and line boxes from the same OCR text the voice speaks. */
internal fun layoutFromOcr(text: String, spans: List<TextSpan>): PageLayout {
    if (text.isEmpty() || spans.isEmpty()) return PageLayout(text, emptyList(), emptyList())
    val items = spans.mapNotNull { span ->
        if (span.start < 0 || span.end > text.length || span.end <= span.start) return@mapNotNull null
        val word = text.substring(span.start, span.end).trim()
        if (word.isEmpty()) return@mapNotNull null
        val box = span.box.norm
        word to PageSpan(0, 0, box.left, box.top, box.right, box.bottom)
    }
    return PageLayout.fromVisualWords(items)
}
