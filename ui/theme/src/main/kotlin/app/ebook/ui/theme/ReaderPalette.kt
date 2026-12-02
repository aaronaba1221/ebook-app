// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

/**
 * Reader page colours and the read-aloud highlight tokens. They depend on the PAGE theme only, never on the art theme
 * (decision relayed 2026-11-27 07:51 EST; tokens from Wren/Pixel).
 */
enum class PageTheme { LIGHT, SEPIA, DARK }

/** ARGB ints, so the values are testable on the JVM. */
data class ReaderColors(val page: Int, val text: Int, val readerHighlight: Int, val onReaderHighlight: Int)

object ReaderPalettes {
    val light = ReaderColors(parseHexColor("#FAF8F3"), parseHexColor("#1C1B1F"), parseHexColor("#7A4F00"), parseHexColor("#FFFFFF"))
    val sepia = ReaderColors(parseHexColor("#F4ECD8"), parseHexColor("#3B2F20"), parseHexColor("#6E4A12"), parseHexColor("#FFF8EC"))
    val dark = ReaderColors(parseHexColor("#121212"), parseHexColor("#E6E1E5"), parseHexColor("#F5BD6F"), parseHexColor("#1A1200"))

    fun of(theme: PageTheme): ReaderColors = when (theme) {
        PageTheme.LIGHT -> light
        PageTheme.SEPIA -> sepia
        PageTheme.DARK -> dark
    }
}

/** Settings > Display > Highlight style. */
enum class HighlightStyle(val label: String) { PILL("Pill"), UNDERLINE("Underline"), OFF("Off") }

/** Defaults: Pill, sentence tint off, line band off. */
data class HighlightSettings(
    val style: HighlightStyle = HighlightStyle.PILL,
    val tintCurrentSentence: Boolean = false,
    /** Band behind the line that contains the current word. Independent of the word mark and the sentence tint. */
    val highlightLine: Boolean = false,
)
