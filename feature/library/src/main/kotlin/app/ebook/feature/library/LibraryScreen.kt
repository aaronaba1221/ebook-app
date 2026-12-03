// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.ebook.core.formats.AcceptedFileTypes
import app.ebook.core.formats.PdfImportPlan
import app.ebook.core.model.Book

/** Shelf. Tap a row to open. The trailing control deletes that book after a confirm. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    books: List<Book>,
    onImport: () -> Unit,
    onOpenBook: (Book) -> Unit,
    onOpenSettings: () -> Unit,
    onDeleteBook: (Book) -> Unit,
    accepted: AcceptedFileTypes.Catalog,
    modifier: Modifier = Modifier,
    statusMessage: String? = null,
    onCancelImport: (() -> Unit)? = null,
    loaded: Boolean = true,
    backdrop: @Composable () -> Unit = {},
) {
    val content = LibraryContent(books, loaded = loaded)
    var menuFor by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Book?>(null) }
    var showTypes by remember { mutableStateOf(false) }
    Box(modifier.fillMaxSize()) {
        backdrop()
        LazyColumn(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { Text("Library", style = MaterialTheme.typography.headlineMedium) }
            if (content.isEmpty) {
                item {
                    Text(
                        "No books yet. Import an ebook to start.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            items(content.books, key = { it.id }) { book ->
                val progress = statusMessage?.takeIf { book.importing && PdfImportPlan.busy(it) }
                Row(
                    Modifier.fillMaxWidth().combinedClickable(
                        onClick = { if (!book.importing) onOpenBook(book) },
                        onLongClick = { if (!book.importing) menuFor = book.id },
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(book.title, style = MaterialTheme.typography.bodyLarge)
                        if (progress != null) {
                            Text(progress, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (progress != null && onCancelImport != null) {
                        TextButton(onClick = onCancelImport) { Text("Cancel") }
                    } else {
                        TextButton(
                            onClick = { menuFor = book.id },
                            modifier = Modifier.semantics { contentDescription = "Delete ${book.title}" },
                        ) { Text("⋮") }
                        DropdownMenu(expanded = menuFor == book.id, onDismissRequest = { menuFor = null }) {
                            Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                                DropdownMenuItem(
                                    text = { Text("Delete") },
                                    onClick = {
                                        menuFor = null
                                        confirm = book
                                    },
                                )
                            }
                        }
                    }
                }
            }
            val banner = statusMessage?.takeIf { message ->
                message.isNotBlank() && content.books.none { it.importing && PdfImportPlan.busy(message) }
            }
            if (banner != null) {
                val text = banner
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        if (onCancelImport != null && PdfImportPlan.busy(text)) {
                            TextButton(onClick = onCancelImport) { Text("Cancel") }
                        }
                    }
                }
            }
            item { Button(onClick = onImport) { Text("Import a book") } }
            item { TextButton(onClick = { showTypes = true }) { Text("Accepted file types") } }
            item { Button(onClick = onOpenSettings) { Text("Settings") } }
        }
    }
    val pending = confirm
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = {
                Text("Delete “${pending.title}”?", modifier = Modifier.verticalScroll(rememberScrollState()))
            },
            text = {
                Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                    Text("This removes the book from your library and deletes the app’s copy. The original file on your phone is not deleted.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    onDeleteBook(pending)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
    if (showTypes) {
        ModalBottomSheet(
            onDismissRequest = { showTypes = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(accepted.title, style = MaterialTheme.typography.headlineSmall)
                Text(accepted.leadIn, style = MaterialTheme.typography.bodyLarge)
                accepted.groups.forEach { group ->
                    Text(group.line, style = MaterialTheme.typography.bodyLarge)
                }
                Text(accepted.notOpened, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
