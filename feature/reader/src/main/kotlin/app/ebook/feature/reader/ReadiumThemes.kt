// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.Color
import org.readium.r2.navigator.preferences.ColumnCount
import org.readium.r2.navigator.preferences.Spread
import org.readium.r2.navigator.preferences.Theme
import app.ebook.ui.theme.PageTheme
import app.ebook.ui.theme.ReaderPalettes

/** Our page theme, injected as Readium preferences. Pagination is the default; scroll is the switch. */
object ReadiumThemes {
    fun preferences(
        theme: PageTheme,
        scroll: Boolean,
        artBehind: Boolean = false,
        textPercent: Int = 100,
    ): EpubPreferences {
        val colors = ReaderPalettes.of(theme)
        val readiumTheme = when (theme) {
            PageTheme.LIGHT -> Theme.LIGHT
            PageTheme.SEPIA -> Theme.SEPIA
            PageTheme.DARK -> Theme.DARK
        }
        return EpubPreferences(
            backgroundColor = Color(if (artBehind) 0x00000000 else colors.page),
            textColor = Color(colors.text),
            theme = readiumTheme,
            scroll = scroll,
            columnCount = ColumnCount.ONE,
            spread = Spread.NEVER,
            fontSize = app.ebook.ui.theme.ReaderTextSize.readiumFactor(textPercent),
            // Side arrows sit on the page. A wider margin keeps the line out from under them.
            pageMargins = 2.0,
            publisherStyles = false,
        )
    }
}
