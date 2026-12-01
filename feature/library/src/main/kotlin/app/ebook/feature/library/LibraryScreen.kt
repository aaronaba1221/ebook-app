// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.library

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

/** STUB. Empty state is text-only (no art); the art header shows only on a populated library (PICKER_SPEC section 7). */
@Composable
fun LibraryScreen(
    books: List<Book>,
    onImport: () -> Unit,
    onOpenBook: (Book) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    statusMessage: String? = null,
    artHeader: @Composable () -> Unit = {},
) {
    val content = LibraryContent(books)
    Column(modifier.fillMaxSize()) {
        if (content.showArtHeader) artHeader()
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Library", style = MaterialTheme.typography.headlineMedium)
            if (content.isEmpty) {
                Text(
                    "No books yet. Import an ebook to start.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else {
                content.books.forEach { b -> Button(onClick = { onOpenBook(b) }) { Text(b.title) } }
            }
            if (!statusMessage.isNullOrBlank()) {
                Text(statusMessage, style = MaterialTheme.typography.bodyLarge)
            }
            Button(onClick = onImport) { Text("Import a book") }
            Button(onClick = onOpenSettings) { Text("Settings") }
        }
    }
}
