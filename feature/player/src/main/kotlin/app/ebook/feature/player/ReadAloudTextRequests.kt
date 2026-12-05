// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.core.model.TextRange
import app.ebook.core.text.BreakIteratorSentenceSegmenter
import app.ebook.core.text.SpokenDisplayMap
import app.ebook.tts.SpeechRequest
import app.ebook.tts.WordTimingEstimator
import java.util.Locale

data class PlannedUtterance(
    val request: SpeechRequest,
    val sourceRange: TextRange,
    val normalizedRange: TextRange,
)

data class ReadAloudPlan(
    val spoken: SpokenDisplayMap,
    val utterances: List<PlannedUtterance>,
)

/** Turns imported book text into utterances and keeps the map back to the source. */
object ReadAloudTextRequests {
    private val segmenter = BreakIteratorSentenceSegmenter()

    fun requests(text: String, locale: Locale = Locale.US): List<SpeechRequest> =
        plan(text, locale).utterances.map { it.request }

    fun plan(text: String, locale: Locale = Locale.US): ReadAloudPlan {
        val spoken = SpokenDisplayMap.of(text)
        if (spoken.spoken.isBlank()) return ReadAloudPlan(spoken, emptyList())
        val utterances = segmenter.sentences(spoken.spoken, locale).mapIndexedNotNull { index, range ->
            val raw = spoken.spoken.substring(range.start, range.end)
            val lead = raw.indexOfFirst { !it.isWhitespace() }
            if (lead < 0) return@mapIndexedNotNull null
            val trail = raw.indexOfLast { !it.isWhitespace() }
            val spokenRange = TextRange(range.start + lead, range.start + trail + 1)
            val said = spoken.spoken.substring(spokenRange.start, spokenRange.end)
            if (!said.any { it.isLetterOrDigit() }) return@mapIndexedNotNull null
            PlannedUtterance(
                request = SpeechRequest(utteranceId = "book-$index", text = said, locale = locale),
                sourceRange = spoken.toDisplay(spokenRange),
                normalizedRange = spokenRange,
            )
        }
        return ReadAloudPlan(spoken, utterances)
    }

    /**
     * (sentenceIndex, char offset in that sentence's request text) for a source offset.
     * A miss uses the sentence that starts at or before the offset. It does not
     * fall back to sentence 0 when the offset is past the opening sentence.
     */
    fun locate(textPlan: ReadAloudPlan, sourceOffset: Int): Pair<Int, Int>? {
        if (textPlan.utterances.isEmpty()) return null
        val exact = textPlan.utterances.indexOfFirst { sourceOffset in it.sourceRange }
        val utterance = if (exact >= 0) {
            exact
        } else {
            val floor = textPlan.utterances.indexOfLast { it.sourceRange.start <= sourceOffset }
            when {
                floor > 0 -> floor
                sourceOffset > textPlan.utterances.first().sourceRange.end && textPlan.utterances.size > 1 -> {
                    val end = textPlan.utterances.last().sourceRange.end.coerceAtLeast(1)
                    ((sourceOffset.toDouble() / end) * textPlan.utterances.lastIndex)
                        .toInt()
                        .coerceIn(1, textPlan.utterances.lastIndex)
                }
                else -> floor.coerceAtLeast(0)
            }
        }
        val item = textPlan.utterances[utterance]
        val spokenAt = textPlan.spoken.toSpoken(sourceOffset)
            .coerceIn(item.normalizedRange.start, item.normalizedRange.end)
        val charOffset = (spokenAt - item.normalizedRange.start).coerceIn(0, item.request.text.length)
        val snapped = WordTimingEstimator.wordStartAt(item.request.text, charOffset)
        return utterance to snapped
    }

    fun plainWord(textPlan: ReadAloudPlan, sentenceIndex: Int, wordInRequest: TextRange?): TextRange? {
        val item = textPlan.utterances.getOrNull(sentenceIndex) ?: return null
        if (wordInRequest == null) return item.sourceRange
        val start = (item.normalizedRange.start + wordInRequest.start).coerceIn(item.normalizedRange.start, item.normalizedRange.end)
        val end = (item.normalizedRange.start + wordInRequest.end).coerceIn(start, item.normalizedRange.end)
        if (start >= end) return item.sourceRange
        return textPlan.spoken.toDisplay(TextRange(start, end))
    }
}
