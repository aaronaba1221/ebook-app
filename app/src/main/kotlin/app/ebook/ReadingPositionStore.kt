// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.ebook.core.model.LegacyReadingPosition
import app.ebook.core.model.Locator
import app.ebook.core.model.LocatorMigration
import kotlinx.coroutines.flow.first

/**
 * Durable per-book place. New writes are a Readium-style [Locator] JSON document.
 * A pixel `chapter scrollY …` record is still decoded so an older install can migrate.
 * DataStore writes are atomic, so a process death keeps the last sentence.
 */
class ReadingPositionStore(private val dataStore: DataStore<Preferences>) {
    data class Position(
        val chapter: Int,
        val scrollY: Int,
        val charOffset: Int = 0,
        val sentenceIndex: Int = 0,
        val zoom: Float = 1f,
    )

    suspend fun read(bookId: String): Position? = readLocator(bookId)?.let { LocatorMigration.toLegacy(it).toPosition() }

    suspend fun readLocator(bookId: String): Locator? {
        val raw = storedText(bookId) ?: return null
        return LocatorMigration.parseStored(raw)
    }

    suspend fun write(bookId: String, position: Position) {
        writeLocator(bookId, LocatorMigration.fromLegacy(position.toLegacy()))
    }

    suspend fun writeLocator(bookId: String, locator: Locator) {
        writeStored(bookId, locator.json())
    }

    internal suspend fun storedText(bookId: String): String? = dataStore.data.first()[key(bookId)]

    internal suspend fun writeStored(bookId: String, raw: String) {
        dataStore.edit { prefs -> prefs[key(bookId)] = raw }
    }

    private fun key(bookId: String) = stringPreferencesKey("pos_" + safe(bookId))

    companion object {
        fun encode(position: Position): String = position.toLegacy().encode()

        fun decode(raw: String): Position? = LegacyReadingPosition.decode(raw)?.toPosition()

        private fun safe(bookId: String): String =
            bookId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifBlank { "book" }
    }
}

private fun ReadingPositionStore.Position.toLegacy() = LegacyReadingPosition(
    chapter, scrollY, charOffset, sentenceIndex, zoom,
)

private fun LegacyReadingPosition.toPosition() = ReadingPositionStore.Position(
    chapter, scrollY, charOffset, sentenceIndex, zoom,
)

private val Context.readingPositionDataStore by preferencesDataStore(name = "reading-position")

fun Context.readingPositionStore(): ReadingPositionStore = ReadingPositionStore(readingPositionDataStore)
