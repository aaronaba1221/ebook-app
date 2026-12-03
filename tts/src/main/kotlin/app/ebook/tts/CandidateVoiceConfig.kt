// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.tts.frontend.ClusterMap
import app.ebook.tts.frontend.JsonFields
import app.ebook.tts.frontend.readTokenCodepoints
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Pinned config for the candidate owner voice (run-5090). Labelled candidate/beta;
 * [qualityClaims] is always false for this export. No UTMOS/WER/similarity figures
 * are carried here.
 */
data class CandidateVoiceConfig(
    val id: String,
    val label: String,
    val displayName: String,
    val status: String,
    val qualityClaims: Boolean,
    val base: String,
    val run: String,
    val sampleRateHz: Int,
    val lengthScale: Float,
    val noiseScale: Float,
    val noiseW: Float,
    val espeakVoice: String,
    val frontend: String,
    val modelFile: String,
    val modelSha256: String,
    val tokensFile: String,
    val tokensSha256: String,
    val clustersFile: String,
    val clustersSha256: String,
    val clusters: ClusterMap,
    val tokenCodepoints: Set<Int>,
) {
    val isCandidate: Boolean get() = status == "candidate" || label == "candidate"

    companion object {
        const val ASSET_DIR = "voice/candidate"
        const val MANIFEST_FILE = "manifest.json"
        const val DEFAULT_LENGTH_SCALE = 1.08f
        const val DEFAULT_NOISE_SCALE = 0.5f
        const val DEFAULT_NOISE_W = 0.333f

        fun load(dir: File): CandidateVoiceConfig {
            val manifest = File(dir, MANIFEST_FILE)
            require(manifest.isFile) { "missing $MANIFEST_FILE in ${dir.path}" }
            return load(
                manifest.readText(Charsets.UTF_8),
                { name -> File(dir, name).readBytes() },
            )
        }

        fun load(
            manifestText: String,
            readBytes: (String) -> ByteArray,
        ): CandidateVoiceConfig {
            val modelFile = JsonFields.requireString(manifestText, "model_file")
            val tokensFile = JsonFields.requireString(manifestText, "tokens_file")
            val clustersFile = JsonFields.requireString(manifestText, "clusters_file")
            val tokensSha = JsonFields.requireString(manifestText, "tokens_sha256")
            val clustersSha = JsonFields.requireString(manifestText, "clusters_sha256")
            val tokensBytes = readBytes(tokensFile)
            val clustersBytes = readBytes(clustersFile)
            require(sha256(tokensBytes) == tokensSha) {
                "tokens.txt sha256 mismatch: ${sha256(tokensBytes)} != $tokensSha"
            }
            require(sha256(clustersBytes) == clustersSha) {
                "clusters.json sha256 mismatch"
            }
            val tokensText = tokensBytes.toString(Charsets.UTF_8)
            val clustersText = clustersBytes.toString(Charsets.UTF_8)
            return CandidateVoiceConfig(
                id = JsonFields.requireString(manifestText, "id"),
                label = JsonFields.string(manifestText, "label") ?: "candidate",
                displayName = JsonFields.string(manifestText, "display_name") ?: "Narrator (AI cloned voice)",
                status = JsonFields.string(manifestText, "status") ?: "candidate",
                qualityClaims = JsonFields.boolean(manifestText, "quality_claims") ?: false,
                base = JsonFields.requireString(manifestText, "base"),
                run = JsonFields.string(manifestText, "run") ?: "",
                sampleRateHz = JsonFields.int(manifestText, "sample_rate_hz") ?: 22_050,
                lengthScale = (JsonFields.double(manifestText, "length_scale") ?: DEFAULT_LENGTH_SCALE.toDouble()).toFloat(),
                noiseScale = (JsonFields.double(manifestText, "noise_scale") ?: DEFAULT_NOISE_SCALE.toDouble()).toFloat(),
                noiseW = (JsonFields.double(manifestText, "noise_w") ?: DEFAULT_NOISE_W.toDouble()).toFloat(),
                espeakVoice = JsonFields.string(manifestText, "espeak_voice") ?: "en-us",
                frontend = JsonFields.string(manifestText, "frontend") ?: "lexicon+g2p_en",
                modelFile = modelFile,
                modelSha256 = JsonFields.requireString(manifestText, "model_sha256"),
                tokensFile = tokensFile,
                tokensSha256 = tokensSha,
                clustersFile = clustersFile,
                clustersSha256 = clustersSha,
                clusters = ClusterMap.fromJson(clustersText),
                tokenCodepoints = readTokenCodepoints(tokensText.lineSequence().toList()),
            )
        }

        internal val modelPresenceCache = Sha256PresenceCache()

        fun modelPresent(
            dir: File,
            config: CandidateVoiceConfig,
            cache: Sha256PresenceCache = modelPresenceCache,
        ): Boolean {
            return cache.matches(File(dir, config.modelFile), config.modelSha256)
        }

        fun sha256(bytes: ByteArray): String {
            val d = MessageDigest.getInstance("SHA-256").digest(bytes)
            return d.joinToString("") { b -> "%02x".format(b) }
        }

        fun sha256File(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                }
            }
            return digest.digest().joinToString("") { b -> "%02x".format(b) }
        }

        fun openAsset(name: String): InputStream? {
            val path = if (name.startsWith("/")) name.drop(1) else name
            return CandidateVoiceConfig::class.java.classLoader?.getResourceAsStream(path)
                ?: CandidateVoiceConfig::class.java.classLoader?.getResourceAsStream("voice/candidate/$path")
        }
    }
}
