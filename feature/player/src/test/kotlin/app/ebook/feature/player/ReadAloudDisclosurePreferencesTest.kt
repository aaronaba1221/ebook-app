// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.ebook.tts.ReadAloudVoiceKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ReadAloudDisclosurePreferencesTest {

    @TempDir lateinit var tmp: File

    @Test fun shouldShowExplainerOnlyForUndismissedClonedVoice() {
        assertTrue(
            ReadAloudDisclosurePreferences.shouldShowExplainer(
                explainerDismissed = false,
                voiceKind = ReadAloudVoiceKind.CLONED,
            ),
        )
        assertFalse(
            ReadAloudDisclosurePreferences.shouldShowExplainer(
                explainerDismissed = true,
                voiceKind = ReadAloudVoiceKind.CLONED,
            ),
        )
        assertFalse(
            ReadAloudDisclosurePreferences.shouldShowExplainer(
                explainerDismissed = false,
                voiceKind = ReadAloudVoiceKind.KOKORO,
            ),
        )
        assertFalse(
            ReadAloudDisclosurePreferences.shouldShowExplainer(
                explainerDismissed = false,
                voiceKind = ReadAloudVoiceKind.SYSTEM,
            ),
        )
    }

    @Test fun firstOpenUsesTheSameFlagAndDoesNotDependOnVoiceKind() {
        assertTrue(
            ReadAloudDisclosurePreferences.shouldShowOnFirstOpen(
                explainerDismissed = false,
                atStartDestination = true,
            ),
        )
        assertFalse(
            ReadAloudDisclosurePreferences.shouldShowOnFirstOpen(
                explainerDismissed = true,
                atStartDestination = true,
            ),
        )
        assertFalse(
            ReadAloudDisclosurePreferences.shouldShowOnFirstOpen(
                explainerDismissed = false,
                atStartDestination = false,
            ),
        )
        // Dismissing from either host clears the only flag, so the other host stays hidden.
        assertFalse(
            ReadAloudDisclosurePreferences.shouldShowExplainer(
                explainerDismissed = true,
                voiceKind = ReadAloudVoiceKind.CLONED,
            ),
        )
        assertFalse(
            ReadAloudDisclosurePreferences.shouldShowOnFirstOpen(
                explainerDismissed = true,
                atStartDestination = true,
            ),
        )
    }

    @Test fun gotItPersistsTheDataStoreFlag() = runBlocking {
        val store = PreferenceDataStoreFactory.create(
            produceFile = { File(tmp, "disclosure.preferences_pb") },
        )
        val prefs = ReadAloudDisclosurePreferences(store)
        assertFalse(prefs.explainerDismissed.first())
        prefs.markExplainerGotIt()
        assertTrue(prefs.explainerDismissed.first())
    }

    @Test fun continueWhileTurningDefaultsOffAndPersists() = runBlocking {
        val store = PreferenceDataStoreFactory.create(
            produceFile = { File(tmp, "turning.preferences_pb") },
        )
        val prefs = ReadAloudDisclosurePreferences(store)
        assertFalse(prefs.continueWhileTurning.first())
        prefs.setContinueWhileTurning(true)
        assertTrue(prefs.continueWhileTurning.first())
        prefs.setContinueWhileTurning(false)
        assertFalse(prefs.continueWhileTurning.first())
    }

    @Test fun previousReaderDefaultsOffAndPersists() = runBlocking {
        val store = PreferenceDataStoreFactory.create(
            produceFile = { File(tmp, "readium.preferences_pb") },
        )
        val prefs = ReadAloudDisclosurePreferences(store)
        assertFalse(prefs.usePreviousReader.first())
        prefs.setUsePreviousReader(true)
        assertTrue(prefs.usePreviousReader.first())
    }
}
