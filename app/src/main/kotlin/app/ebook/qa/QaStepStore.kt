// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.qa

import java.io.File

/** App-private copy of the loaded step list and the step the chip is showing. */
class QaStepStore(private val dir: File) {
    private val steps = File(dir, "qa-steps.txt")
    private val cursor = File(dir, "qa-cursor.txt")

    data class Saved(val text: String, val cursor: Int)

    fun save(text: String, position: Int) {
        dir.mkdirs()
        val tmp = File(dir, "qa-steps.txt.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(steps)) {
            steps.writeText(text)
            tmp.delete()
        }
        saveCursor(position)
    }

    fun saveCursor(position: Int) {
        dir.mkdirs()
        cursor.writeText(position.coerceAtLeast(0).toString())
    }

    fun load(): Saved? {
        if (!steps.isFile) return null
        val position = cursor.takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() ?: 0
        return Saved(steps.readText(), position.coerceAtLeast(0))
    }
}
