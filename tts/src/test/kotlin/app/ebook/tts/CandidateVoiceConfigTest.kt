// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.tts.frontend.VoiceTestAssets
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class CandidateVoiceConfigTest {
    @Test fun loadsPinnedManifestTokensAndClusters() {
        val dir = VoiceTestAssets.candidateDir()
        val config = CandidateVoiceConfig.load(dir)
        assertEquals("owner-voice-candidate", config.id)
        assertEquals("candidate", config.status)
        assertEquals("Narrator (AI cloned voice)", config.displayName)
        assertTrue(config.isCandidate)
        assertFalse(config.qualityClaims)
        assertEquals("en_US-hifi_tts_92-medium", config.base)
        assertEquals("run-5090", config.run)
        assertEquals(22_050, config.sampleRateHz)
        assertEquals(1.08f, config.lengthScale)
        assertEquals(0.5f, config.noiseScale, 1e-6f)
        assertEquals(0.333f, config.noiseW, 1e-6f)
        assertEquals("lexicon+g2p_en", config.frontend)
        assertEquals("model.ort", config.modelFile)
        assertEquals("5f4a5825087ca17dd2277c7be01ee78fa14d4da10f68300f56505da0efb88948", config.modelSha256)
        // Five Piper diphthong clusters, including aɪ → U+E000
        assertEquals(5, config.clusters.pairs.size)
        assertTrue(config.clusters.pairs.any { it.first == 'a'.code && it.second == 'ɪ'.code && it.third == 0xE000 })
        assertTrue(0xE000 in config.tokenCodepoints)
        assertTrue(0xE004 in config.tokenCodepoints)
        assertTrue('ə'.code in config.tokenCodepoints)
        assertEquals(166, config.tokenCodepoints.size)
        // model.ort is optional at test time
        val model = File(dir, "model.ort")
        if (model.isFile) {
            assertTrue(CandidateVoiceConfig.modelPresent(dir, config))
        } else {
            assertFalse(CandidateVoiceConfig.modelPresent(dir, config))
        }
    }

    @Test fun defaultPiperClustersMatchTheCommittedFile() {
        val config = CandidateVoiceConfig.load(VoiceTestAssets.candidateDir())
        val defaults = app.ebook.tts.frontend.ClusterMap.defaultPiper().pairs.toSet()
        assertEquals(defaults, config.clusters.pairs.toSet())
    }
}
