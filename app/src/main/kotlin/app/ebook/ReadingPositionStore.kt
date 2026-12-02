// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

/**
 * Durable per-book place: chapter, character offset, sentence index, and scroll.
 * DataStore writes are atomic, so a process death keeps the last sentence.
 */
class ReadingPositionStore(private val dataStore: DataStore<Preferences>) {
    data class Position(
        val chapter: Int,
        val scrollY: Int,
        val charOffset: Int = 0,
        val sentenceIndex: Int = 0,
    )

    suspend fun read(bookId: String): Position? {
        val raw = dataStore.data.first()[key(bookId)] ?: return null
        return decode(raw)
    }

    suspend fun write(bookId: String, position: Position) {
        val encoded = encode(position)
        dataStore.edit { prefs -> prefs[key(bookId)] = encoded }
    }

    private fun key(bookId: String) = stringPreferencesKey("pos_" + safe(bookId))

    companion object {
        fun encode(position: Position): String =
            "${position.chapter.coerceAtLeast(0)} ${position.scrollY.coerceAtLeast(0)} " +
                "${position.charOffset.coerceAtLeast(0)} ${position.sentenceIndex.coerceAtLeast(0)}"

        fun decode(raw: String): Position? {
            val parts = raw.trim().split(' ')
            if (parts.size != 4 && parts.size != 2) return null
            val chapter = parts[0].toIntOrNull() ?: return null
            val scroll = parts.getOrNull(1)?.toIntOrNull() ?: return null
            val charOffset = if (parts.size == 4) parts[2].toIntOrNull() ?: return null else 0
            val sentence = if (parts.size == 4) parts[3].toIntOrNull() ?: return null else 0
            return Position(chapter, scroll, charOffset, sentence)
        }

        private fun safe(bookId: String): String =
            bookId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifBlank { "book" }
    }
}

private val Context.readingPositionDataStore by preferencesDataStore(name = "reading-position")

fun Context.readingPositionStore(): ReadingPositionStore = ReadingPositionStore(readingPositionDataStore)
