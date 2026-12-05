// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import app.ebook.core.model.TextRange
import app.ebook.feature.reader.ReadAloudText
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.HighlightStyle
import app.ebook.ui.theme.PageTheme
import app.ebook.ui.theme.ReaderPalettes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.ebook.ui.theme.ReaderBackgroundMath
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.ebook.ui.theme.AppearanceMode
import app.ebook.ui.theme.AppearanceSelector
import app.ebook.ui.theme.ArtThemeSpec
import app.ebook.ui.theme.ThemePickerGrid

@Composable
fun SettingsScreen(
    onDisplay: () -> Unit,
    onReadAloud: () -> Unit,
    onNotices: () -> Unit,
    onBack: () -> Unit,
    onPrivacy: () -> Unit = {},
    onReportVoice: () -> Unit = {},
    onCrashLog: () -> Unit = {},
    onTestLog: () -> Unit = {},
    debugOverlay: Boolean = false,
    onDebugOverlay: (Boolean) -> Unit = {},
    versionLabel: String = "",
    debugBuild: Boolean = false,
    onTestSession: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        TextButton(onClick = onDisplay) { Text("Display") }
        TextButton(onClick = onReadAloud) { Text("Read aloud") }
        TextButton(onClick = onNotices) { Text("Open-source licences & credits") }
        Text("About", style = MaterialTheme.typography.titleMedium)
        var versionTaps by remember { mutableIntStateOf(0) }
        val showTestSession = debugBuild || versionTaps >= 7
        Text(
            versionLabel.ifBlank { "Version" },
            modifier = Modifier.clickable { versionTaps += 1 },
        )
        TextButton(onClick = onTestLog) { Text("Test log") }
        if (showTestSession) {
            TextButton(onClick = onTestSession) { Text("Test session") }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Debug overlay", modifier = Modifier.weight(1f))
                Switch(checked = debugOverlay, onCheckedChange = onDebugOverlay)
            }
        }
        TextButton(onClick = onCrashLog) { Text("Crash log") }
        TextButton(onClick = onPrivacy) { Text("Privacy policy") }
        TextButton(onClick = onReportVoice) { Text("Report voice problem") }
    }
}

/**
 * Settings > Display: Theme entry, Highlight style (Pill default / Underline / Off) and "Tint current sentence" (off).
 * STUB: values live in MainActivity state until DataStore is added.
 */
@Composable
fun DisplayScreen(
    highlight: HighlightSettings,
    onHighlightChange: (HighlightSettings) -> Unit,
    animatedLibraryHeader: Boolean,
    onAnimatedLibraryHeaderChange: (Boolean) -> Unit,
    readerBackgroundStrength: Int,
    onReaderBackgroundStrength: (Int) -> Unit,
    onTheme: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = ReaderPalettes.of(if (isSystemInDarkTheme()) PageTheme.DARK else PageTheme.LIGHT)
    val largeText = LocalDensity.current.fontScale >= 1.5f
    var strength by remember(readerBackgroundStrength) { mutableIntStateOf(readerBackgroundStrength) }
    val strengthLabel = if (strength <= 0) "Off" else "$strength%"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Display", style = MaterialTheme.typography.headlineSmall)
        TextButton(onClick = onTheme) { Text("Theme") }
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = animatedLibraryHeader, role = Role.Switch) { onAnimatedLibraryHeaderChange(it) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Animated theme art")
                Text("Library header and reader background", style = MaterialTheme.typography.bodyMedium)
            }
            Switch(checked = animatedLibraryHeader, onCheckedChange = null)
        }
        Text("Reader background", style = MaterialTheme.typography.titleMedium)
        Text(strengthLabel, style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = strength.toFloat(),
            onValueChange = { strength = it.toInt() },
            onValueChangeFinished = { onReaderBackgroundStrength(strength) },
            valueRange = 0f..100f,
            enabled = !largeText,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = if (strength <= 0) "Off" else "$strength percent" },
        )
        Text("How visible the theme art is behind the page. Text stays readable.", style = MaterialTheme.typography.bodyMedium)
        if (largeText) {
            Text("Hidden while text is this large.", style = MaterialTheme.typography.bodyMedium)
        }
        Text("Highlight style", style = MaterialTheme.typography.titleMedium)
        Column(Modifier.selectableGroup()) {
            HighlightStyle.entries.forEach { style ->
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(selected = highlight.style == style, role = Role.RadioButton) { onHighlightChange(highlight.copy(style = style)) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = highlight.style == style, onClick = null)
                    Text(style.label + if (style == HighlightStyle.PILL) " (default)" else "", modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = highlight.tintCurrentSentence, role = Role.Switch) { onHighlightChange(highlight.copy(tintCurrentSentence = it)) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Tint current sentence", modifier = Modifier.weight(1f))
            Switch(checked = highlight.tintCurrentSentence, onCheckedChange = null)
        }
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = highlight.highlightLine, role = Role.Switch) { onHighlightChange(highlight.copy(highlightLine = it)) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Highlight line")
                Text("A band behind the current line", style = MaterialTheme.typography.bodyMedium)
            }
            Switch(checked = highlight.highlightLine, onCheckedChange = null)
        }
        Box(Modifier.fillMaxWidth().background(Color(palette.page)).padding(12.dp)) {
            val sample = "The quick brown fox reads aloud. Then it stops."
            ReadAloudText(sample, sentence = TextRange(0, 32), word = TextRange(10, 15), settings = highlight, colors = palette)
        }
    }
}

/** Settings > Display > Theme. Appearance is separate from the art theme (PICKER_SPEC §1). */
@Composable
fun ThemeScreen(
    themes: List<ArtThemeSpec>,
    selectedId: String,
    artEnabled: Boolean,
    appearance: AppearanceMode,
    onSelect: (String) -> Unit,
    onAppearance: (AppearanceMode) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Theme", style = MaterialTheme.typography.headlineSmall)
        Text("Appearance (system)", style = MaterialTheme.typography.titleMedium)
        AppearanceSelector(selected = appearance, onSelect = onAppearance)
        Text("Art theme", style = MaterialTheme.typography.titleMedium)
        ThemePickerGrid(
            themes = themes,
            selectedId = selectedId,
            artEnabled = artEnabled,
            onSelect = onSelect,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}
