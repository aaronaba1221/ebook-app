// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import android.content.res.AssetManager
import app.ebook.tts.CandidateVoiceConfig
import java.io.File

/** Copies candidate-voice, lexicon and g2p assets into app-private storage (sha256-checked). */
object OwnerVoiceAssets {
    const val INSTALL_DIR = "voice-installed"

    fun installRoot(filesDir: File): File = File(filesDir, INSTALL_DIR)

    fun modelFile(destRoot: File): File = File(destRoot, "candidate/model.ort")

    /** Removes only the on-device `model.ort`. Sidecars stay so a later restore can reload config. */
    fun deleteInstalledModel(destRoot: File): Boolean {
        val model = modelFile(destRoot)
        return !model.exists() || model.delete()
    }

    fun install(assets: AssetManager, destRoot: File, copyModel: Boolean = true) {
        destRoot.mkdirs()
        val candidateDir = File(destRoot, "candidate")
        copyAssetTree(assets, "voice/candidate", candidateDir, skipNames = setOf("model.ort"))
        copyAssetTree(assets, "voice/lexicon", File(destRoot, "lexicon"))
        copyAssetTree(assets, "voice/g2p", File(destRoot, "g2p"))
        if (!copyModel) {
            deleteInstalledModel(destRoot)
            return
        }
        val modelDest = File(candidateDir, "model.ort")
        val config = try {
            CandidateVoiceConfig.load(candidateDir)
        } catch (_: Exception) {
            null
        }
        if (config != null && CandidateVoiceConfig.modelPresent(candidateDir, config)) {
            return
        }
        copyStream(assets, "voice/candidate/model.ort", modelDest)
    }

    private fun copyAssetTree(
        assets: AssetManager,
        assetDir: String,
        destDir: File,
        skipNames: Set<String> = emptySet(),
    ) {
        destDir.mkdirs()
        val names = try {
            assets.list(assetDir).orEmpty()
        } catch (_: Exception) {
            return
        }
        for (name in names) {
            if (name in skipNames) continue
            val assetPath = "$assetDir/$name"
            val out = File(destDir, name)
            val children = try {
                assets.list(assetPath)
            } catch (_: Exception) {
                null
            }
            if (children != null && children.isNotEmpty()) {
                copyAssetTree(assets, assetPath, out)
                continue
            }
            copyStream(assets, assetPath, out, skipIfUnchanged = true)
        }
    }

    private fun copyStream(
        assets: AssetManager,
        assetPath: String,
        dest: File,
        skipIfUnchanged: Boolean = false,
    ) {
        val input = try {
            assets.open(assetPath)
        } catch (_: Exception) {
            return
        }
        if (skipIfUnchanged && copyIsCurrent(dest)) {
            input.close()
            return
        }
        input.use { src ->
            dest.parentFile?.mkdirs()
            dest.outputStream().use { out -> src.copyTo(out) }
        }
        rememberCopy(dest)
    }

    /** True when a previous copy recorded this file's size and mtime. Skips the sha256 pass. */
    internal fun copyIsCurrent(dest: File): Boolean {
        if (!dest.isFile) return false
        val stamp = stampFile(dest)
        if (!stamp.isFile) return false
        val parts = stamp.readText().trim().split(' ')
        if (parts.size != 2) return false
        val size = parts[0].toLongOrNull() ?: return false
        val mtime = parts[1].toLongOrNull() ?: return false
        return dest.length() == size && dest.lastModified() == mtime
    }

    internal fun rememberCopy(dest: File) {
        if (!dest.isFile) return
        stampFile(dest).writeText("${dest.length()} ${dest.lastModified()}")
    }

    private fun stampFile(dest: File): File = File(dest.parentFile, dest.name + ".stamp")
}
