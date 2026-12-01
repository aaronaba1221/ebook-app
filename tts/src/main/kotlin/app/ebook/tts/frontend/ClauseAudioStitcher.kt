// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

import app.ebook.core.model.TextRange
import app.ebook.tts.WordTimingEstimator

/**
 * Places per-clause PCM and proportional word timings onto the original sentence.
 *
 * [WordTimingEstimator] still weights words inside a clause. Frame 0 of the first
 * [Part] passed in is frame 0 of the result. Character ranges gain the clause's
 * start offset in the sentence. Callers that already emitted an earlier clause
 * pass only the new clause, then add the sample count of the earlier clauses
 * themselves. Passing those earlier parts again would recompute frames that
 * have already been emitted. Highlighting and seek keep using the sentence,
 * not the clause.
 */
object ClauseAudioStitcher {
    data class Part(
        val clause: ClauseSplitter.Clause,
        val samples: ShortArray,
        /** One entry per whitespace-delimited word in [ClauseSplitter.Clause.text], or empty to use character weights. */
        val phonemeCounts: List<Int> = emptyList(),
    )

    data class Stitched(
        val samples: ShortArray,
        val timing: WordTimingEstimator.TimingMap,
    )

    fun stitch(
        sentence: String,
        parts: List<Part>,
        sampleRateHz: Int,
        utteranceId: String,
    ): Stitched {
        var total = 0
        for (part in parts) total += part.samples.size
        val samples = ShortArray(total)
        val words = ArrayList<WordTimingEstimator.TimedWord>()
        var copied = 0
        var frameBase = 0L
        for (part in parts) {
            if (part.samples.isNotEmpty()) {
                part.samples.copyInto(samples, copied)
                copied += part.samples.size
            }
            val local = localWords(part)
            for (word in local) {
                words.add(
                    word.copy(
                        range = TextRange(
                            part.clause.start + word.range.start,
                            part.clause.start + word.range.end,
                        ),
                        startFrame = frameBase + word.startFrame,
                        endFrame = frameBase + word.endFrame,
                    ),
                )
            }
            frameBase += part.samples.size.toLong()
        }
        return Stitched(
            samples = samples,
            timing = WordTimingEstimator.TimingMap(
                utteranceId = utteranceId,
                text = sentence,
                sampleRateHz = sampleRateHz,
                totalFrames = samples.size.toLong(),
                words = words,
            ),
        )
    }

    private fun localWords(part: Part): List<WordTimingEstimator.TimedWord> {
        val text = part.clause.text
        val frames = part.samples.size.toLong()
        val wordCount = WordTimingEstimator.words(text).size
        return if (wordCount > 0 && part.phonemeCounts.size == wordCount) {
            WordTimingEstimator.estimateByPhonemes(text, frames, part.phonemeCounts)
        } else {
            WordTimingEstimator.estimate(text, frames)
        }
    }
}
