// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.core.model.TextRange
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * One word-highlight update for the reader UI.
 *
 * [word] and [sentence] are half-open UTF-16 ranges in the same coordinate space as
 * [WordTimingEstimator.TimingMap.text] (normalised speakable text). The reader composes these
 * through [app.ebook.core.text.NormalizedText.toSource] onto book / Readium offsets
 * (see `docs/adr/0001-two-speakable-text-normalizers.md`).
 *
 * [atFrame] is the playhead in PCM frames at [sampleRateHz] within the current sentence.
 */
data class WordHighlight(
    val utteranceId: String,
    val sentenceIndex: Int,
    val sentence: TextRange,
    val word: TextRange?,
    val atFrame: Long,
    val wordStartFrame: Long,
    val wordEndFrame: Long,
    val sampleRateHz: Int,
)

/**
 * Emits [WordHighlight] as the playhead advances. Implementations sample the player position
 * (see `docs/read-aloud/DESIGN.md` § word-highlight sync) and look up
 * [WordTimingEstimator.TimingMap.wordAtFrame].
 *
 * [current] is the latest value (or null before the first sentence starts). The flow is hot;
 * collectors on the main thread drive Compose highlighting in `:feature:reader`.
 */
interface WordHighlightClock {
    val current: StateFlow<WordHighlight?>
    val highlights: Flow<WordHighlight>
}

/** STUB. Full clock is wired with the Media3 / AudioTrack player in the full build. */
class StubWordHighlightClock(
    override val current: StateFlow<WordHighlight?>,
    override val highlights: Flow<WordHighlight>,
) : WordHighlightClock
