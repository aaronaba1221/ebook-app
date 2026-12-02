// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.core.model.TextRange
import app.ebook.core.text.BasicSpeakableTextNormalizer
import app.ebook.core.text.BreakIteratorSentenceSegmenter
import app.ebook.core.text.NormalizedText
import app.ebook.tts.SpeechRequest
import app.ebook.tts.WordTimingEstimator
import java.util.Locale

data class PlannedUtterance(
    val request: SpeechRequest,
    val sourceRange: TextRange,
    val normalizedRange: TextRange,
)

data class ReadAloudPlan(
    val normalized: NormalizedText,
    val utterances: List<PlannedUtterance>,
)

/** Turns imported book text into utterances and keeps the map back to the source. */
object ReadAloudTextRequests {
    private val normalizer = BasicSpeakableTextNormalizer()
    private val segmenter = BreakIteratorSentenceSegmenter()

    fun requests(text: String, locale: Locale = Locale.US): List<SpeechRequest> =
        plan(text, locale).utterances.map { it.request }

    fun plan(text: String, locale: Locale = Locale.US): ReadAloudPlan {
        val normalized = normalizer.normalize(text)
        if (normalized.text.isBlank()) return ReadAloudPlan(normalized, emptyList())
        val utterances = segmenter.sentences(normalized.text, locale).mapIndexedNotNull { index, range ->
            val raw = normalized.text.substring(range.start, range.end)
            val lead = raw.indexOfFirst { !it.isWhitespace() }
            if (lead < 0) return@mapIndexedNotNull null
            val trail = raw.indexOfLast { !it.isWhitespace() }
            val normRange = TextRange(range.start + lead, range.start + trail + 1)
            val spoken = normalized.text.substring(normRange.start, normRange.end)
            PlannedUtterance(
                request = SpeechRequest(utteranceId = "book-$index", text = spoken, locale = locale),
                sourceRange = normalized.toSource(normRange),
                normalizedRange = normRange,
            )
        }
        return ReadAloudPlan(normalized, utterances)
    }

    /** (sentenceIndex, char offset in that sentence's request text) for a source offset. */
    fun locate(textPlan: ReadAloudPlan, sourceOffset: Int): Pair<Int, Int>? {
        if (textPlan.utterances.isEmpty()) return null
        val utterance = textPlan.utterances.indexOfFirst { sourceOffset in it.sourceRange }
            .takeIf { it >= 0 }
            ?: textPlan.utterances.indexOfFirst { sourceOffset < it.sourceRange.end }.takeIf { it >= 0 }
            ?: return null
        val item = textPlan.utterances[utterance]
        val normAt = textPlan.normalized.toNormalized(sourceOffset)
            .coerceIn(item.normalizedRange.start, item.normalizedRange.end)
        val charOffset = (normAt - item.normalizedRange.start).coerceIn(0, item.request.text.length)
        val snapped = WordTimingEstimator.wordStartAt(item.request.text, charOffset)
        return utterance to snapped
    }

    fun plainWord(textPlan: ReadAloudPlan, sentenceIndex: Int, wordInRequest: TextRange?): TextRange? {
        val item = textPlan.utterances.getOrNull(sentenceIndex) ?: return null
        if (wordInRequest == null) return item.sourceRange
        val start = (item.normalizedRange.start + wordInRequest.start).coerceIn(item.normalizedRange.start, item.normalizedRange.end)
        val end = (item.normalizedRange.start + wordInRequest.end).coerceIn(start, item.normalizedRange.end)
        if (start >= end) return item.sourceRange
        return textPlan.normalized.toSource(TextRange(start, end))
    }
}
