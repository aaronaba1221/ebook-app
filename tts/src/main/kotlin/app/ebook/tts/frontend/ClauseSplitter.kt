// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

import app.ebook.tts.CandidateVoiceConfig

/**
 * Splits one sentence into synthesis clauses.
 *
 * [SentenceSplitter] still owns sentence boundaries. Those sentences stay the
 * seek and word-highlight unit. A sentence is spoken as one clause unless it is
 * longer than about [MAX_CHARS] characters or its estimated audio is longer than
 * about [MAX_AUDIO_MS]. Cuts prefer `,` `;` `:` and otherwise fall on a word
 * boundary. A single word that is itself over the budget is kept whole.
 *
 * Duration is estimated, not measured: about [CHARS_PER_SECOND] characters per
 * second at length_scale 1, or [PHONEME_MS] per phoneme when a count is known,
 * scaled by `lengthScale / speed`. At the shipping length_scale 1.08 the audio
 * cap lands near 111 characters, so the 6 s rule trips before the 120 character
 * cap for typical prose.
 */
object ClauseSplitter {
    const val MAX_CHARS = 120
    const val MAX_AUDIO_MS = 6_000L

    /** Words in the first clause after Play or seek, unless a comma comes first. */
    const val LEAD_WORDS = 6

    /** English read-aloud rate at length_scale 1 and speed 1. 20 cps × 6 s = 120 characters. */
    const val CHARS_PER_SECOND = 20.0

    /** Rough VITS phoneme duration at length_scale 1 and speed 1. */
    const val PHONEME_MS = 80.0

    data class Clause(
        val text: String,
        /** Inclusive start into the sentence string passed to [split]. */
        val start: Int,
        /** Exclusive end into that sentence string. */
        val end: Int,
    )

    fun split(
        sentence: String,
        lengthScale: Float = CandidateVoiceConfig.DEFAULT_LENGTH_SCALE,
        speed: Float = 1f,
        phonemeCount: Int? = null,
    ): List<Clause> {
        if (sentence.isEmpty()) return emptyList()
        val maxChars = maxClauseChars(lengthScale, speed, sentence.length, phonemeCount)
        val phoneMs = phonemeCount?.let { phonemeAudioMs(it, lengthScale, speed) } ?: 0L
        if (sentence.length <= maxChars && phoneMs <= MAX_AUDIO_MS) {
            return listOf(Clause(sentence, 0, sentence.length))
        }
        return pack(sentence, maxChars)
    }

    /**
     * Same as [split], but the first clause ends at the first comma or after
     * [LEAD_WORDS] words so playback can start in about a second and a half.
     * Offsets stay indexes into [sentence].
     */
    fun splitLeading(
        sentence: String,
        lengthScale: Float = CandidateVoiceConfig.DEFAULT_LENGTH_SCALE,
        speed: Float = 1f,
        phonemeCount: Int? = null,
    ): List<Clause> {
        val cut = leadEnd(sentence)
        if (cut <= 0 || cut >= sentence.length) return split(sentence, lengthScale, speed, phonemeCount)
        val head = trimmed(sentence, 0, cut) ?: return split(sentence, lengthScale, speed, phonemeCount)
        val rest = split(sentence.substring(cut), lengthScale, speed, phonemeCount = null).map { clause ->
            Clause(clause.text, clause.start + cut, clause.end + cut)
        }
        return listOf(head) + rest
    }

    /** Exclusive end of the short lead, or [sentence] length when it is already short. */
    fun leadEnd(sentence: String): Int {
        var words = 0
        var i = 0
        while (i < sentence.length) {
            val c = sentence[i]
            if (c == ',' || c == ';' || c == ':') return i + 1
            val wordStart = i == 0 || sentence[i - 1].isWhitespace()
            if (wordStart && !c.isWhitespace()) {
                words++
                if (words > LEAD_WORDS) return i
            }
            i++
        }
        return sentence.length
    }

    /**
     * Largest clause length that stays within both the character cap and the
     * estimated 6 s audio cap. A phoneme-heavy sentence tightens the budget so
     * the pieces, not only the whole sentence, stay under about 6 s.
     */
    fun maxClauseChars(
        lengthScale: Float,
        speed: Float,
        sentenceChars: Int,
        phonemeCount: Int?,
    ): Int {
        val perCharMs = charAudioMs(1, lengthScale, speed).coerceAtLeast(1L)
        var max = minOf(MAX_CHARS, (MAX_AUDIO_MS / perCharMs).toInt()).coerceAtLeast(1)
        if (phonemeCount != null && phonemeCount > 0 && sentenceChars > 0) {
            val phoneMs = phonemeAudioMs(phonemeCount, lengthScale, speed)
            if (phoneMs > MAX_AUDIO_MS) {
                val fit = (sentenceChars.toLong() * MAX_AUDIO_MS / phoneMs).toInt().coerceAtLeast(1)
                max = minOf(max, fit)
            }
        }
        return max
    }

    fun charAudioMs(charCount: Int, lengthScale: Float, speed: Float): Long {
        if (charCount <= 0) return 0L
        val scale = lengthScale.toDouble() / speed.toDouble().coerceAtLeast(0.1)
        return (charCount / CHARS_PER_SECOND * scale * 1000.0).toLong()
    }

    fun phonemeAudioMs(phonemeCount: Int, lengthScale: Float, speed: Float): Long {
        if (phonemeCount <= 0) return 0L
        val scale = lengthScale.toDouble() / speed.toDouble().coerceAtLeast(0.1)
        return (phonemeCount * PHONEME_MS * scale).toLong()
    }

    private fun pack(sentence: String, maxChars: Int): List<Clause> {
        val out = ArrayList<Clause>()
        var start = 0
        val n = sentence.length
        while (start < n) {
            while (start < n && sentence[start].isWhitespace()) start++
            if (start >= n) break
            if (n - start <= maxChars) {
                out.add(Clause(sentence.substring(start), start, n))
                break
            }
            val punct = bestPunctCut(sentence, start, maxChars)
            val cut = if (punct > start) punct else bestWordCut(sentence, start, maxChars)
            if (cut <= start) {
                out.add(Clause(sentence.substring(start), start, n))
                break
            }
            val clause = trimmed(sentence, start, cut) ?: break
            out.add(clause)
            start = cut
        }
        return out
    }

    /** Last `,` `;` `:` whose clause still fits, or -1 when none does. */
    private fun bestPunctCut(text: String, start: Int, maxChars: Int): Int {
        var best = -1
        var i = start
        while (i < text.length) {
            val c = text[i]
            if (c == ',' || c == ';' || c == ':') {
                val end = i + 1
                if (end - start <= maxChars) best = end else break
            }
            i++
        }
        return best
    }

    /**
     * Exclusive end index of the longest prefix of whole words that fits.
     * If the next word alone is over the budget, that word is taken whole.
     */
    private fun bestWordCut(text: String, start: Int, maxChars: Int): Int {
        var last = -1
        var i = start
        while (i < text.length) {
            if (text[i].isWhitespace()) {
                val len = i - start
                if (len in 1..maxChars) last = i else break
            }
            i++
        }
        if (last > start) return last
        var j = start
        while (j < text.length && !text[j].isWhitespace()) j++
        return j
    }

    private fun trimmed(text: String, start: Int, end: Int): Clause? {
        var s = start
        var e = end
        while (s < e && text[s].isWhitespace()) s++
        while (e > s && text[e - 1].isWhitespace()) e--
        if (s >= e) return null
        return Clause(text.substring(s, e), s, e)
    }
}
