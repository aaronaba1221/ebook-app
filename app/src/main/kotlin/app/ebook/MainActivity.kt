// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.ebook.feature.library.LibraryScreen
import app.ebook.feature.player.PlayerScreen
import app.ebook.feature.player.ReadAloudSettingsScreen
import app.ebook.feature.reader.ReaderScreen
import app.ebook.notices.NoticesScreen
import app.ebook.settings.DisplayScreen
import app.ebook.settings.SettingsScreen
import app.ebook.settings.ThemeScreen
import app.ebook.ui.theme.ArtThemes
import app.ebook.ui.theme.EbookTheme
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.ThemeFlags
import app.ebook.ui.theme.ThemeRepository

/** Single activity. Navigation is a plain back-stack of route strings until navigation-compose is added. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = ThemeRepository(this)
        setContent {
            val themes = remember { repo.all() }
            // TODO(DataStore): persist the selected theme and the art flag override.
            var themeId by rememberSaveable { mutableStateOf(ArtThemes.DEFAULT_SLUG) }
            var highlight by remember { mutableStateOf(HighlightSettings()) }
            var stack by rememberSaveable { mutableStateOf(listOf(Routes.LIBRARY)) }
            fun go(r: String) { stack = stack + r }
            fun back() { if (stack.size > 1) stack = stack.dropLast(1) }
            BackHandler(enabled = stack.size > 1) { back() }
            EbookTheme(spec = themes.firstOrNull { it.id == themeId }) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    when (stack.last()) {
                        Routes.LIBRARY -> LibraryScreen(emptyList(), onImport = {}, onOpenBook = { go(Routes.READER) }, onOpenSettings = { go(Routes.SETTINGS) })
                        Routes.READER -> ReaderScreen(null, onListen = { go(Routes.PLAYER) }, onBack = ::back)
                        Routes.PLAYER -> PlayerScreen(null, onBack = ::back)
                        Routes.SETTINGS -> SettingsScreen(onDisplay = { go(Routes.DISPLAY) }, onReadAloud = { go(Routes.SETTINGS_READ_ALOUD) }, onNotices = { go(Routes.NOTICES) }, onBack = ::back)
                        Routes.DISPLAY -> DisplayScreen(highlight, onHighlightChange = { highlight = it }, onTheme = { go(Routes.THEME) }, onBack = ::back)
                        Routes.THEME -> ThemeScreen(themes, themeId, ThemeFlags.artThemesDefault, onSelect = { themeId = it }, onBack = ::back)
                        Routes.SETTINGS_READ_ALOUD -> ReadAloudSettingsScreen(onBack = ::back)
                        Routes.NOTICES -> NoticesScreen(onBack = ::back)
                    }
                }
            }
        }
    }
}

object Routes {
    const val LIBRARY = "library"
    const val READER = "reader"
    const val PLAYER = "player"
    const val SETTINGS = "settings"
    const val DISPLAY = "settings/display"
    const val THEME = "settings/display/theme"
    const val NOTICES = "settings/notices"
    const val SETTINGS_READ_ALOUD = "settings/read-aloud"
}
