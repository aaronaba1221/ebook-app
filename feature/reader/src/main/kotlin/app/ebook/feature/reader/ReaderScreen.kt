// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.ebook.core.formats.ChapterDocuments
import app.ebook.core.formats.HtmlInliner
import app.ebook.core.formats.LoadedReading
import app.ebook.core.formats.ReadMode
import app.ebook.core.model.Book
import app.ebook.core.model.TextRange
import app.ebook.ui.theme.ArtThemes
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.MotionPolicy
import app.ebook.ui.theme.PageTheme
import app.ebook.ui.theme.ReaderArtBackground
import app.ebook.ui.theme.ReaderBackgroundMath
import app.ebook.ui.theme.ReaderPalettes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class ReaderChrome(
    val wordStart: Int? = null,
    val sentence: TextRange? = null,
    val highlight: HighlightSettings = HighlightSettings(),
    val pageTheme: PageTheme = PageTheme.LIGHT,
    val backgroundStrength: Int = 0,
    val animatedArt: Boolean = false,
    val motionScale: Float = 1f,
    val themeSlug: String = ArtThemes.DEFAULT_SLUG,
    val speaking: Boolean = false,
    val resumed: Boolean = true,
)

/**
 * Opens an imported book. Reflow chapters are a locked-down WebView. Tapping a word
 * (an ebook://word/ anchor, no page JavaScript) starts reading from that word.
 */
@Composable
fun ReaderScreen(
    book: Book?,
    onListen: (chapterTitle: String, plain: String) -> Unit,
    onWord: (chapterTitle: String, plain: String, wordStart: Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    reading: LoadedReading? = null,
    chrome: ReaderChrome = ReaderChrome(),
    onDelete: (() -> Unit)? = null,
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
    val colors = ReaderPalettes.of(chrome.pageTheme)
    val fontScale = LocalDensity.current.fontScale
    val pageMode = reading.mode == ReadMode.PAGES && reading.pages.isNotEmpty()
    val showArt = ReaderBackgroundMath.showArt(chrome.backgroundStrength, fontScale, pageMode)
    var idle by remember { mutableStateOf(true) }
    LaunchedEffect(idle, chrome.resumed, chrome.speaking) {
        if (!idle) {
            delay(400)
            idle = true
        }
    }
    val playLoop = showArt && MotionPolicy.shouldPlayReaderLoop(
        animatedOptIn = chrome.animatedArt,
        animatorDurationScale = chrome.motionScale,
        isIdle = idle && chrome.resumed,
        speaking = chrome.speaking,
    )
    Box(modifier.fillMaxSize().background(Color(colors.page))) {
        if (showArt) {
            ReaderArtBackground(
                slug = chrome.themeSlug,
                strength = chrome.backgroundStrength,
                playLoop = playLoop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextPlate(
                Color(colors.page),
                ReaderBackgroundMath.textPlateAlpha(ReaderBackgroundMath.artAlpha(chrome.backgroundStrength)),
                Modifier.weight(1f),
            ) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(reading.title, style = MaterialTheme.typography.headlineMedium, color = Color(colors.text), modifier = Modifier.weight(1f))
                        if (onDelete != null && book != null) {
                            TextButton(onClick = onDelete) { Text("Delete") }
                        }
                    }
                    if (reading.authors.isNotEmpty()) {
                        Text(reading.authors.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = Color(colors.text))
                    }
                    if (reading.fixedLayout) {
                        Text("Fixed layout", style = MaterialTheme.typography.labelLarge, color = Color(colors.text))
                    }
                    if (pageMode) {
                        PageReader(reading, Modifier.weight(1f)) { idle = false }
                    } else if (reading.chapters.isNotEmpty()) {
                        ChapterReader(
                            reading = reading,
                            chrome = chrome,
                            textColor = colors.text,
                            pageColor = colors.page,
                            transparent = showArt,
                            modifier = Modifier.weight(1f),
                            onWord = onWord,
                            onListen = onListen,
                            onActivity = { idle = false },
                        )
                    } else {
                        Text("This book has no pages yet.", modifier = Modifier.weight(1f), color = Color(colors.text))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (pageMode) {
                            Button(
                                onClick = { onListen(reading.title, reading.speakableText) },
                                enabled = reading.speakableText.isNotBlank(),
                            ) { Text("Listen") }
                        }
                        Button(onClick = onBack) { Text("Back") }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextPlate(page: Color, alpha: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier) {
        if (alpha > 0f) {
            BoxWithConstraints(Modifier.matchParentSize()) {
                val fade = if (maxWidth.value <= 0f) 0.08f else (12f / maxWidth.value).coerceIn(0.02f, 0.2f)
                Box(
                    Modifier.matchParentSize().background(
                        Brush.horizontalGradient(
                            0f to page.copy(alpha = 0f),
                            fade to page.copy(alpha = alpha),
                            1f - fade to page.copy(alpha = alpha),
                            1f to page.copy(alpha = 0f),
                        ),
                    ),
                )
            }
        }
        content()
    }
}

@Composable
private fun ChapterReader(
    reading: LoadedReading,
    chrome: ReaderChrome,
    textColor: Int,
    pageColor: Int,
    transparent: Boolean,
    modifier: Modifier,
    onWord: (chapterTitle: String, plain: String, wordStart: Int) -> Unit,
    onListen: (chapterTitle: String, plain: String) -> Unit,
    onActivity: () -> Unit,
) {
    var index by remember(reading.chapters) { mutableIntStateOf(0) }
    val chapter = reading.chapters[index.coerceIn(0, reading.chapters.lastIndex)]
    val colorHex = "#%06X".format(textColor and 0xFFFFFF)
    val linked = remember(chapter.html, chapter.baseDir, reading.contentRoot, transparent, colorHex) {
        val inlined = HtmlInliner.inline(chapter.html, chapter.baseDir, reading.contentRoot, transparent, colorHex)
        ChapterDocuments.withWordLinks(inlined)
    }
    val plain = remember(linked) { ChapterDocuments.parse(linked).plain }
    val density = LocalDensity.current.density
    val css = remember(chrome.highlight, chrome.motionScale, density, textColor) {
        ReadAloudMarks.css(chrome.highlight, ReaderPalettes.of(chrome.pageTheme), density, MotionPolicy.highlightMoveMs(chrome.motionScale))
    }
    val sentenceStarts = remember(linked, chrome.sentence) {
        val sentence = chrome.sentence ?: return@remember emptySet()
        ChapterDocuments.parse(linked).words
            .filter { it.start < sentence.end && it.end > sentence.start }
            .map { it.start }
            .toSet()
    }
    val html = remember(linked, css, chrome.wordStart, sentenceStarts) {
        "<style>$css</style>" + ChapterDocuments.mark(linked, chrome.wordStart, sentenceStarts)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "${chapter.title} (${index + 1} of ${reading.chapters.size})",
            style = MaterialTheme.typography.titleMedium,
            color = Color(textColor),
        )
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    setBackgroundColor(if (transparent) AndroidColor.TRANSPARENT else pageColor)
                    webViewClient = LocalChapterClient { offset -> onWord(chapter.title, plain, offset) }
                    setOnScrollChangeListener { _, _, _, _, _ -> onActivity() }
                }
            },
            update = { web ->
                val client = web.webViewClient as? LocalChapterClient
                client?.onWord = { offset -> onWord(chapter.title, plain, offset) }
                if (web.tag != html) {
                    val y = web.scrollY
                    web.tag = html
                    client?.restoreY = y
                    web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                }
                web.setBackgroundColor(if (transparent) AndroidColor.TRANSPARENT else pageColor)
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                if (index > 0) {
                    index--
                    onActivity()
                }
            }, enabled = index > 0) { Text("Previous") }
            Button(onClick = { onListen(chapter.title, plain) }, enabled = plain.isNotBlank()) { Text("Listen") }
            Button(onClick = {
                if (index < reading.chapters.lastIndex) {
                    index++
                    onActivity()
                }
            }, enabled = index < reading.chapters.lastIndex) { Text("Next") }
        }
    }
}

@Composable
private fun PageReader(reading: LoadedReading, modifier: Modifier, onTurn: () -> Unit) {
    var index by remember(reading.pages) { mutableIntStateOf(0) }
    val page = reading.pages[index.coerceIn(0, reading.pages.lastIndex)]
    val bitmap by produceState<Bitmap?>(null, page.path) {
        value = withContext(Dispatchers.IO) { decodeSampled(page.path, 1600) }
    }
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
            Button(onClick = { if (index > 0) { index--; onTurn() } }, enabled = index > 0) { Text("Previous") }
            Button(onClick = { if (index < reading.pages.lastIndex) { index++; onTurn() } }, enabled = index < reading.pages.lastIndex) {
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

private class LocalChapterClient(var onWord: (Int) -> Unit) : WebViewClient() {
    var restoreY: Int = 0

    override fun onPageFinished(view: WebView?, url: String?) {
        view?.scrollTo(0, restoreY)
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
        val uri = request.url
        if (uri.scheme == "ebook" && uri.host == "word") {
            val offset = uri.path?.trim('/')?.toIntOrNull() ?: uri.lastPathSegment?.toIntOrNull()
            if (offset != null) onWord(offset)
            return true
        }
        return blocked(uri.scheme)
    }

    @Deprecated("Deprecated in Java")
    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
        if (url != null && url.startsWith("ebook://word/")) {
            url.substringAfterLast('/').toIntOrNull()?.let(onWord)
            return true
        }
        return blocked(url?.substringBefore(':'))
    }

    private fun blocked(scheme: String?): Boolean {
        val value = scheme?.lowercase()
        return value != null && value != "data" && value != "about" && value != "file" && value != "ebook"
    }
}
