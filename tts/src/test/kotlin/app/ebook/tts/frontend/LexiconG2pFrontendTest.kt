// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

import app.ebook.tts.CandidateVoiceConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LexiconG2pFrontendTest {
    @Test fun fixtureLexiconLooksUpAndMergesClusters() {
        val lex = TxtLexicon.load(
            listOf(
                "hello || h ə l ˈ oʊ",
                "world || w ˈ ɜː l d",
            ),
        )
        val clusters = ClusterMap.defaultPiper()
        val known = ('a'..'z').map { it.code }.toSet() +
            setOf('ə'.code, 'ˈ'.code, 'ɜ'.code, 'ː'.code, 0xE004, ' '.code)
        val fe = LexiconG2pFrontend(lex, g2p = null, clusters, known)
        val phones = fe.phonemize("Hello world.")
        assertEquals(1, phones.size)
        val s = LexiconG2pFrontend.codepointsToString(phones[0])
        // oʊ merged to U+E004
        assertTrue(0xE004 in phones[0].toList())
        assertTrue('h'.code in phones[0].toList())
        assertTrue(s.contains("hello") || phones[0].isNotEmpty())
        assertEquals(2, fe.lexiconHits)
    }

    @Test fun oovFallsBackToG2pEn() {
        val config = CandidateVoiceConfig.load(VoiceTestAssets.candidateDir())
        val lex = TxtLexicon.load(listOf("the || ð ə"))
        val g2p = G2pEn(VoiceTestAssets.g2pFile(), config.clusters)
        val fe = LexiconG2pFrontend(lex, g2p, config.clusters, config.tokenCodepoints)
        val out = fe.phonemize("the activationist")
        assertEquals(1, out.size)
        assertTrue(out[0].isNotEmpty())
        assertEquals(1, fe.lexiconHits)
        assertEquals(1, fe.g2pCalls)
    }

    @Test fun realLexiconLoadsAndHitsCommonWords() {
        val config = CandidateVoiceConfig.load(VoiceTestAssets.candidateDir())
        val lex = TxtLexicon.load(VoiceTestAssets.lexiconFile().inputStream())
        assertTrue(lex.size > 100_000)
        val fe = LexiconG2pFrontend(lex, g2p = null, config.clusters, config.tokenCodepoints)
        val out = fe.phonemize("The book is on the table.")
        assertEquals(1, out.size)
        assertTrue(out[0].isNotEmpty())
        assertTrue(fe.lexiconHits >= 5)
        assertEquals(0, fe.g2pCalls)
    }
}
