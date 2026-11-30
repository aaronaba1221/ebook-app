// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.ebook.feature.player.ReadAloudSettingsScreen
import app.ebook.ui.theme.EbookTheme
import app.ebook.ui.theme.ThemeRepository
import app.ebook.ui.theme.ThemeSettings
import app.ebook.ui.theme.themePreferences

/**
 * Settings activity advertised by the system TTS engine metadata. Opens the same
 * Read aloud screen used in-app, so the user can turn the bundled voice off or
 * delete it. Both flavours share this activity.
 */
class TtsEngineSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = ThemeRepository(this)
        val themePrefs = themePreferences()
        setContent {
            val themes = remember { repo.all() }
            val artNeutral = remember { repo.artNeutralTable() }
            val settings by themePrefs.settings.collectAsState(initial = ThemeSettings())
            val themeId = settings.resolvedArtThemeId()
            val dark = settings.appearance.isDark(isSystemInDarkTheme())
            EbookTheme(
                spec = themes.firstOrNull { it.id == themeId },
                dark = dark,
                artNeutralTable = artNeutral,
            ) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ReadAloudSettingsScreen(onBack = { finish() })
                }
            }
        }
    }
}
