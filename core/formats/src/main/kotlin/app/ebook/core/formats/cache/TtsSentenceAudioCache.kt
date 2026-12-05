// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats.cache

/**
 * PCM for the sentence that is playing and the next sentence only.
 * Anything older, or further ahead, is dropped so a chapter cannot queue its audio.
 */
class TtsSentenceAudioCache {
    private val audio = LinkedHashMap<Int, ByteArray>()

    fun put(index: Int, pcm: ByteArray, current: Int) {
        audio[index] = pcm
        retain(current)
    }

    fun retain(current: Int) {
        val keep = setOf(current, current + 1)
        audio.keys.filter { it !in keep }.toList().forEach { audio.remove(it) }
    }

    fun get(index: Int): ByteArray? = audio[index]

    fun sentences(): Set<Int> = audio.keys.toSet()

    fun bytes(): Int = audio.values.sumOf { it.size }
}
