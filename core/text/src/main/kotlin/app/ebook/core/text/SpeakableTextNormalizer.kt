// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.text

import app.ebook.core.model.TextRange

/**
 * Turns book text into what the TTS frontend should speak, keeping a map back to the source so word highlighting and
 * locators stay exact. TTS-side counterpart of Lens's OCR token helper `app.ebook.ocr.text.SpeakableTextNormalizer`
 * (an object that joins OCR tokens); the two are deliberately separate.
 *
 * Contract: deterministic for a given [version] (the voice-package spec hashes normalised text together with
 * `normalizerVersion`), pure, thread-safe.
 */
interface SpeakableTextNormalizer {
    /** Bumped whenever output can change for the same input. */
    val version: Int

    fun normalize(source: String): NormalizedText
}

/**
 * [text] is the speakable string. [sourceOffsets] has `text.length + 1` entries: `sourceOffsets[i]` is the UTF-16 offset
 * in the source of output char i (the last entry maps the end). All offsets are half-open UTF-16 offsets.
 */
class NormalizedText(val text: String, private val sourceOffsets: IntArray) {
    init {
        require(sourceOffsets.size == text.length + 1) { "offset map must have text.length + 1 entries" }
    }

    /**
     * First normalised index whose source offset is at or after [sourceOffset].
     * The result is in `0..text.length`.
     */
    fun toNormalized(sourceOffset: Int): Int {
        if (sourceOffset <= sourceOffsets.first()) return 0
        if (sourceOffset >= sourceOffsets.last()) return text.length
        var lo = 0
        var hi = sourceOffsets.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sourceOffsets[mid] < sourceOffset) lo = mid + 1 else hi = mid
        }
        return lo.coerceAtMost(text.length)
    }

    /** Maps a half-open range in [text] back to a half-open range in the source. */
    fun toSource(range: TextRange): TextRange {
        require(range.end <= text.length) { "range $range outside normalised text of length ${text.length}" }
        val start = sourceOffsets[range.start]
        val end = if (range.length == 0) start else sourceOffsets[range.end - 1] + 1
        return TextRange(start, maxOf(start, end))
    }
}

/** Splits normalised text into sentences (the TTS synthesis unit). */
fun interface SentenceSegmenter {
    fun sentences(text: String, locale: java.util.Locale): List<TextRange>
}
