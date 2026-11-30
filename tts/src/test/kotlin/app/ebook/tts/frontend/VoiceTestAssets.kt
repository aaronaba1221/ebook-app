// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

import app.ebook.tts.CandidateVoiceConfig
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

    /** Sidecars only: no model.ort, so [CandidateVoiceConfig.modelPresent] is false. */
    fun isolatedCandidateWithoutModel(dest: File): File {
        dest.mkdirs()
        for (name in listOf("manifest.json", "tokens.txt", "clusters.json")) {
            File(candidateDir(), name).copyTo(File(dest, name), overwrite = true)
        }
        File(dest, "model.ort").delete()
        return dest
    }

    /**
     * Sidecars plus a tiny placeholder model.ort whose sha256 is written into
     * manifest.json, so [CandidateVoiceConfig.modelPresent] is true without the
     * 64 MiB fetched weights.
     */
    fun isolatedCandidateWithModel(
        dest: File,
        modelBytes: ByteArray = byteArrayOf(0x01, 0x02, 0x03, 0x04),
    ): File {
        isolatedCandidateWithoutModel(dest)
        File(dest, "model.ort").writeBytes(modelBytes)
        val sha = CandidateVoiceConfig.sha256(modelBytes)
        val manifest = File(dest, "manifest.json")
        val updated = Regex("\"model_sha256\"\\s*:\\s*\"[0-9a-fA-F]+\"")
            .replace(manifest.readText(Charsets.UTF_8), "\"model_sha256\": \"$sha\"")
        require(updated.contains(sha)) { "failed to pin model_sha256 in $manifest" }
        manifest.writeText(updated, Charsets.UTF_8)
        return dest
    }
}
