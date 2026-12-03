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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
 * Picture pages ignore the text size; the control is disabled there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderDisplaySheet(
    textPercent: Int,
    onTextPercent: (Int) -> Unit,
    pageChoice: ReaderPageChoice,
    onPageChoice: (ReaderPageChoice) -> Unit,
    fixedPage: Boolean,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Text size")
            Text(if (fixedPage) "Picture pages keep their own size." else "$textPercent%")
            Slider(
                value = textPercent.toFloat(),
                onValueChange = { onTextPercent(ReaderTextSize.clamp(it.toInt())) },
                valueRange = ReaderTextSize.MIN.toFloat()..ReaderTextSize.MAX.toFloat(),
                enabled = !fixedPage,
            )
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
        }
    }
}

private fun ReaderPageChoice.label(): String = when (this) {
    ReaderPageChoice.LIGHT -> "Light"
    ReaderPageChoice.SEPIA -> "Sepia"
    ReaderPageChoice.DARK -> "Dark"
    ReaderPageChoice.ART -> "Art theme"
}
