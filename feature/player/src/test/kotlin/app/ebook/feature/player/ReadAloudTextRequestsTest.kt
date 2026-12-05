// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import app.ebook.core.formats.PdfPageSpeech
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ReadAloudTextRequestsTest {
    @Test fun splitsBookTextIntoUtterancesTheSpeechEngineCanSpeak() {
        val requests = ReadAloudTextRequests.requests("It was late. The dock was quiet.")
        assertEquals(listOf("It was late.", "The dock was quiet."), requests.map { it.text })
        assertTrue(requests.all { it.utteranceId.startsWith("book-") })
    }

    @Test fun aSeparatorOfStarsIsNotASentence() {
        val text = "One. Two. Three. Four. Five. Six.\n*******\n"
        val plan = ReadAloudTextRequests.plan(text)
        assertTrue(plan.utterances.isNotEmpty())
        assertTrue(plan.utterances.none { it.request.text.contains('*') })
        assertTrue(plan.utterances.all { utterance -> utterance.request.text.any { it.isLetterOrDigit() } })
    }

    @Test fun blankTextDoesNotStartPlayback() {
        assertTrue(ReadAloudTextRequests.requests("   \n").isEmpty())
    }

    @Test fun aMidChapterOffsetDoesNotSynthesizeSentenceZero() {
        val sentence = "This is one spoken sentence. "
        val text = sentence.repeat(400)
        assertTrue(text.length > 9_000)
        val plan = ReadAloudTextRequests.plan(text)
        val offset = 4_500
        val located = ReadAloudTextRequests.locate(plan, offset)
        val expected = plan.utterances.indexOfLast { it.sourceRange.start <= offset }
        assertEquals(expected, located?.first)
        assertTrue((located?.first ?: 0) > 0)
        val missed = ReadAloudTextRequests.locate(plan, text.length + 500)
        assertTrue((missed?.first ?: 0) > 0)
    }

    @Test fun locateKeepsTheNormalisedMapAndSnapsWhitespace() {
        val text = "Hello world. Next."
        val plan = ReadAloudTextRequests.plan(text)
        assertTrue(plan.utterances.isNotEmpty())
        val hello = ReadAloudTextRequests.locate(plan, 0)
        assertEquals(0, hello?.first)
        assertEquals(0, hello?.second)
        val gap = text.indexOf(' ')
        val snapped = ReadAloudTextRequests.locate(plan, gap)
        assertEquals(0, snapped?.first)
        assertTrue((snapped?.second ?: 0) > 0)
        val back = ReadAloudTextRequests.plainWord(plan, 0, app.ebook.core.model.TextRange(0, 5))
        assertEquals("Hello", text.substring(back!!.start, back.end))
    }

    @Test fun playBlockedReasonIsVisible() {
        assertEquals(
            "Checking the voice notice…",
            ReadAloudDisclosurePreferences.playbackBlockReason(null, app.ebook.tts.ReadAloudVoiceKind.SYSTEM),
        )
        assertEquals(
            "Tap Got it on the narrator notice, then play.",
            ReadAloudDisclosurePreferences.playbackBlockReason(false, app.ebook.tts.ReadAloudVoiceKind.CLONED),
        )
        assertEquals(null, ReadAloudDisclosurePreferences.playbackBlockReason(false, app.ebook.tts.ReadAloudVoiceKind.SYSTEM))
        assertEquals(null, ReadAloudDisclosurePreferences.playbackBlockReason(true, app.ebook.tts.ReadAloudVoiceKind.CLONED))
    }

    @Test fun listenResumesTheSameChapterAndReloadsANewOne() {
        assertEquals(ListenStart.RESUME, ReadAloudStart.choose(sameLiveSession = true, sourceOffset = null))
        assertEquals(ListenStart.SEEK, ReadAloudStart.choose(sameLiveSession = true, sourceOffset = 4))
        assertEquals(ListenStart.RELOAD, ReadAloudStart.choose(sameLiveSession = false, sourceOffset = null))
    }

    @Test fun aTapAtTunnelOnAlicePageZeroIsNotSentenceZero() {
        val pdf = checkNotNull(javaClass.classLoader).getResourceAsStream("alice-ch1-text.pdf")!!.use { it.readBytes() }
        val page = checkNotNull(app.ebook.core.formats.PdfContentText.layout(pdf, 0)).layout.text
        val tunnel = page.indexOf("tunnel")
        assertEquals(1504, tunnel)
        val plan = ReadAloudTextRequests.plan(page)
        val located = checkNotNull(ReadAloudTextRequests.locate(plan, tunnel))
        val sentence = plan.utterances[located.first]
        assertTrue(located.first > 0)
        assertTrue(sentence.request.text.contains("tunnel"), sentence.request.text)
        assertTrue(tunnel in sentence.sourceRange.start until sentence.sourceRange.end)
        assertFalse(PdfPageSpeech.reachedEnd(tunnel, page.length))
        assertTrue(PdfPageSpeech.reachedEnd(page.length - 10, page.length))
    }

    @Test fun playbackSpeedPersists(@TempDir tmp: File) = runBlocking {
        val prefs = ReadAloudDisclosurePreferences(
            PreferenceDataStoreFactory.create(produceFile = { File(tmp, "read.preferences_pb") }),
        )
        assertEquals(1f, prefs.playbackSpeed.first())
        prefs.setPlaybackSpeed(1.5f)
        assertEquals(1.5f, prefs.playbackSpeed.first())
    }
}
