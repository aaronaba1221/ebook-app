// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import java.io.File

/**
 * Caches a "file matches this sha256" result, keyed on path, size and
 * lastModified, so [CandidateVoiceConfig.modelPresent] does not re-hash the
 * 64 MiB model.ort on every [app.ebook.tts.engines.OwnerVoiceEngine.isAvailable]
 * or speak() call. A size or mtime change (or a different expected digest)
 * recomputes. Missing files are not hashed. Thread-safe.
 */
class Sha256PresenceCache(
    private val hasher: (File) -> String = { CandidateVoiceConfig.sha256File(it) },
) {
    private data class Entry(
        val path: String,
        val size: Long,
        val lastModified: Long,
        val expectedSha: String,
        val matches: Boolean,
    )

    private val lock = Any()
    private val entries = mutableMapOf<String, Entry>()

    fun matches(file: File, expectedSha: String): Boolean {
        if (!file.isFile) {
            synchronized(lock) { entries.remove(file.absolutePath) }
            return false
        }
        val path = file.absolutePath
        val size = file.length()
        val lastModified = file.lastModified()
        val want = expectedSha.lowercase()
        synchronized(lock) {
            val hit = entries[path]
            if (
                hit != null &&
                hit.path == path &&
                hit.size == size &&
                hit.lastModified == lastModified &&
                hit.expectedSha == want
            ) {
                return hit.matches
            }
        }
        val digest = hasher(file).lowercase()
        val ok = digest == want
        if (!file.isFile) {
            synchronized(lock) { entries.remove(path) }
            return false
        }
        val sizeAfter = file.length()
        val mtimeAfter = file.lastModified()
        if (sizeAfter == size && mtimeAfter == lastModified) {
            synchronized(lock) {
                entries[path] = Entry(path, sizeAfter, mtimeAfter, want, ok)
            }
            return ok
        }
        // The file changed while we were hashing; do not cache a stale key.
        return hasher(file).lowercase() == want
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }
}
