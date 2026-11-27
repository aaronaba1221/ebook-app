// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.ebook.core.model.Book

/** STUB. Will host the Readium navigator; positions are saved as Readium Locator JSON (ReadingLocator). */
@Composable
fun ReaderScreen(book: Book?, onListen: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(book?.title ?: "Reader", style = MaterialTheme.typography.headlineMedium)
        Text("Reader not wired yet (Readium 3.4.0).", style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onListen) { Text("Listen") }
        Button(onClick = onBack) { Text("Back") }
    }
}
