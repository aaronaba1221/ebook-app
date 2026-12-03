// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/**
 * Groups narration text for one spine item without holding the rest of that item.
 * A new href closes the open piece. The same href also closes once [maxChars] is reached,
 * so a huge chapter is spoken in bounded pieces that share its id.
 */
internal class NarrationBuffer(private val maxChars: Int = MAX_CHARS) {
    private var href: String? = null
    private val pieces = ArrayList<String>()
    private var chars = 0

    /** How many characters of [id] fit in the open piece. Zero means [finish] must run first. */
    fun roomFor(id: String): Int {
        if (maxChars <= 0) return 0
        if (href == null) return maxChars
        if (href != id) return 0
        return (maxChars - chars).coerceAtLeast(0)
    }

    fun append(id: String, text: String) {
        if (text.isEmpty()) return
        if (href == null) href = id
        pieces += text
        chars += text.length
    }

    fun finish(): Pair<String, List<String>>? {
        val id = href ?: return null
        if (pieces.isEmpty()) {
            href = null
            chars = 0
            return null
        }
        val copy = pieces.toList()
        pieces.clear()
        chars = 0
        href = null
        return id to copy
    }

    companion object {
        const val MAX_CHARS = 80_000
    }
}

/** Splits [segments] of (href, text) into chapters that each stay within [maxChars]. */
internal fun chunkNarration(
    segments: List<Pair<String, String>>,
    maxChars: Int = NarrationBuffer.MAX_CHARS,
): List<NarrationChapter> {
    val buffer = NarrationBuffer(maxChars)
    val out = ArrayList<NarrationChapter>()
    fun close() {
        val closed = buffer.finish() ?: return
        out += NarrationChapter(closed.first, closed.second.joinToString(""))
    }
    for ((id, text) in segments) {
        var rest = text
        while (rest.isNotEmpty()) {
            val room = buffer.roomFor(id)
            if (room == 0) {
                close()
                continue
            }
            val count = minOf(rest.length, room)
            buffer.append(id, rest.substring(0, count))
            rest = rest.substring(count)
        }
    }
    close()
    return out
}
