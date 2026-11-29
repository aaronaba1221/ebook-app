// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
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
) {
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

    companion object {
        const val DATA_STORE_NAME = "display_theme"
        val KEY_ART_THEME = stringPreferencesKey("art_theme_id")
        val KEY_APPEARANCE = stringPreferencesKey("appearance_mode")
        val KEY_ANIMATED_HEADER = booleanPreferencesKey("animated_library_header")
    }
}

private val Context.displayThemeDataStore by preferencesDataStore(
    name = ThemePreferences.DATA_STORE_NAME,
)

fun Context.themePreferences(): ThemePreferences =
    ThemePreferences(applicationContext.displayThemeDataStore)
