// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

/**
 * The pre-locator place written by [app.ebook.ReadingPositionStore]:
 * `chapter scrollY charOffset sentenceIndex zoom`.
 * [scrollY] is a pixel offset. It does not survive a font or width change.
 */
data class LegacyReadingPosition(
    val chapter: Int,
    val scrollY: Int,
    val charOffset: Int = 0,
    val sentenceIndex: Int = 0,
    val zoom: Float = 1f,
) {
    fun encode(): String {
        val zoom = (zoom * 100f).toInt().coerceIn(100, 400)
        return "${chapter.coerceAtLeast(0)} ${scrollY.coerceAtLeast(0)} " +
            "${charOffset.coerceAtLeast(0)} ${sentenceIndex.coerceAtLeast(0)} $zoom"
    }

    companion object {
        fun decode(raw: String): LegacyReadingPosition? {
            val parts = raw.trim().split(' ')
            if (parts.size != 5 && parts.size != 4 && parts.size != 2) return null
            val chapter = parts[0].toIntOrNull() ?: return null
            val scroll = parts.getOrNull(1)?.toIntOrNull() ?: return null
            val charOffset = if (parts.size >= 4) parts[2].toIntOrNull() ?: return null else 0
            val sentence = if (parts.size >= 4) parts[3].toIntOrNull() ?: return null else 0
            val zoom = if (parts.size == 5) (parts[4].toIntOrNull() ?: return null) / 100f else 1f
            return LegacyReadingPosition(chapter, scroll, charOffset, sentence, zoom)
        }
    }
}
