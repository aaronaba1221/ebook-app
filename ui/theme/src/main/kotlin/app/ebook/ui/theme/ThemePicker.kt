// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp

/**
 * Settings > Display > Theme: the art-theme grid (shell). 2 columns, 1 column at fontScale >= 1.5.
 * Each tile is one TalkBack node with the RadioButton role; selection is shown with a check + "Selected" text, never
 * colour alone. With the art flag off the tiles show the seed colour instead of art.
 */
@Composable
fun ThemePickerGrid(
    themes: List<ArtThemeSpec>,
    selectedId: String,
    artEnabled: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val columns = pickerColumns(LocalDensity.current.fontScale)
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(themes, key = { it.id }) { spec ->
            ThemeTile(spec, selected = spec.id == selectedId, artEnabled = artEnabled, onClick = { onSelect(spec.id) })
        }
    }
}

@Composable
private fun ThemeTile(spec: ArtThemeSpec, selected: Boolean, artEnabled: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val art = remember(spec.id, artEnabled) {
        if (artEnabled) ThemeRepository(context).art(spec.id, ArtThemes.Files.TILE)?.asImageBitmap() else null
    }
    val label = spec.name + if (spec.default) ", default" else ""
    OutlinedCard(
        border = BorderStroke(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            // One TalkBack node: "Midnight Stacks, default" + RadioButton role + selected state (spoken once).
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.RadioButton
                this.selected = selected
                onClick { onClick(); true }
            },
    ) {
        Column(Modifier.padding(8.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                if (art != null) {
                    Image(
                        bitmap = art,
                        contentDescription = null,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    )
                } else {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color(spec.seedArgb)))
                }
                if (selected) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(24.dp)
                            .background(MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("✓", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Text(spec.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            if (spec.default) {
                Text("Default", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (selected) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("\u2713", modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.primary)
                    Text("Selected", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
