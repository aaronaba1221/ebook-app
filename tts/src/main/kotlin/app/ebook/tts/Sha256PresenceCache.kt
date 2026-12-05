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
 *
 * The on-disk stamp sits beside the model in app-private storage. It is not
 * written under `src/main/assets`, which is an allow-listed voice directory:
 * a unit test that checks the fetched model must not leave a sidecar there.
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
        val stamped = readStamp(file, size, lastModified, want)
        if (stamped != null) {
            synchronized(lock) {
                entries[path] = Entry(path, size, lastModified, want, stamped)
            }
            return stamped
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
            writeStamp(file, sizeAfter, mtimeAfter, want, ok)
            return ok
        }
        // The file changed while we were hashing; do not cache a stale key.
        return hasher(file).lowercase() == want
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    private fun stampFile(file: File): File? {
        val parent = file.parentFile ?: return null
        val path = file.absolutePath.replace('\\', '/')
        if (path.contains("/src/main/assets/")) return null
        return File(parent, file.name + ".sha256stamp")
    }

    /** Size + mtime + expected digest, so the next process can skip the 64 MiB hash. */
    private fun readStamp(file: File, size: Long, mtime: Long, expectedSha: String): Boolean? {
        val stamp = stampFile(file) ?: return null
        if (!stamp.isFile) return null
        val parts = stamp.readText().trim().split(' ')
        if (parts.size != 4) return null
        val stampedSize = parts[0].toLongOrNull() ?: return null
        val stampedMtime = parts[1].toLongOrNull() ?: return null
        if (stampedSize != size || stampedMtime != mtime || parts[2] != expectedSha) return null
        return parts[3] == "1"
    }

    private fun writeStamp(file: File, size: Long, mtime: Long, expectedSha: String, matches: Boolean) {
        val stamp = stampFile(file) ?: return
        runCatching {
            stamp.writeText("$size $mtime $expectedSha ${if (matches) 1 else 0}")
        }
    }
}
