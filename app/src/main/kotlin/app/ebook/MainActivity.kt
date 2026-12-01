// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.ebook.core.formats.LoadedReading
import app.ebook.feature.library.LibraryScreen
import app.ebook.importing.DeviceBookImporter
import app.ebook.importing.ImportDocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.ebook.feature.player.PlayerScreen
import app.ebook.feature.player.ReadAloudDisclosurePreferences
import app.ebook.feature.player.ReadAloudExplainerHost
import app.ebook.feature.player.ReadAloudSettingsScreen
import app.ebook.feature.reader.ReaderScreen
import app.ebook.notices.NoticesScreen
import app.ebook.settings.DisplayScreen
import app.ebook.settings.SettingsScreen
import app.ebook.settings.ThemeScreen
import app.ebook.ui.theme.EbookTheme
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.LibraryArtHeader
import app.ebook.ui.theme.MotionPolicy
import app.ebook.ui.theme.ThemeFlags
import app.ebook.ui.theme.ThemeRepository
import app.ebook.ui.theme.ThemeSettings
import app.ebook.ui.theme.themePreferences
import kotlinx.coroutines.launch

/**
 * Single activity. Navigation is a plain back-stack of route strings until navigation-compose
 * is added. The launcher start destination is [Routes.LIBRARY].
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = ThemeRepository(this)
        val themePrefs = themePreferences()
        setContent {
            val themes = remember { repo.all() }
            val artNeutral = remember { repo.artNeutralTable() }
            val settings by themePrefs.settings.collectAsState(initial = ThemeSettings())
            val scope = rememberCoroutineScope()
            val context = LocalContext.current
            val importer = remember { DeviceBookImporter(context) }
            var books by remember { mutableStateOf(importer.books()) }
            var importMessage by rememberSaveable { mutableStateOf<String?>(null) }
            var openBookId by rememberSaveable { mutableStateOf<String?>(null) }
            val openBook = books.firstOrNull { it.id == openBookId }
            var reading by remember(openBookId) { mutableStateOf<LoadedReading?>(null) }
            LaunchedEffect(openBook?.readingCopyPath) {
                reading = withContext(Dispatchers.IO) { openBook?.let { importer.load(it) } }
            }
            val importLauncher = rememberLauncherForActivityResult(ImportDocumentsContract()) { uris ->
                if (uris.isEmpty()) return@rememberLauncherForActivityResult
                scope.launch {
                    importMessage = "Importing…"
                    val error = importer.importAll(uris)
                    books = importer.books()
                    importMessage = error
                    reading = books.firstOrNull { it.id == openBookId }?.let { importer.load(it) }
                }
            }
            val themeId = settings.resolvedArtThemeId()
            var highlight by remember { mutableStateOf(HighlightSettings()) }
            var stack by rememberSaveable { mutableStateOf(listOf(Routes.LIBRARY)) }
            fun go(r: String) { stack = stack + r }
            fun back() { if (stack.size > 1) stack = stack.dropLast(1) }
            BackHandler(enabled = stack.size > 1) { back() }
            val systemDark = isSystemInDarkTheme()
            val dark = settings.appearance.isDark(systemDark)
            var motionScale by remember {
                mutableFloatStateOf(MotionPolicy.animatorDurationScale(contentResolver))
            }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                motionScale = MotionPolicy.animatorDurationScale(contentResolver)
            }
            Crossfade(
                targetState = themeId to dark,
                animationSpec = tween(MotionPolicy.transitionDurationMs(motionScale)),
                label = "theme",
            ) { (fadeThemeId, fadeDark) ->
                EbookTheme(
                    spec = themes.firstOrNull { it.id == fadeThemeId },
                    dark = fadeDark,
                    artNeutralTable = artNeutral,
                ) {
                    Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                        when (stack.last()) {
                            Routes.LIBRARY -> LibraryScreen(
                                books,
                                onImport = { importLauncher.launch(true) },
                                onOpenBook = { book ->
                                    openBookId = book.id
                                    go(Routes.READER)
                                },
                                onOpenSettings = { go(Routes.SETTINGS) },
                                statusMessage = importMessage,
                                artHeader = {
                                    LibraryArtHeader(
                                        slug = fadeThemeId,
                                        animatedOptIn = settings.animatedLibraryHeader,
                                        libraryIsPopulated = true,
                                        animatorDurationScale = motionScale,
                                    )
                                },
                            )
                            Routes.READER -> ReaderScreen(
                                openBook,
                                onListen = { go(Routes.PLAYER) },
                                onBack = ::back,
                                reading = reading,
                            )
                            Routes.PLAYER -> PlayerScreen(
                                null,
                                onBack = ::back,
                                bookText = reading?.speakableText,
                                bookTitle = reading?.title ?: openBook?.title,
                            )
                            Routes.SETTINGS -> SettingsScreen(
                                onDisplay = { go(Routes.DISPLAY) },
                                onReadAloud = { go(Routes.SETTINGS_READ_ALOUD) },
                                onNotices = { go(Routes.NOTICES) },
                                onBack = ::back,
                            )
                            Routes.DISPLAY -> DisplayScreen(
                                highlight,
                                onHighlightChange = { highlight = it },
                                animatedLibraryHeader = settings.animatedLibraryHeader,
                                onAnimatedLibraryHeaderChange = { enabled ->
                                    scope.launch { themePrefs.setAnimatedLibraryHeader(enabled) }
                                },
                                onTheme = { go(Routes.THEME) },
                                onBack = ::back,
                            )
                            Routes.THEME -> ThemeScreen(
                                themes,
                                themeId,
                                ThemeFlags.artThemesDefault,
                                appearance = settings.appearance,
                                onSelect = { id -> scope.launch { themePrefs.setArtTheme(id) } },
                                onAppearance = { mode -> scope.launch { themePrefs.setAppearance(mode) } },
                                onBack = ::back,
                            )
                            Routes.SETTINGS_READ_ALOUD -> ReadAloudSettingsScreen(onBack = ::back)
                            Routes.NOTICES -> NoticesScreen(onBack = ::back)
                        }
                        // Same sheet and DataStore flag as the player. First install opens
                        // on the library, before another app can be the first thing to speak
                        // with the system engine. Got it on either host hides both.
                        ReadAloudExplainerHost { dismissed ->
                            ReadAloudDisclosurePreferences.shouldShowOnFirstOpen(
                                explainerDismissed = dismissed,
                                atStartDestination = stack.last() == Routes.LIBRARY,
                            )
                        }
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
