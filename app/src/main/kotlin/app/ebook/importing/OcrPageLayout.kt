// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import app.ebook.core.formats.PageLayout
import app.ebook.core.formats.PageSpan
import app.ebook.ocr.text.TextSpan

/** Word and line boxes from the same OCR text the voice speaks. */
internal fun layoutFromOcr(text: String, spans: List<TextSpan>): PageLayout {
    if (text.isEmpty() || spans.isEmpty()) return PageLayout(text, emptyList(), emptyList())
    val words = spans.map { span ->
        val box = span.box.norm
        PageSpan(span.start, span.end, box.left, box.top, box.right, box.bottom)
    }
    val lines = spans.groupBy { Triple(it.blockId, it.paragraphIndex, it.lineIndex) }
        .values
        .map { group ->
            PageSpan(
                group.minOf { it.start },
                group.maxOf { it.end },
                group.minOf { it.box.norm.left },
                group.minOf { it.box.norm.top },
                group.maxOf { it.box.norm.right },
                group.maxOf { it.box.norm.bottom },
            )
        }
        .sortedBy { it.start }
    return PageLayout(text, words, lines)
}
