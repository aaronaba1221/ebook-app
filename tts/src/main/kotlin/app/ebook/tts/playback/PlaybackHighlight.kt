// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

import app.ebook.core.model.TextRange
import app.ebook.core.text.SpokenDisplayMap
import app.ebook.tts.WordTimingEstimator

/**
 * Where the tint and the line band sit, in display offsets.
 * Both ranges come from the same playhead sample, so they cannot drift apart.
 */
data class DisplayHighlight(
    val sentenceIndex: Int,
    val sentence: TextRange,
    val word: TextRange,
    val line: TextRange,
    val localFrame: Long,
)

/**
 * One sentence whose audio occupies [startFrame, startFrame + frameCount) on the track.
 * [spokenStart] is that sentence's start in [SpokenDisplayMap.spoken].
 */
data class SentenceAnchor(
    val index: Int,
    val startFrame: Long,
    val frameCount: Long,
    val spokenStart: Int,
    val spoken: String,
)

/**
 * Highlight position taken from the audio that has actually been presented.
 *
 * [playheadFrame] is an AudioTrack timestamp (or the Media3 position converted to PCM frames
 * at the track rate). It is not a wall-clock fraction of the chapter. Inside the sentence
 * that owns that frame, the word is still the phoneme-or-character estimate. [speed] is not
 * applied here: a speed change resynthesizes, and the new sentence anchor already has the
 * new frame count. Scaling the playhead by the UI rate would run the tint ahead of the audio.
 */
object PlaybackHighlight {
    fun at(
        playheadFrame: Long,
        playing: Boolean,
        anchors: List<SentenceAnchor>,
        map: SpokenDisplayMap,
        displayText: String,
        held: DisplayHighlight? = null,
        speed: Float = 1f,
    ): DisplayHighlight? {
        if (!playing) return held
        if (anchors.isEmpty() || map.spoken.isEmpty()) return held
        val speedIgnored = speed
        if (speedIgnored.isNaN()) return held
        val frame = playheadFrame.coerceAtLeast(0L)
        val anchor = anchorAt(anchors, frame)
        val local = (frame - anchor.startFrame).coerceIn(0L, anchor.frameCount.coerceAtLeast(0L))
        val words = WordTimingEstimator.estimate(anchor.spoken, anchor.frameCount.coerceAtLeast(1L))
        val word = words.lastOrNull { local >= it.startFrame && (local < it.endFrame || it === words.last()) }
            ?: return held
        val spokenWord = TextRange(
            anchor.spokenStart + word.range.start,
            anchor.spokenStart + word.range.end,
        )
        val displayWord = map.toDisplay(spokenWord).clamp(displayText.length)
        val sentenceSpoken = TextRange(anchor.spokenStart, anchor.spokenStart + anchor.spoken.length)
        val sentence = map.toDisplay(sentenceSpoken).clamp(displayText.length)
        val line = lineAt(displayText, displayWord.start)
        return DisplayHighlight(anchor.index, sentence, displayWord, line, local)
    }

    /**
     * Frames the hardware has presented. [framePosition] and [stampNanos] are one
     * AudioTrack timestamp. [nowNanos] is the clock used only to extrapolate that stamp,
     * not to walk the chapter text.
     */
    fun framesPresented(framePosition: Long, stampNanos: Long, nowNanos: Long, sampleRateHz: Int): Long {
        val elapsed = (nowNanos - stampNanos).coerceAtLeast(0L)
        val rate = sampleRateHz.coerceAtLeast(1)
        val advanced = elapsed * rate / 1_000_000_000L
        return framePosition + advanced
    }

    private fun anchorAt(anchors: List<SentenceAnchor>, frame: Long): SentenceAnchor {
        for (anchor in anchors) {
            val end = anchor.startFrame + anchor.frameCount
            if (frame < end || anchor == anchors.last()) return anchor
        }
        return anchors.last()
    }

    private fun lineAt(text: String, offset: Int): TextRange {
        if (text.isEmpty()) return TextRange(0, 0)
        val at = offset.coerceIn(0, text.lastIndex)
        val start = text.lastIndexOf('\n', at).let { if (it < 0) 0 else it + 1 }
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        return TextRange(start, end.coerceAtLeast(start))
    }

    private fun TextRange.clamp(length: Int): TextRange {
        val start = this.start.coerceIn(0, length)
        val end = this.end.coerceIn(start, length)
        return TextRange(start, end)
    }
}
