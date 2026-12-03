// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

/**
 * The same two edits as the OCR module's embedded-text cleaner, plus the raw index of
 * every surviving character. A character box list for the raw string can then be retargeted
 * onto the cleaned string. Kept here so the reader does not need a change in the OCR submodule.
 */
object EmbeddedTextIndex {
    const val PDFIUM_HYPHEN_MARKER: Char = '\uFFFE'
    const val SOFT_HYPHEN: Char = '\u00AD'

    data class Indexed(val text: String, val rawIndex: IntArray)

    fun clean(raw: String): Indexed {
        if (raw.isEmpty()) return Indexed("", IntArray(0))
        val marked = StringBuilder(raw.length)
        val markedRaw = ArrayList<Int>(raw.length)
        for (i in raw.indices) {
            val c = raw[i]
            marked.append(if (c == PDFIUM_HYPHEN_MARKER) SOFT_HYPHEN else c)
            markedRaw += i
        }
        val src = marked.toString()
        val out = StringBuilder(src.length)
        val index = ArrayList<Int>(src.length)
        var i = 0
        while (i < src.length) {
            if (src[i] == '-') {
                var j = i + 1
                if (j < src.length && src[j] == '\r') j++
                if (j < src.length && src[j] == '\n') {
                    val k = j + 1
                    if (k < src.length && src[k].isLowerCase()) {
                        out.append(SOFT_HYPHEN)
                        index += markedRaw[i]
                        i = k
                        continue
                    }
                }
            }
            out.append(src[i])
            index += markedRaw[i]
            i++
        }
        return Indexed(out.toString(), index.toIntArray())
    }
}
