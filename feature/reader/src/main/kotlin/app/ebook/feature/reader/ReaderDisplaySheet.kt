// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.ebook.ui.theme.ReaderPageChoice
import app.ebook.ui.theme.ReaderTextSize

/**
 * Reader display sheet. Text size and page theme are app-wide.
 * Picture pages do not show a text-size control.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderDisplaySheet(
    textPercent: Int,
    onTextPercent: (Int) -> Unit,
    pageChoice: ReaderPageChoice,
    onPageChoice: (ReaderPageChoice) -> Unit,
    fixedPage: Boolean,
    throughPages: Boolean,
    onThroughPages: (Boolean) -> Unit,
    compatibilityFallback: Boolean,
    onTryReadiumAgain: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (fixedPage) {
                Text("Picture pages keep their own size.")
            } else {
                Text("Text size")
                Text("$textPercent%")
                Slider(
                    value = textPercent.toFloat(),
                    onValueChange = { onTextPercent(ReaderTextSize.clamp(it.toInt())) },
                    valueRange = ReaderTextSize.MIN.toFloat()..ReaderTextSize.MAX.toFloat(),
                )
            }
            Text("Page")
            Column(Modifier.selectableGroup()) {
                ReaderPageChoice.entries.forEach { choice ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = pageChoice == choice, role = Role.RadioButton) { onPageChoice(choice) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = pageChoice == choice, onClick = null)
                        Text(choice.label(), modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
            Text("Art theme uses the page colours when background art is off.")
            if (fixedPage) {
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(value = throughPages, role = Role.Switch) { onThroughPages(it) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Show background through pages")
                        Text("On while theme art is on. Paper lets the art show behind the text.")
                    }
                    Switch(checked = throughPages, onCheckedChange = null)
                }
            }
            if (compatibilityFallback) {
                TextButton(onClick = {
                    onTryReadiumAgain()
                    onDismiss()
                }) { Text("Try the new reader again") }
            }
        }
    }
}

private fun ReaderPageChoice.label(): String = when (this) {
    ReaderPageChoice.LIGHT -> "Light"
    ReaderPageChoice.SEPIA -> "Sepia"
    ReaderPageChoice.DARK -> "Dark"
    ReaderPageChoice.ART -> "Art theme"
}
