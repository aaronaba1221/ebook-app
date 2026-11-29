// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.notices

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Settings > About > Open-source licences & credits. The Ebook Reader entry shows the packaged LICENSE asset (L-G04). */
@Composable
fun NoticesScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val licenseText = remember(context) {
        runCatching { LicenseAssets.read(context.assets.open(LicenseAssets.ASSET_NAME)) }
            .getOrElse { "The full GNU General Public License (LICENSE) could not be loaded from the APK assets." }
    }
    val notices = remember(licenseText) { Notices.all(licenseText) }
    LazyColumn(modifier.fillMaxSize().padding(16.dp)) {
        item {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Open-source licences & credits", style = MaterialTheme.typography.headlineSmall)
        }
        items(notices) { n ->
            Column(Modifier.padding(vertical = 12.dp)) {
                Text(n.component, style = MaterialTheme.typography.titleMedium)
                Text(n.license, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(n.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
