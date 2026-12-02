// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import java.io.File

/** Chapter and scroll for one book. Survives leaving the reader and a theme reload. */
class ReadingPositionStore(private val root: File) {
    data class Position(val chapter: Int, val scrollY: Int)

    fun read(bookId: String): Position? {
        val file = file(bookId)
        if (!file.isFile) return null
        val parts = file.readText().trim().split(' ')
        if (parts.size != 2) return null
        val chapter = parts[0].toIntOrNull() ?: return null
        val scroll = parts[1].toIntOrNull() ?: return null
        return Position(chapter.coerceAtLeast(0), scroll.coerceAtLeast(0))
    }

    fun write(bookId: String, position: Position) {
        root.mkdirs()
        file(bookId).writeText("${position.chapter.coerceAtLeast(0)} ${position.scrollY.coerceAtLeast(0)}")
    }

    private fun file(bookId: String): File {
        val safe = bookId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifBlank { "book" }
        return File(root, safe)
    }
}
