// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import app.ebook.core.text.BasicSpeakableTextNormalizer
import app.ebook.core.text.BreakIteratorSentenceSegmenter
import app.ebook.tts.SpeechRequest
import java.util.Locale

/** Turns imported book text into the utterances the existing speech engines already accept. */
object ReadAloudTextRequests {
    fun requests(text: String, locale: Locale = Locale.US): List<SpeechRequest> {
        val normalised = BasicSpeakableTextNormalizer().normalize(text).text
        if (normalised.isBlank()) return emptyList()
        return BreakIteratorSentenceSegmenter().sentences(normalised, locale).mapIndexedNotNull { index, range ->
            val sentence = normalised.substring(range.start, range.end).trim()
            if (sentence.isEmpty()) null else SpeechRequest(utteranceId = "book-$index", text = sentence, locale = locale)
        }
    }
}
