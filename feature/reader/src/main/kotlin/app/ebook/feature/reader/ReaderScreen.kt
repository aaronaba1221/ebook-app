// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.ebook.core.formats.ChapterPrep
import app.ebook.core.formats.LoadedReading
import app.ebook.core.formats.ReadMode
import app.ebook.core.model.Book
import java.io.File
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

data class ReaderMark(val wordStart: Int? = null, val sentence: TextRange? = null)

/** Persistent controls on the reader. Now playing stays optional. */
data class ReaderPlaybackBarState(
    val playing: Boolean = false,
    val speed: Float = 1f,
    val enabled: Boolean = false,
    val onPlayPause: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onSpeed: (Float) -> Unit = {},
    val onOpenPlayer: () -> Unit = {},
)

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
    onWord: (chapterTitle: String, plain: String, wordStart: Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    reading: LoadedReading? = null,
    chrome: ReaderChrome = ReaderChrome(),
    onDelete: (() -> Unit)? = null,
    chapterIndex: Int = 0,
    onChapterIndex: (Int) -> Unit = {},
    onChapterReady: (index: Int, title: String, plain: String) -> Unit = { _, _, _ -> },
    marks: Flow<ReaderMark> = flowOf(ReaderMark()),
    notice: String? = null,
    playback: ReaderPlaybackBarState = ReaderPlaybackBarState(),
    scrollY: Int = 0,
    onScroll: (Int) -> Unit = {},
    onReimport: (() -> Unit)? = null,
    onEnsurePage: (Int) -> Unit = {},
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
    val pageMode = reading.mode == ReadMode.PAGES && reading.pageCount > 0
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
                    var confirmDelete by remember { mutableStateOf(false) }
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            reading.title,
                            style = MaterialTheme.typography.headlineMedium.let { style ->
                                style.copy(fontSize = style.fontSize * 0.4f)
                            },
                            color = Color(colors.text),
                            modifier = Modifier.weight(1f),
                        )
                        if (onDelete != null && book != null) {
                            TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
                        }
                    }
                    if (confirmDelete && book != null) {
                        AlertDialog(
                            onDismissRequest = { confirmDelete = false },
                            title = { Text("Delete “${book.title}”?") },
                            text = { Text("This removes the book from your library and deletes the app’s copy. The original file on your phone is not deleted.") },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirmDelete = false
                                    onDelete?.invoke()
                                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                            },
                            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
                        )
                    }
                    if (!notice.isNullOrBlank()) {
                        Text(notice, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                    }
                    if (reading.authors.isNotEmpty()) {
                        Text(reading.authors.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = Color(colors.text))
                    }
                    if (reading.fixedLayout) {
                        Text("Fixed layout", style = MaterialTheme.typography.labelLarge, color = Color(colors.text))
                    }
                    if (pageMode) {
                        PageReader(reading, book, Modifier.weight(1f), onEnsurePage) { idle = false }
                    } else if (reading.chapters.isNotEmpty()) {
                        ChapterReader(
                            reading = reading,
                            chrome = chrome,
                            textColor = colors.text,
                            pageColor = colors.page,
                            transparent = showArt,
                            modifier = Modifier.weight(1f),
                            index = chapterIndex.coerceIn(0, reading.chapters.lastIndex),
                            onIndex = onChapterIndex,
                            onChapterReady = onChapterReady,
                            marks = marks,
                            onWord = onWord,
                            onActivity = { idle = false },
                            scrollY = scrollY,
                            onScroll = onScroll,
                        )
                    } else {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("This book has no pages yet.", color = Color(colors.text))
                            if (onReimport != null) {
                                Button(onClick = onReimport) { Text("Re-import") }
                            }
                            if (onDelete != null) {
                                TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
                            }
                        }
                    }
                    ReaderPlaybackBar(playback, Color(colors.text))
                    Button(onClick = onBack) { Text("Back") }
                }
            }
        }
    }
}

@Composable
private fun ReaderPlaybackBar(state: ReaderPlaybackBarState, text: Color) {
    var dragging by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var drag by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(state.speed) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = state.onPrevious, enabled = state.enabled, modifier = Modifier.weight(1f)) { Text("Previous") }
            Button(onClick = state.onPlayPause, modifier = Modifier.weight(1f)) {
                Text(if (state.playing) "Pause" else "Play")
            }
            Button(onClick = state.onNext, enabled = state.enabled, modifier = Modifier.weight(1f)) { Text("Next") }
        }
        Text("Speed ${"%.2f".format(if (dragging) drag else state.speed)}×", color = text, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = if (dragging) drag else state.speed,
            onValueChange = {
                dragging = true
                drag = it
            },
            onValueChangeFinished = {
                dragging = false
                state.onSpeed(drag)
            },
            valueRange = 0.5f..2f,
        )
        TextButton(onClick = state.onOpenPlayer) { Text("Now playing") }
    }
}

@Composable
private fun TextPlate(page: Color, alpha: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier) {
        if (alpha > 0f) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val fade = if (maxWidth.value <= 0f) 0.08f else (12f / maxWidth.value).coerceIn(0.02f, 0.2f)
                Box(
                    Modifier.fillMaxSize().background(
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
    index: Int,
    onIndex: (Int) -> Unit,
    onChapterReady: (index: Int, title: String, plain: String) -> Unit,
    marks: Flow<ReaderMark>,
    onWord: (chapterTitle: String, plain: String, wordStart: Int) -> Unit,
    onActivity: () -> Unit,
    scrollY: Int = 0,
    onScroll: (Int) -> Unit = {},
) {
    val chapter = reading.chapters[index.coerceIn(0, reading.chapters.lastIndex)]
    val colorHex = "#%06X".format(textColor and 0xFFFFFF)
    val prepared by produceState<ChapterPrep.Prepared?>(
        null,
        chapter.html,
        chapter.baseDir,
        reading.contentRoot,
        transparent,
        colorHex,
    ) {
        value = withContext(Dispatchers.IO) {
            val result = ChapterPrep.prepare(chapter.html, chapter.baseDir, reading.contentRoot, transparent, colorHex)
            if (result.elapsedNs > 0L) {
                Log.i(PREP_LOG, "chapter prep ${result.elapsedNs / 1_000_000}ms chars=${chapter.html.length}")
            }
            result
        }
    }
    val ready = prepared
    LaunchedEffect(index, ready?.plain, chapter.title) {
        val text = ready?.plain ?: return@LaunchedEffect
        onChapterReady(index, chapter.title, text)
    }
    val density = LocalDensity.current.density
    val css = remember(chrome.highlight, chrome.motionScale, density, textColor) {
        ReadAloudMarks.css(chrome.highlight, ReaderPalettes.of(chrome.pageTheme), density, MotionPolicy.highlightMoveMs(chrome.motionScale))
    }
    val pageHtml = remember(ready?.linkedHtml, css) {
        val linked = ready?.linkedHtml ?: return@remember null
        ReadAloudMarks.page(linked, css)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            TextButton(
                onClick = {
                    if (index > 0) {
                        onIndex(index - 1)
                        onActivity()
                    }
                },
                enabled = index > 0,
            ) { Text("‹") }
            Text(
                "${chapter.title} (${index + 1} of ${reading.chapters.size})",
                style = MaterialTheme.typography.titleMedium,
                color = Color(textColor),
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    if (index < reading.chapters.lastIndex) {
                        onIndex(index + 1)
                        onActivity()
                    }
                },
                enabled = index < reading.chapters.lastIndex,
            ) { Text("›") }
        }
        if (pageHtml == null) {
            Text("Opening chapter…", modifier = Modifier.weight(1f), color = Color(textColor))
        } else {
            ChapterPage(
                pageHtml = pageHtml,
                plain = ready?.plain.orEmpty(),
                chapterTitle = chapter.title,
                pageColor = pageColor,
                transparent = transparent,
                highlight = chrome.highlight,
                follow = chrome.speaking,
                marks = marks,
                onWord = onWord,
                onActivity = onActivity,
                scrollY = scrollY,
                onScroll = onScroll,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}

/**
 * JavaScript is on only so a fixed function in the page can move the highlight
 * and scroll the current word into view. The chapter is loaded once. Book scripts
 * are stripped before that load. There is no JavascriptInterface, no network, and
 * no file access, so the book cannot call into the app or fetch anything.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ChapterPage(
    pageHtml: String,
    plain: String,
    chapterTitle: String,
    pageColor: Int,
    transparent: Boolean,
    highlight: app.ebook.ui.theme.HighlightSettings,
    follow: Boolean,
    marks: Flow<ReaderMark>,
    onWord: (chapterTitle: String, plain: String, wordStart: Int) -> Unit,
    onActivity: () -> Unit,
    scrollY: Int = 0,
    onScroll: (Int) -> Unit = {},
    modifier: Modifier,
) {
    val holder = remember { ChapterWebHolder() }
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                @Suppress("DEPRECATION")
                settings.allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                settings.allowUniversalAccessFromFileURLs = false
                settings.blockNetworkLoads = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setBackgroundColor(if (transparent) AndroidColor.TRANSPARENT else pageColor)
                webViewClient = LocalChapterClient { offset -> onWord(chapterTitle, plain, offset) }
                setOnScrollChangeListener { _, _, y, _, _ ->
                    if (android.os.SystemClock.uptimeMillis() < holder.ignoreScrollUntilMs) return@setOnScrollChangeListener
                    onScroll(y)
                    onActivity()
                }
                holder.web = this
            }
        },
        update = { web ->
            holder.web = web
            val client = web.webViewClient as? LocalChapterClient
            client?.onWord = { offset -> onWord(chapterTitle, plain, offset) }
            if (web.tag != pageHtml) {
                web.tag = pageHtml
                client?.ready = false
                holder.restoredScroll = false
                web.loadDataWithBaseURL(null, pageHtml, "text/html", "utf-8", null)
            }
            if (!holder.restoredScroll && scrollY > 0) {
                holder.restoredScroll = true
                web.post { web.scrollTo(0, scrollY) }
            }
            web.setBackgroundColor(if (transparent) AndroidColor.TRANSPARENT else pageColor)
        },
        modifier = modifier,
    )
    ChapterHighlight(marks, highlight, follow, holder)
    DisposableEffect(holder) {
        onDispose {
            holder.web?.apply {
                stopLoading()
                destroy()
            }
            holder.web = null
        }
    }
}

/** Reads the playhead highlight so only this node recomposes while the voice is speaking. */
@Composable
private fun ChapterHighlight(
    marks: Flow<ReaderMark>,
    highlight: app.ebook.ui.theme.HighlightSettings,
    follow: Boolean,
    holder: ChapterWebHolder,
) {
    val mark by marks.collectAsState(ReaderMark())
    val call = ReadAloudMarks.highlightCall(mark.wordStart, mark.sentence, highlight.highlightLine, follow)
    LaunchedEffect(call, follow) {
        val web = holder.web ?: return@LaunchedEffect
        val client = web.webViewClient as? LocalChapterClient ?: return@LaunchedEffect
        client.pendingJs = call
        if (follow) holder.ignoreScrollUntilMs = android.os.SystemClock.uptimeMillis() + 400L
        if (client.ready) web.evaluateJavascript(call, null)
    }
}

private class ChapterWebHolder {
    var web: WebView? = null
    var ignoreScrollUntilMs: Long = 0L
    var restoredScroll: Boolean = false
}

private const val PREP_LOG = "ChapterPrep"

@Composable
private fun PageReader(
    reading: LoadedReading,
    book: Book?,
    modifier: Modifier,
    onEnsurePage: (Int) -> Unit,
    onTurn: () -> Unit,
) {
    val count = reading.pageCount.coerceAtLeast(1)
    var index by remember(reading.contentRoot, count) { mutableIntStateOf(0) }
    val safe = index.coerceIn(0, count - 1)
    val pageFile = pdfPageFile(book, reading, safe)
    var tick by remember(pageFile.path) { mutableIntStateOf(0) }
    LaunchedEffect(pageFile.path, tick) {
        if (!pageFile.isFile) onEnsurePage(safe)
    }
    val bitmap by produceState<Bitmap?>(null, pageFile.path, tick, pageFile.length()) {
        value = withContext(Dispatchers.IO) {
            if (!pageFile.isFile) null else decodeSampled(pageFile.path, 1600)
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Page ${safe + 1} of $count", style = MaterialTheme.typography.titleMedium)
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = "Page ${safe + 1}",
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            Text("Loading page…", modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = { if (safe > 0) { index = safe - 1; onTurn() } }, enabled = safe > 0) { Text("‹") }
            TextButton(onClick = { if (safe < count - 1) { index = safe + 1; tick++; onTurn() } }, enabled = safe < count - 1) { Text("›") }
        }
    }
}

private fun pdfPageFile(book: Book?, reading: LoadedReading, index: Int): File {
    reading.pages.firstOrNull { it.name == "page-%04d.png".format(index + 1) }?.let { return it }
    val root = book?.readingCopyPath?.let(::File) ?: reading.contentRoot
    return File(root, "pages/page-%04d.png".format(index + 1))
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
    var ready: Boolean = false
    var pendingJs: String? = null

    override fun onPageFinished(view: WebView?, url: String?) {
        ready = true
        pendingJs?.let { script -> view?.evaluateJavascript(script, null) }
    }

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? {
        val scheme = request.url.scheme?.lowercase()
        if (scheme == null || scheme == "data" || scheme == "about") {
            return super.shouldInterceptRequest(view, request)
        }
        return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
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
