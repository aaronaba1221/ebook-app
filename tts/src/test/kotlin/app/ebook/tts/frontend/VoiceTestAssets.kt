// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

import java.io.File

object VoiceTestAssets {
    fun moduleRoot(): File {
        val cwd = File(".").canonicalFile
        val candidates = listOf(
            cwd,
            cwd.resolve("tts"),
            cwd.parentFile,
        )
        return candidates.firstOrNull { File(it, "src/main/assets/voice/candidate/manifest.json").isFile }
            ?: error("cannot find tts/src/main/assets/voice/candidate from $cwd")
    }

    fun candidateDir(): File = File(moduleRoot(), "src/main/assets/voice/candidate")
    fun lexiconFile(): File = File(moduleRoot(), "src/main/assets/voice/lexicon/lexicon.txt")
    fun g2pFile(): File = File(moduleRoot(), "src/main/assets/voice/g2p/checkpoint20.npz")
}
