// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class Sha256PresenceCacheTest {

    @TempDir lateinit var tmp: File

    private fun fileWith(bytes: ByteArray, name: String = "model.ort"): Pair<File, String> {
        val f = File(tmp, name)
        f.writeBytes(bytes)
        return f to CandidateVoiceConfig.sha256(bytes)
    }

    @Test fun secondCallDoesNotRehashWhenSizeAndMtimeUnchanged() {
        val (file, sha) = fileWith(byteArrayOf(1, 2, 3, 4))
        val hashes = AtomicInteger(0)
        val cache = Sha256PresenceCache { f ->
            hashes.incrementAndGet()
            CandidateVoiceConfig.sha256File(f)
        }
        assertTrue(cache.matches(file, sha))
        assertEquals(1, hashes.get())
        assertTrue(cache.matches(file, sha))
        assertTrue(cache.matches(file, sha.uppercase()))
        assertEquals(1, hashes.get())
    }

    @Test fun sourceAssetsDoNotGetASiblingStamp() {
        val assets = File(tmp, "src/main/assets/voice/candidate")
        assets.mkdirs()
        val file = File(assets, "model.ort")
        val bytes = byteArrayOf(1, 2, 3, 4)
        file.writeBytes(bytes)
        val sha = CandidateVoiceConfig.sha256(bytes)
        val hashes = AtomicInteger(0)
        val cache = Sha256PresenceCache { f ->
            hashes.incrementAndGet()
            CandidateVoiceConfig.sha256File(f)
        }
        assertTrue(cache.matches(file, sha))
        assertTrue(cache.matches(file, sha))
        assertEquals(1, hashes.get())
        assertFalse(File(assets, "model.ort.sha256stamp").isFile)
        val second = Sha256PresenceCache { f ->
            hashes.incrementAndGet()
            CandidateVoiceConfig.sha256File(f)
        }
        assertTrue(second.matches(file, sha))
        assertEquals(2, hashes.get())
    }

    @Test fun aNewCacheTrustsTheSizeAndMtimeStamp() {
        val (file, sha) = fileWith(byteArrayOf(1, 2, 3, 4))
        val first = Sha256PresenceCache { f -> CandidateVoiceConfig.sha256File(f) }
        assertTrue(first.matches(file, sha))
        val hashes = AtomicInteger(0)
        val second = Sha256PresenceCache { f ->
            hashes.incrementAndGet()
            CandidateVoiceConfig.sha256File(f)
        }
        assertTrue(second.matches(file, sha))
        assertEquals(0, hashes.get())
    }

    @Test fun sizeChangeRecomputes() {
        val (file, sha) = fileWith(byteArrayOf(1, 2, 3, 4))
        val hashes = AtomicInteger(0)
        val cache = Sha256PresenceCache { f ->
            hashes.incrementAndGet()
            CandidateVoiceConfig.sha256File(f)
        }
        assertTrue(cache.matches(file, sha))
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        assertFalse(cache.matches(file, sha))
        assertEquals(2, hashes.get())
        val newSha = CandidateVoiceConfig.sha256(byteArrayOf(1, 2, 3, 4, 5))
        assertTrue(cache.matches(file, newSha))
        assertEquals(3, hashes.get())
    }

    @Test fun mtimeChangeRecomputes() {
        val (file, sha) = fileWith(byteArrayOf(9, 8, 7))
        val hashes = AtomicInteger(0)
        val cache = Sha256PresenceCache { f ->
            hashes.incrementAndGet()
            CandidateVoiceConfig.sha256File(f)
        }
        assertTrue(cache.matches(file, sha))
        val previous = file.lastModified()
        assertTrue(file.setLastModified(previous + 2_000L), "filesystem must honour setLastModified")
        assertTrue(file.lastModified() != previous)
        assertTrue(cache.matches(file, sha))
        assertEquals(2, hashes.get())
    }

    @Test fun missingFileIsFalseAndIsNotHashed() {
        val hashes = AtomicInteger(0)
        val cache = Sha256PresenceCache { _ ->
            hashes.incrementAndGet()
            "deadbeef"
        }
        val missing = File(tmp, "absent.ort")
        assertFalse(cache.matches(missing, "deadbeef"))
        assertEquals(0, hashes.get())
    }

    @Test fun mismatchIsCachedUntilTheFileChanges() {
        val (file, _) = fileWith(byteArrayOf(1, 2, 3))
        val hashes = AtomicInteger(0)
        val cache = Sha256PresenceCache { f ->
            hashes.incrementAndGet()
            CandidateVoiceConfig.sha256File(f)
        }
        assertFalse(cache.matches(file, "00".repeat(32)))
        assertFalse(cache.matches(file, "00".repeat(32)))
        assertEquals(1, hashes.get())
    }

    @Test fun modelPresentUsesTheSharedCache() {
        val (file, sha) = fileWith(byteArrayOf(4, 5, 6), name = "tiny.ort")
        val hashes = AtomicInteger(0)
        val cache = Sha256PresenceCache { f ->
            hashes.incrementAndGet()
            CandidateVoiceConfig.sha256File(f)
        }
        val config = CandidateVoiceConfig.load(app.ebook.tts.frontend.VoiceTestAssets.candidateDir())
            .copy(modelFile = "tiny.ort", modelSha256 = sha)
        assertTrue(CandidateVoiceConfig.modelPresent(tmp, config, cache))
        assertTrue(CandidateVoiceConfig.modelPresent(tmp, config, cache))
        assertEquals(1, hashes.get())
    }

    @Test fun concurrentCallsAreThreadSafe() {
        val (file, sha) = fileWith(byteArrayOf(7, 7, 7, 7))
        val hashes = AtomicInteger(0)
        val cache = Sha256PresenceCache { f ->
            hashes.incrementAndGet()
            CandidateVoiceConfig.sha256File(f)
        }
        val threads = 16
        val start = CyclicBarrier(threads)
        val done = CountDownLatch(threads)
        val errors = AtomicInteger(0)
        repeat(threads) {
            Thread {
                try {
                    start.await(5, TimeUnit.SECONDS)
                    if (!cache.matches(file, sha)) errors.incrementAndGet()
                } catch (_: Throwable) {
                    errors.incrementAndGet()
                } finally {
                    done.countDown()
                }
            }.start()
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        assertEquals(0, errors.get())
        // A stampede may hash more than once before the first result is stored;
        // after they join, a later call must not hash again.
        val afterBurst = hashes.get()
        assertTrue(afterBurst >= 1)
        assertTrue(cache.matches(file, sha))
        assertEquals(afterBurst, hashes.get())
    }
}
