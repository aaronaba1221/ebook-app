// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Settings > Display > Theme: Light / Dark / Auto. Separate from the art theme (PICKER_SPEC §1). */
enum class AppearanceMode {
    LIGHT,
    DARK,
    SYSTEM,
    ;

    fun isDark(systemInDarkTheme: Boolean): Boolean = when (this) {
        LIGHT -> false
        DARK -> true
        SYSTEM -> systemInDarkTheme
    }

    companion object {
        fun fromStored(value: String?): AppearanceMode =
            entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

data class ThemeSettings(
    val artThemeId: String = ArtThemes.DEFAULT_SLUG,
    val appearance: AppearanceMode = AppearanceMode.SYSTEM,
    val animatedLibraryHeader: Boolean = false,
    val readerBackgroundStrength: Int = ReaderBackgroundMath.DEFAULT_STRENGTH,
    val highlightStyle: HighlightStyle = HighlightStyle.PILL,
    val tintCurrentSentence: Boolean = false,
    val highlightLine: Boolean = false,
    val readerTextPercent: Int = ReaderTextSize.DEFAULT,
    val readerPageChoice: ReaderPageChoice? = null,
    val showArtThroughPages: Boolean = true,
    /** Null until the reader explicitly picks Paged or Scroll. */
    val readerLayout: String? = null,
    val debugOverlay: Boolean = false,
) {
    fun highlight(): HighlightSettings = HighlightSettings(highlightStyle, tintCurrentSentence, highlightLine)
    fun resolvedArtThemeId(): String =
        if (artThemeId in ArtThemes.SLUGS) artThemeId else ArtThemes.DEFAULT_SLUG
}

/**
 * Persists the art theme, appearance mode, and the animated-library-header opt-in
 * in the existing DataStore Preferences 1.3.0 stack (Apache-2.0, allowed on free).
 */
class ThemePreferences(private val dataStore: DataStore<Preferences>) {

    val settings: Flow<ThemeSettings> = dataStore.data.map { prefs ->
        ThemeSettings(
            artThemeId = prefs[KEY_ART_THEME] ?: ArtThemes.DEFAULT_SLUG,
            appearance = AppearanceMode.fromStored(prefs[KEY_APPEARANCE]),
            animatedLibraryHeader = prefs[KEY_ANIMATED_HEADER] == true,
            readerBackgroundStrength = (prefs[KEY_READER_BACKGROUND] ?: ReaderBackgroundMath.DEFAULT_STRENGTH)
                .coerceIn(0, 100),
            highlightStyle = HighlightStyle.entries.firstOrNull { it.name == prefs[KEY_HIGHLIGHT_STYLE] }
                ?: HighlightStyle.PILL,
            tintCurrentSentence = prefs[KEY_TINT_SENTENCE] == true,
            highlightLine = prefs[KEY_HIGHLIGHT_LINE] == true,
            readerTextPercent = ReaderTextSize.clamp(prefs[KEY_READER_TEXT] ?: ReaderTextSize.DEFAULT),
            readerPageChoice = ReaderPageChoice.fromStored(prefs[KEY_READER_PAGE]),
            showArtThroughPages = prefs[KEY_ART_THROUGH_PAGES] != false,
            readerLayout = prefs[KEY_READER_LAYOUT]?.takeIf { it == "PAGED" || it == "SCROLL" },
            debugOverlay = prefs[KEY_DEBUG_OVERLAY] == true,
        )
    }

    suspend fun setArtTheme(id: String) {
        val slug = if (id in ArtThemes.SLUGS) id else ArtThemes.DEFAULT_SLUG
        dataStore.edit { it[KEY_ART_THEME] = slug }
    }

    suspend fun setAppearance(mode: AppearanceMode) {
        dataStore.edit { it[KEY_APPEARANCE] = mode.name }
    }

    suspend fun setAnimatedLibraryHeader(enabled: Boolean) {
        dataStore.edit { it[KEY_ANIMATED_HEADER] = enabled }
    }

    suspend fun setReaderBackgroundStrength(strength: Int) {
        dataStore.edit { it[KEY_READER_BACKGROUND] = strength.coerceIn(0, 100) }
    }

    suspend fun setReaderTextPercent(percent: Int) {
        dataStore.edit { it[KEY_READER_TEXT] = ReaderTextSize.clamp(percent) }
    }

    suspend fun setReaderPageChoice(choice: ReaderPageChoice) {
        dataStore.edit { it[KEY_READER_PAGE] = choice.name }
    }

    suspend fun setShowArtThroughPages(enabled: Boolean) {
        dataStore.edit { it[KEY_ART_THROUGH_PAGES] = enabled }
    }

    suspend fun setReaderLayout(name: String) {
        if (name != "PAGED" && name != "SCROLL") return
        dataStore.edit { it[KEY_READER_LAYOUT] = name }
    }

    suspend fun setDebugOverlay(enabled: Boolean) {
        dataStore.edit { it[KEY_DEBUG_OVERLAY] = enabled }
    }

    suspend fun setHighlight(settings: HighlightSettings) {
        dataStore.edit {
            it[KEY_HIGHLIGHT_STYLE] = settings.style.name
            it[KEY_TINT_SENTENCE] = settings.tintCurrentSentence
            it[KEY_HIGHLIGHT_LINE] = settings.highlightLine
        }
    }

    companion object {
        const val DATA_STORE_NAME = "display_theme"
        val KEY_ART_THEME = stringPreferencesKey("art_theme_id")
        val KEY_APPEARANCE = stringPreferencesKey("appearance_mode")
        val KEY_ANIMATED_HEADER = booleanPreferencesKey("animated_library_header")
        val KEY_READER_BACKGROUND = intPreferencesKey("reader_background_strength")
        val KEY_HIGHLIGHT_STYLE = stringPreferencesKey("highlight_style")
        val KEY_TINT_SENTENCE = booleanPreferencesKey("tint_current_sentence")
        val KEY_HIGHLIGHT_LINE = booleanPreferencesKey("highlight_line")
        val KEY_READER_TEXT = intPreferencesKey("reader_text_percent")
        val KEY_READER_PAGE = stringPreferencesKey("reader_page_choice")
        val KEY_ART_THROUGH_PAGES = booleanPreferencesKey("show_art_through_pages")
        val KEY_READER_LAYOUT = stringPreferencesKey("reader_layout")
        val KEY_DEBUG_OVERLAY = booleanPreferencesKey("debug_overlay")
    }
}

private val Context.displayThemeDataStore by preferencesDataStore(
    name = ThemePreferences.DATA_STORE_NAME,
)

fun Context.themePreferences(): ThemePreferences =
    ThemePreferences(applicationContext.displayThemeDataStore)
