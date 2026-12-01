// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.ebook.core.formats.HtmlInliner
import app.ebook.core.formats.LoadedReading
import app.ebook.core.formats.ReadMode
import app.ebook.core.model.Book

/**
 * Opens an imported book. Reflowable EPUB (including books converted to EPUB on import)
 * is shown a chapter at a time. Page mode (comics, PDF renders, scans) shows the page image.
 * Listen is enabled when the import produced speakable text.
 */
@Composable
fun ReaderScreen(
    book: Book?,
    onListen: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    reading: LoadedReading? = null,
) {
    if (reading == null) {
        Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(book?.title ?: "Reader", style = MaterialTheme.typography.headlineMedium)
            Text(
                if (book == null) "Choose a book from the library." else "Opening…",
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(onClick = onBack) { Text("Back") }
        }
        return
    }
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(reading.title, style = MaterialTheme.typography.headlineMedium)
        if (reading.authors.isNotEmpty()) {
            Text(reading.authors.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
        }
        if (reading.fixedLayout) {
            Text("Fixed layout", style = MaterialTheme.typography.labelLarge)
        }
        if (reading.mode == ReadMode.PAGES && reading.pages.isNotEmpty()) {
            PageReader(reading, Modifier.weight(1f))
        } else if (reading.chapters.isNotEmpty()) {
            ChapterReader(reading, Modifier.weight(1f))
        } else {
            Text("This book has no pages yet.", modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onListen, enabled = reading.speakableText.isNotBlank()) { Text("Listen") }
            Button(onClick = onBack) { Text("Back") }
        }
    }
}

@Composable
private fun ChapterReader(reading: LoadedReading, modifier: Modifier) {
    var index by remember(reading.chapters) { mutableIntStateOf(0) }
    val chapter = reading.chapters[index.coerceIn(0, reading.chapters.lastIndex)]
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${chapter.title} (${index + 1} of ${reading.chapters.size})", style = MaterialTheme.typography.titleMedium)
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    webViewClient = LocalChapterClient()
                }
            },
            update = { web ->
                val html = HtmlInliner.inline(chapter.html, chapter.baseDir, reading.contentRoot)
                web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { if (index > 0) index-- }, enabled = index > 0) { Text("Previous") }
            Button(onClick = { if (index < reading.chapters.lastIndex) index++ }, enabled = index < reading.chapters.lastIndex) {
                Text("Next")
            }
        }
    }
}

@Composable
private fun PageReader(reading: LoadedReading, modifier: Modifier) {
    var index by remember(reading.pages) { mutableIntStateOf(0) }
    val page = reading.pages[index.coerceIn(0, reading.pages.lastIndex)]
    val bitmap = remember(page.path) { decodeSampled(page.path, 1600) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Page ${index + 1} of ${reading.pages.size}", style = MaterialTheme.typography.titleMedium)
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = "Page ${index + 1}",
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            Text("Loading page…", modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { if (index > 0) index-- }, enabled = index > 0) { Text("Previous") }
            Button(onClick = { if (index < reading.pages.lastIndex) index++ }, enabled = index < reading.pages.lastIndex) {
                Text("Next")
            }
        }
    }
}

private fun decodeSampled(path: String, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
    return BitmapFactory.decodeFile(path, opts)
}

private class LocalChapterClient : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean = blocked(request.url.scheme)

    @Deprecated("Deprecated in Java")
    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = blocked(url?.substringBefore(':'))

    private fun blocked(scheme: String?): Boolean {
        val value = scheme?.lowercase()
        return value != null && value != "data" && value != "about" && value != "file"
    }
}
