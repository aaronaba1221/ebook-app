// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.ebook.core.formats.ChapterPrep
import app.ebook.core.formats.PageLayout
import app.ebook.core.formats.LoadedReading
import app.ebook.core.formats.ReadMode
import app.ebook.core.model.Book
import app.ebook.core.model.Locator
import app.ebook.core.model.PageTurn
import app.ebook.core.model.TextRange
import app.ebook.ui.theme.ArtThemes
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.HighlightStyle
import app.ebook.ui.theme.MotionPolicy
import app.ebook.ui.theme.PageTheme
import app.ebook.ui.theme.ReaderArtBackground
import app.ebook.ui.theme.ReaderBackgroundMath
import app.ebook.ui.theme.ReaderPalettes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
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
    val canPrevious: Boolean = true,
    val canNext: Boolean = true,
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
    val textPercent: Int = 100,
)

/**
 * Opens an imported book. Reflow chapters are a locked-down WebView. Tapping a word
 * (an ebook://word/ anchor, no page JavaScript) starts reading from that word.
 */
@Composable
fun ReaderScreen(
    book: Book?,
    onWord: (chapterTitle: String, plain: String, wordStart: Int) -> Unit,
    onReportProblem: () -> Unit = {},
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
    onLoadPage: suspend (index: Int, widthPx: Int) -> Bitmap? = { _, _ -> null },
    onLoadLayout: suspend (index: Int) -> PageLayout? = { null },
    spokenText: String = "",
    onSpeakPlace: (ReaderNav.Place, PageTurn) -> Unit = { _, _ -> },
    zoom: Float = 1f,
    onZoom: (Float) -> Unit = {},
    layout: ReaderLayout = ReaderLayout.PAGED,
    onLayout: (ReaderLayout) -> Unit = {},
    chromeVisible: Boolean = true,
    onToggleChrome: () -> Unit = {},
    readiumFile: java.io.File? = null,
    initialLocator: Locator? = null,
    onReadiumMoved: (Locator) -> Unit = {},
    onReadiumTurned: (Locator, String) -> Unit = { _, _ -> },
    onReadiumVisible: (String, Int, Int) -> Unit = { _, _, _ -> },
    visibleToken: () -> Int = { 0 },
    readiumAnchor: ReaderAnchor? = null,
    onReadiumText: (String) -> Unit = {},
    onReadiumFailed: (String, Boolean) -> Unit = { _, _ -> },
    highlightOffset: Int = 0,
    voiceFollow: ReaderSession.VoiceFollow = ReaderSession.VoiceFollow.FOLLOWING,
    onRejoinVoice: () -> Unit = {},
    textPercent: Int = 100,
    onTextPercent: (Int) -> Unit = {},
    pageChoice: app.ebook.ui.theme.ReaderPageChoice = app.ebook.ui.theme.ReaderPageChoice.LIGHT,
    onPageChoice: (app.ebook.ui.theme.ReaderPageChoice) -> Unit = {},
    narrationEnded: Boolean = false,
    onNarrationChapter: (String, String) -> Unit = { _, _ -> },
    continueReading: Boolean = false,
    onLeftPage: () -> Unit = {},
    throughPages: Boolean = true,
    onThroughPages: (Boolean) -> Unit = {},
    compatibilityFallback: Boolean = false,
    onTryReadiumAgain: () -> Unit = {},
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
    val bodyPercent = if (pageMode) app.ebook.ui.theme.ReaderTextSize.DEFAULT else textPercent
    val showArt = ReaderBackgroundMath.readerArtVisible(
        strength = chrome.backgroundStrength,
        fontScale = fontScale,
        fixedPage = pageMode,
        artThemeChosen = pageChoice == app.ebook.ui.theme.ReaderPageChoice.ART,
    )
    val throughPageArt = ReaderBackgroundMath.showThroughPages(showArt, throughPages)
    var displayOpen by remember { mutableStateOf(false) }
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
    Box(modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().background(Color(colors.page)))
        if (showArt) {
            ReaderArtBackground(
                slug = chrome.themeSlug,
                strength = chrome.backgroundStrength,
                playLoop = playLoop,
                modifier = Modifier.matchParentSize(),
            )
        }
        Column(
            Modifier.fillMaxSize().padding(if (pageMode) 0.dp else 4.dp),
            verticalArrangement = Arrangement.spacedBy(if (pageMode) 0.dp else 4.dp),
        ) {
            TextPlate(
                Color(colors.page),
                if (pageMode) 0f else ReaderBackgroundMath.textPlateAlpha(ReaderBackgroundMath.artAlpha(chrome.backgroundStrength)),
                Modifier.weight(1f),
            ) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    var confirmDelete by remember { mutableStateOf(false) }
                    if (!pageMode) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = onBack) { Text("Back") }
                            Text(
                                reading.title,
                                style = MaterialTheme.typography.headlineMedium.let { style ->
                                    style.copy(fontSize = style.fontSize * 0.4f)
                                },
                                color = Color(colors.text),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (onDelete != null && book != null) {
                                TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
                            }
                            TextButton(onClick = { displayOpen = true }) { Text("Aa") }
                            TextButton(onClick = onReportProblem) { Text("Report") }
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
                    if (!pageMode && !notice.isNullOrBlank()) {
                        Text(notice, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                    }
                    if (!pageMode && reading.fixedLayout) {
                        Text("Fixed layout", style = MaterialTheme.typography.labelLarge, color = Color(colors.text))
                    }
                    if (pageMode) {
                        val count = reading.pageCount
                        val page = chapterIndex.coerceIn(0, count - 1)
                        var chromeOn by remember(book?.id) { mutableStateOf(true) }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            val turnPage = { delta: Int, kind: PageTurn ->
                                val next = ReaderNav.step(page, count, delta)
                                if (next != null) {
                                    onSpeakPlace(ReaderNav.Place(next, 0, 0f), kind)
                                    idle = false
                                }
                            }
                            PageReader(
                                index = page,
                                count = count,
                                zoom = zoom,
                                modifier = Modifier.fillMaxSize(),
                                onLoadPage = onLoadPage,
                                onLoadLayout = onLoadLayout,
                                spokenText = spokenText,
                                onWord = { text, offset -> onWord(reading.title, text.ifBlank { spokenText }, offset) },
                                highlightOffset = highlightOffset,
                                highlight = Color(colors.readerHighlight),
                                highlightStyle = chrome.highlight.style,
                                tintSentence = chrome.highlight.tintCurrentSentence,
                                highlightLine = chrome.highlight.highlightLine,
                                throughArt = throughPageArt,
                                pageDark = chrome.pageTheme == app.ebook.ui.theme.PageTheme.DARK,
                                speaking = chrome.speaking,
                                voiceFollow = voiceFollow,
                                onRejoinVoice = onRejoinVoice,
                                onZoom = onZoom,
                                onToggleChrome = { chromeOn = !chromeOn },
                                onTurn = { delta -> turnPage(delta, PageTurn.SWIPE) },
                                topInset = if (chromeOn) 64.dp else 0.dp,
                            )
                            if (chromeOn) {
                                PageChrome(
                                    title = reading.title,
                                    pageLabel = "${page + 1} / $count",
                                    notice = notice,
                                    playback = playback,
                                    canTurnBack = page > 0,
                                    canTurnForward = page < count - 1,
                                    onTurn = { delta -> turnPage(delta, PageTurn.CHEVRON) },
                                    text = Color(colors.text),
                                    onBack = onBack,
                                    onDelete = if (onDelete != null && book != null) {
                                        { confirmDelete = true }
                                    } else {
                                        null
                                    },
                                    onDisplay = { displayOpen = true },
                                    onReportProblem = onReportProblem,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                ReaderTurnArrows(
                                    canBack = page > 0,
                                    canForward = page < count - 1,
                                    onTurn = { delta -> turnPage(delta, PageTurn.CHEVRON) },
                                    modifier = Modifier.fillMaxSize().zIndex(2f),
                                )
                            }
                        }
                    } else if (readiumFile != null && initialLocator != null) {
                        if (chromeVisible) {
                            ScrollSwitch(layout, onLayout, Color(colors.text))
                        }
                        ReadiumEpub(
                            file = readiumFile,
                            initial = initialLocator,
                            theme = chrome.pageTheme,
                            scroll = layout == ReaderLayout.SCROLL,
                            artBehind = showArt,
                            textPercent = bodyPercent,
                            narrationEnded = narrationEnded,
                            onNarrationChapter = onNarrationChapter,
                            continueReading = continueReading,
                            onLeftPage = onLeftPage,
                            onReady = onReadiumText,
                            onMoved = onReadiumMoved,
                            onTurned = onReadiumTurned,
                            onFailure = onReadiumFailed,
                            onWord = { text, offset -> onWord(reading.title, text, offset) },
                            anchor = readiumAnchor,
                            onVisible = onReadiumVisible,
                            visibleToken = visibleToken,
                            highlightOffset = highlightOffset,
                            highlight = chrome.highlight,
                            voiceFollow = voiceFollow,
                            speaking = chrome.speaking,
                            onRejoinVoice = onRejoinVoice,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    } else if (reading.chapters.isNotEmpty()) {
                        ChapterReader(
                            reading = reading,
                            chrome = chrome,
                            textColor = colors.text,
                            pageColor = colors.page,
                            transparent = showArt,
                            modifier = Modifier.weight(1f),
                            index = chapterIndex.coerceIn(0, reading.chapters.lastIndex),
                            onChapterReady = onChapterReady,
                            marks = marks,
                            onWord = onWord,
                            onActivity = { idle = false },
                            textPercent = bodyPercent,
                            scrollY = scrollY,
                            onScroll = onScroll,
                            onSpeakPlace = onSpeakPlace,
                            layout = layout,
                            chromeVisible = chromeVisible,
                            onLayout = onLayout,
                            onToggleChrome = onToggleChrome,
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
                    if (!pageMode && chromeVisible) {
                        CompactPlayback(playback, Color(colors.text))
                        TextButton(onClick = playback.onOpenPlayer) {
                            Text(if (playback.playing) "Now playing" else "Paused")
                        }
                    }
                }
            }
        }
        if (displayOpen) {
            ReaderDisplaySheet(
                textPercent = textPercent,
                onTextPercent = onTextPercent,
                pageChoice = pageChoice,
                onPageChoice = onPageChoice,
                fixedPage = pageMode,
                throughPages = throughPages,
                onThroughPages = onThroughPages,
                compatibilityFallback = compatibilityFallback,
                onTryReadiumAgain = onTryReadiumAgain,
                onDismiss = { displayOpen = false },
            )
        }
    }
}

@Composable
private fun ReaderPlaybackBar(state: ReaderPlaybackBarState, text: Color) {
    var dragging by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var drag by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(state.speed) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = state.onPrevious, enabled = state.enabled, modifier = Modifier.weight(1f)) { Text("‹") }
            Button(onClick = state.onPlayPause, modifier = Modifier.weight(1f)) {
                Text(if (state.playing) "Pause" else "Play")
            }
            Button(onClick = state.onNext, enabled = state.enabled, modifier = Modifier.weight(1f)) { Text("›") }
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
        TextButton(onClick = state.onOpenPlayer) {
            Text(if (state.playing) "Now playing" else "Paused")
        }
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
    onChapterReady: (index: Int, title: String, plain: String) -> Unit,
    marks: Flow<ReaderMark>,
    onWord: (chapterTitle: String, plain: String, wordStart: Int) -> Unit,
    onActivity: () -> Unit,
    scrollY: Int = 0,
    onScroll: (Int) -> Unit = {},
    onSpeakPlace: (ReaderNav.Place, PageTurn) -> Unit = { _, _ -> },
    layout: ReaderLayout = ReaderLayout.PAGED,
    chromeVisible: Boolean = true,
    onLayout: (ReaderLayout) -> Unit = {},
    onToggleChrome: () -> Unit = {},
    textPercent: Int = 100,
) {
    val chapter = reading.chapters[index.coerceIn(0, reading.chapters.lastIndex)]
    val tooLarge = chapter.html.length > 240_000
    var viewport by androidx.compose.runtime.remember { mutableIntStateOf(1) }
    var contentHeight by androidx.compose.runtime.remember { mutableIntStateOf(1) }
    var lastTurnMs by androidx.compose.runtime.remember { mutableLongStateOf(0L) }
    fun go(delta: Int, kind: PageTurn) {
        val now = android.os.SystemClock.uptimeMillis()
        if (!ReaderNav.acceptTurn(now, lastTurnMs)) return
        val place = ReaderNav.turn(index, reading.chapters.size, scrollY, viewport, contentHeight, delta) ?: return
        lastTurnMs = now
        onScroll(place.scrollY)
        onSpeakPlace(place, kind)
        onActivity()
    }
    val colorHex = "#%06X".format(textColor and 0xFFFFFF)
    val prepared by produceState<ChapterPrep.Prepared?>(
        null,
        chapter.html,
        chapter.baseDir,
        reading.contentRoot,
        transparent,
        colorHex,
    ) {
        value = if (tooLarge) {
            null
        } else withContext(Dispatchers.IO) {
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
    val css = remember(chrome.highlight, chrome.motionScale, density, textColor, textPercent) {
        ReadAloudMarks.css(
            chrome.highlight,
            ReaderPalettes.of(chrome.pageTheme),
            density,
            MotionPolicy.highlightMoveMs(chrome.motionScale),
            textPercent,
        )
    }
    val pageHtml = remember(ready?.linkedHtml, css) {
        val linked = ready?.linkedHtml ?: return@remember null
        ReadAloudMarks.page(linked, css)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (chromeVisible) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            TextButton(
                onClick = { go(-1, PageTurn.CHEVRON) },
                enabled = ReaderNav.canTurn(index, reading.chapters.size, scrollY, viewport, contentHeight, -1),
            ) { Text("‹") }
            Text(
                "${chapter.title} (${index + 1} of ${reading.chapters.size})",
                style = MaterialTheme.typography.titleMedium,
                color = Color(textColor),
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = { go(1, PageTurn.CHEVRON) },
                enabled = ReaderNav.canTurn(index, reading.chapters.size, scrollY, viewport, contentHeight, 1),
            ) { Text("›") }
            ScrollSwitch(layout, onLayout, Color(textColor))
        }
        }
        if (tooLarge) {
            Text("This section is too large to open.", modifier = Modifier.weight(1f), color = Color(textColor))
        } else if (pageHtml == null) {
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
                onMetrics = { view, height ->
                    viewport = view.coerceAtLeast(1)
                    contentHeight = height.coerceAtLeast(1)
                },
                onSwipe = { go(it, PageTurn.SWIPE) },
                resumed = chrome.resumed,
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
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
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
    onMetrics: (viewport: Int, content: Int) -> Unit = { _, _ -> },
    onSwipe: (Int) -> Unit = {},
    resumed: Boolean = true,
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
                setOnScrollChangeListener { view, _, y, _, _ ->
                    val webView = view as WebView
                    reportMetrics(webView, onMetrics)
                    if (android.os.SystemClock.uptimeMillis() < holder.ignoreScrollUntilMs) return@setOnScrollChangeListener
                    holder.appliedScroll = y
                    onScroll(y)
                    onActivity()
                }
                setOnTouchListener { _, event ->
                    when (event.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN -> {
                            holder.downX = event.x
                            holder.downY = event.y
                            false
                        }
                        android.view.MotionEvent.ACTION_UP -> {
                            val dx = event.x - holder.downX
                            val dy = event.y - holder.downY
                            val delta = ReaderNav.swipeDelta(dx)
                            if (delta != null && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f) {
                                holder.onSwipe(delta)
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                }
                holder.web = this
            }
        },
        update = { web ->
            holder.web = web
            holder.onSwipe = onSwipe
            val client = web.webViewClient as? LocalChapterClient
            client?.onWord = { offset -> onWord(chapterTitle, plain, offset) }
            if (web.tag != pageHtml) {
                web.tag = pageHtml
                client?.ready = false
                holder.appliedScroll = Int.MIN_VALUE
                web.loadDataWithBaseURL(null, pageHtml, "text/html", "utf-8", null)
            }
            if (holder.appliedScroll != scrollY) {
                holder.appliedScroll = scrollY
                holder.ignoreScrollUntilMs = android.os.SystemClock.uptimeMillis() + 300L
                web.post {
                    val y = if (scrollY == ReaderNav.SCROLL_END) {
                        val density = web.resources.displayMetrics.density
                        val max = ((web.contentHeight * density) - web.height).toInt().coerceAtLeast(0)
                        onScroll(max)
                        max
                    } else {
                        scrollY
                    }
                    web.scrollTo(0, y)
                    reportMetrics(web, onMetrics)
                }
            }
            if (resumed) web.onResume() else web.onPause()
            web.setBackgroundColor(if (transparent) AndroidColor.TRANSPARENT else pageColor)
        },
        modifier = modifier,
    )
    ChapterHighlight(marks, highlight, follow, holder)
    DisposableEffect(holder) {
        onDispose {
            holder.web?.let { web ->
                web.onPause()
                web.stopLoading()
                web.webViewClient = WebViewClient()
                (web.parent as? android.view.ViewGroup)?.removeView(web)
                web.destroy()
            }
            holder.web = null
        }
    }
}

private fun reportMetrics(web: WebView, onMetrics: (Int, Int) -> Unit) {
    val viewport = web.height.coerceAtLeast(1)
    val density = web.resources.displayMetrics.density
    val content = (web.contentHeight * density).toInt().coerceAtLeast(viewport)
    onMetrics(viewport, content)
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
    var appliedScroll: Int = Int.MIN_VALUE
    var downX: Float = 0f
    var downY: Float = 0f
    var onSwipe: (Int) -> Unit = {}
}

private const val PREP_LOG = "ChapterPrep"

@Composable
private fun PageChrome(
    title: String,
    pageLabel: String,
    notice: String?,
    playback: ReaderPlaybackBarState,
    canTurnBack: Boolean,
    canTurnForward: Boolean,
    onTurn: (Int) -> Unit,
    text: Color,
    onBack: () -> Unit,
    onDelete: (() -> Unit)?,
    onDisplay: () -> Unit = {},
    onReportProblem: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scrim = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
    Column(modifier, verticalArrangement = Arrangement.SpaceBetween) {
        Row(
            Modifier.fillMaxWidth().background(scrim).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack, modifier = Modifier.defaultMinSize(48.dp, 48.dp)) { Text("Back") }
            TextButton(
                onClick = { onTurn(-1) },
                enabled = canTurnBack,
                modifier = Modifier.defaultMinSize(48.dp, 48.dp),
            ) { Text("‹") }
            Text(
                title,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = text,
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(
                onClick = { onTurn(1) },
                enabled = canTurnForward,
                modifier = Modifier.defaultMinSize(48.dp, 48.dp),
            ) { Text("›") }
            Text(pageLabel, color = text, style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = onDisplay, modifier = Modifier.defaultMinSize(48.dp, 48.dp)) { Text("Aa") }
            TextButton(onClick = onReportProblem, modifier = Modifier.defaultMinSize(48.dp, 48.dp)) { Text("Report") }
            if (onDelete != null) {
                TextButton(onClick = onDelete, modifier = Modifier.defaultMinSize(48.dp, 48.dp)) { Text("Delete") }
            }
        }
        Column(Modifier.fillMaxWidth().background(scrim)) {
            Text(
                if (playback.playing) "Now playing" else "Paused",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                color = text,
                maxLines = 1,
            )
            if (!notice.isNullOrBlank()) {
                Text(
                    notice,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            CompactPlayback(playback, text)
        }
    }
}

@Composable
internal fun ReaderTurnArrows(
    canBack: Boolean,
    canForward: Boolean,
    onTurn: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chip = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
    val ink = MaterialTheme.colorScheme.onSurface
    Box(modifier) {
        TextButton(
            onClick = { onTurn(-1) },
            enabled = canBack,
            modifier = Modifier.align(Alignment.CenterStart).padding(4.dp)
                .defaultMinSize(48.dp, 48.dp)
                .background(chip, CircleShape),
        ) { Text("‹", color = ink, style = MaterialTheme.typography.headlineSmall) }
        TextButton(
            onClick = { onTurn(1) },
            enabled = canForward,
            modifier = Modifier.align(Alignment.CenterEnd).padding(4.dp)
                .defaultMinSize(48.dp, 48.dp)
                .background(chip, CircleShape),
        ) { Text("›", color = ink, style = MaterialTheme.typography.headlineSmall) }
    }
}

@Composable
private fun CompactPlayback(state: ReaderPlaybackBarState, text: Color) {
    var speedOpen by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(state.speed) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextButton(
            onClick = state.onPrevious,
            enabled = state.enabled,
            modifier = Modifier.weight(1f).defaultMinSize(48.dp, 48.dp),
        ) { Text("‹") }
        TextButton(
            onClick = state.onPlayPause,
            modifier = Modifier.weight(1f).defaultMinSize(48.dp, 48.dp),
        ) { Text(if (state.playing) "Pause" else "Play") }
        TextButton(
            onClick = state.onNext,
            enabled = state.enabled,
            modifier = Modifier.weight(1f).defaultMinSize(48.dp, 48.dp),
        ) { Text("›") }
        Box {
            TextButton(
                onClick = { drag = state.speed; speedOpen = true },
                modifier = Modifier.defaultMinSize(48.dp, 48.dp),
            ) { Text("${"%.2f".format(state.speed)}×") }
            DropdownMenu(expanded = speedOpen, onDismissRequest = { speedOpen = false }) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Speed ${"%.2f".format(drag)}×", color = text)
                    Slider(
                        value = drag,
                        onValueChange = { drag = it },
                        onValueChangeFinished = { state.onSpeed(drag) },
                        valueRange = 0.5f..2f,
                        modifier = Modifier.defaultMinSize(minWidth = 160.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PageReader(
    index: Int,
    count: Int,
    zoom: Float,
    modifier: Modifier,
    onLoadPage: suspend (index: Int, widthPx: Int) -> Bitmap?,
    onLoadLayout: suspend (index: Int) -> PageLayout? = { null },
    spokenText: String = "",
    onWord: (String, Int) -> Unit = { _, _ -> },
    highlightOffset: Int = 0,
    highlight: Color = Color.Unspecified,
    highlightStyle: HighlightStyle = HighlightStyle.PILL,
    tintSentence: Boolean = false,
    highlightLine: Boolean = false,
    throughArt: Boolean = false,
    pageDark: Boolean = false,
    speaking: Boolean = false,
    voiceFollow: ReaderSession.VoiceFollow = ReaderSession.VoiceFollow.FOLLOWING,
    onRejoinVoice: () -> Unit = {},
    onZoom: (Float) -> Unit,
    onToggleChrome: () -> Unit,
    onTurn: (Int) -> Unit,
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val safe = index.coerceIn(0, (count - 1).coerceAtLeast(0))
    var widthPx by remember { mutableIntStateOf(0) }
    var heightPx by remember { mutableIntStateOf(0) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pageFailed by remember { mutableStateOf(false) }
    val drawTicket = remember { mutableIntStateOf(0) }
    var pageLayout by remember { mutableStateOf<PageLayout?>(null) }
    var laidPage by remember { mutableIntStateOf(-1) }
    var pan by remember(safe) { mutableStateOf(Offset.Zero) }
    val currentZoom by rememberUpdatedState(zoom)
    var lastTurnMs by remember { mutableLongStateOf(0L) }
    var lastTapMs by remember { mutableLongStateOf(0L) }
    val bucket = PageZoom.bucket(zoom)
    LaunchedEffect(safe, widthPx, bucket, count) {
        val width = PageZoom.renderWidth(widthPx, bucket.toFloat())
        if (widthPx <= 0 || count <= 0) return@LaunchedEffect
        val mine = drawTicket.intValue + 1
        drawTicket.intValue = mine
        var loaded: Bitmap? = null
        repeat(PageDraw.ATTEMPTS) {
            if (drawTicket.intValue != mine || loaded != null) return@repeat
            loaded = kotlinx.coroutines.withTimeoutOrNull(PageDraw.ATTEMPT_MS) {
                onLoadPage(safe, width)
            }
        }
        // A finished bitmap is applied even when this effect was cancelled by the
        // text re-extract. Dropping it left the page on "Loading page…".
        if (drawTicket.intValue == mine) {
            bitmap = loaded
            pageFailed = loaded == null
        }
        for (neighbor in app.ebook.core.formats.cache.PageWindow.prefetch(safe, count)) {
            if (!isActive) return@LaunchedEffect
            onLoadPage(neighbor, width)
        }
        onLoadPage(safe, width)
    }
    LaunchedEffect(safe) {
        val layout = onLoadLayout(safe)
        if (!isActive) return@LaunchedEffect
        pageLayout = layout
        laidPage = safe
    }
    fun go(delta: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        if (!ReaderNav.acceptTurn(now, lastTurnMs)) return
        if (ReaderNav.step(safe, count, delta) == null) return
        lastTurnMs = now
        pan = Offset.Zero
        onTurn(delta)
    }
    val image = bitmap
    val tapBitmap = androidx.compose.runtime.rememberUpdatedState(bitmap)
    val tapLayout = androidx.compose.runtime.rememberUpdatedState(pageLayout)
    val tapPan = androidx.compose.runtime.rememberUpdatedState(pan)
    Box(
        modifier
            .onSizeChanged {
                widthPx = it.width
                heightPx = it.height
            }
            .pointerInput(safe, count) {
                detectTransformGestures { centroid, panChange, zoomChange, _ ->
                    val current = currentZoom
                    val next = PageZoom.clamp(current * zoomChange)
                    val aspect = bitmap?.let { image ->
                        val fitted = PageTap.frame(
                            widthPx.toFloat(),
                            heightPx.toFloat().coerceAtLeast(1f),
                            image.width,
                            image.height,
                            0f,
                        )
                        if (fitted != null && fitted.width > 0f) fitted.height / fitted.width
                        else if (image.width > 0) image.height.toFloat() / image.width
                        else 1.4f
                    } ?: 1.4f
                    val moved = PageZoom.zoomAbout(
                        current,
                        next,
                        pan.x,
                        pan.y,
                        centroid.x,
                        centroid.y,
                        panChange.x,
                        panChange.y,
                    )
                    val contentW = widthPx * next
                    val contentH = widthPx * aspect * next
                    val clamped = PageZoom.clampPan(
                        moved.x,
                        moved.y,
                        widthPx.toFloat(),
                        heightPx.toFloat(),
                        contentW,
                        contentH,
                    )
                    pan = Offset(clamped.x, clamped.y)
                    if (next != current) onZoom(next)
                }
            }
            .pointerInput(safe, count, zoom, topInset, widthPx, heightPx) {
                // Initial pass so a transform gesture cannot swallow the tap.
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
                    val origin = down.position
                    var tap = true
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.positionChange().getDistance() > slop ||
                            (change.position - origin).getDistance() > slop
                        ) {
                            tap = false
                        }
                        if (!change.pressed) {
                            if (tap && event.changes.size == 1) {
                                val imageNow = tapBitmap.value
                                val layoutNow = tapLayout.value?.takeIf { it.text.isNotEmpty() }
                                val fractions = if (imageNow == null) {
                                    null
                                } else {
                                    PageTap.fractions(
                                        origin.x,
                                        origin.y,
                                        size.width.toFloat(),
                                        imageNow.width,
                                        imageNow.height,
                                        zoom,
                                        tapPan.value.x,
                                        tapPan.value.y,
                                        viewHeight = size.height.toFloat(),
                                        topInset = topInset.toPx(),
                                    )
                                }
                                val pageText = layoutNow?.text.orEmpty().ifBlank { spokenText }
                                val word = fractions?.let { (x, y) ->
                                    val boxes = layoutNow?.words.orEmpty()
                                    if (boxes.isNotEmpty()) {
                                        PageTap.wordStart(boxes, x, y)
                                    } else {
                                        layoutNow?.let { PageTap.wordOnLine(it.text, it.lines, x, y) }
                                    }
                                }
                                val now = android.os.SystemClock.uptimeMillis()
                                val sample = layoutNow?.words?.firstOrNull()
                                ebookTts(
                                    "page-tap x=${origin.x.toInt()} y=${origin.y.toInt()} " +
                                        "fx=${fractions?.first} fy=${fractions?.second} word=${word ?: "none"} " +
                                        "boxes=${layoutNow?.words?.size ?: 0} lines=${layoutNow?.lines?.size ?: 0} " +
                                        "image=${imageNow?.width}x${imageNow?.height} " +
                                        "src=${app.ebook.core.formats.PageExtractLog.source} " +
                                        "cache=${app.ebook.core.formats.PageExtractLog.cache} " +
                                        "rawTop=${app.ebook.core.formats.PageExtractLog.rawTop} " +
                                        "pageH=${app.ebook.core.formats.PageExtractLog.pageHeight} " +
                                        "media=${app.ebook.core.formats.PageExtractLog.media} " +
                                        "crop=${app.ebook.core.formats.PageExtractLog.crop} " +
                                        "tops=${app.ebook.core.formats.PageExtractLog.lineTops} " +
                                        "ink=${app.ebook.core.formats.PageExtractLog.inkBands} " +
                                        "first=${sample?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "none"}",
                                )
                                if (now - lastTapMs < 300L) {
                                    pan = Offset.Zero
                                    onZoom(PageZoom.doubleTap(zoom))
                                } else if (word != null && pageText.isNotEmpty()) {
                                    onWord(pageText, word)
                                } else {
                                    onToggleChrome()
                                }
                                lastTapMs = now
                            }
                            break
                        }
                    }
                }
            }
            .pointerInput(safe, count, zoom) {
                if (zoom > 1.05f) return@pointerInput
                var drag = 0f
                detectHorizontalDragGestures(
                    onDragStart = { _ -> drag = 0f },
                    onHorizontalDrag = { _, amount -> drag += amount },
                    onDragEnd = {
                        val delta = ReaderNav.swipeDelta(drag)
                        if (delta != null) go(delta)
                        drag = 0f
                    },
                )
            },
    ) {
        if (image != null && !image.isRecycled && !pageFailed) {
            val layout = pageLayout?.takeIf { it.text.isNotEmpty() && laidPage == safe }
            val pageText = layout?.text.orEmpty()
            val layoutOffset = if (layout == null) {
                highlightOffset
            } else {
                PageSpeechOffset.onPage(layout.text, spokenText, highlightOffset)
            }
            val sentences = DisplayText.sentences(pageText)
            val plan = if (pageText.isEmpty()) emptyList() else DecorationPlanner.plan(
                pageText,
                layoutOffset,
                sentences,
                lineBand = true,
                wordMark = highlightStyle != HighlightStyle.OFF,
            )
            val wordRange = plan.firstOrNull { it.kind == DecorationKind.WORD }?.range
            val lineRange = plan.firstOrNull { it.kind == DecorationKind.LINE }?.range
            val sentenceRange = plan.firstOrNull { it.kind == DecorationKind.SENTENCE }?.range
            val bands = if (layout == null || sentenceRange == null) null else layout.bands(layoutOffset, listOf(sentenceRange))
            val wordBoxes = if (layout == null || wordRange == null) emptyList() else layout.words.filter { it.overlaps(wordRange) }
            val lineBox = if (layout == null || lineRange == null) null else layout.lines.firstOrNull { it.overlaps(lineRange) }
            val pageColor = if (pageDark) Color.Black else Color.White
            val density = androidx.compose.ui.platform.LocalDensity.current
            val insetPx = with(density) { topInset.toPx() }
            val fitted = PageTap.frame(
                widthPx.toFloat().coerceAtLeast(1f),
                heightPx.toFloat().coerceAtLeast(1f),
                image.width,
                image.height,
                insetPx,
            )
            Box(
                Modifier
                    .offset {
                        androidx.compose.ui.unit.IntOffset(
                            (fitted?.left ?: 0f).toInt(),
                            (fitted?.top ?: insetPx).toInt(),
                        )
                    }
                    .then(
                        if (fitted != null) {
                            with(density) { Modifier.size(fitted.width.toDp(), fitted.height.toDp()) }
                        } else {
                            Modifier.fillMaxWidth()
                        },
                    )
                    .background(pageColor)
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.x
                        translationY = pan.y
                        transformOrigin = TransformOrigin(0f, 0f)
                    },
            ) {
                if (throughArt) {
                    Canvas(Modifier.fillMaxSize()) {
                        // An opaque page. Multiply/Screen let the decorative art tint the letters.
                        drawRect(pageColor)
                        drawImage(
                            image.asImageBitmap(),
                            dstSize = androidx.compose.ui.unit.IntSize(
                                size.width.toInt().coerceAtLeast(1),
                                size.height.toInt().coerceAtLeast(1),
                            ),
                            blendMode = androidx.compose.ui.graphics.BlendMode.SrcOver,
                        )
                    }
                } else {
                    Image(
                        bitmap = image.asImageBitmap(),
                        contentDescription = "Page ${safe + 1}",
                        contentScale = ContentScale.FillBounds,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (layout != null && highlight != Color.Unspecified &&
                    (highlightStyle != HighlightStyle.OFF || tintSentence || highlightLine)
                ) {
                    Canvas(Modifier.matchParentSize()) {
                        if (tintSentence && bands != null) {
                            val sentence = highlight.copy(alpha = 0.28f)
                            for (span in bands.sentence) drawPageSpan(span, sentence)
                        }
                        if (highlightLine && lineBox != null) {
                            drawPageSpan(lineBox, highlight.copy(alpha = 0.45f))
                        }
                        val mark = highlight.copy(alpha = if (highlightStyle == HighlightStyle.PILL) 0.72f else 1f)
                        for (span in wordBoxes) {
                            when (highlightStyle) {
                                HighlightStyle.PILL -> drawPagePill(span, mark)
                                HighlightStyle.UNDERLINE -> drawPageUnderline(span, mark)
                                HighlightStyle.OFF -> Unit
                            }
                        }
                    }
                }
            }
        } else {
            Text(
                if (pageFailed) "Page ${safe + 1} could not be drawn." else "Loading page…",
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        if (ReaderSession.showBackToVoice(voiceFollow, speaking)) {
            TextButton(
                onClick = onRejoinVoice,
                modifier = Modifier.align(Alignment.Center),
            ) { Text("Back to voice") }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPagePill(
    span: app.ebook.core.formats.PageSpan,
    color: Color,
) {
    val width = ((span.right - span.left) * size.width).coerceAtLeast(0f)
    val height = ((span.bottom - span.top) * size.height).coerceAtLeast(0f)
    drawRoundRect(
        color = color,
        topLeft = Offset(span.left * size.width, span.top * size.height),
        size = Size(width, height),
        cornerRadius = CornerRadius(height / 2f, height / 2f),
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPageUnderline(
    span: app.ebook.core.formats.PageSpan,
    color: Color,
) {
    val width = ((span.right - span.left) * size.width).coerceAtLeast(0f)
    val stroke = (size.height * 0.012f).coerceAtLeast(3f)
    val bottom = span.bottom * size.height
    drawRect(
        color = color,
        topLeft = Offset(span.left * size.width, (bottom - stroke).coerceAtLeast(0f)),
        size = Size(width, stroke),
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPageSpan(
    span: app.ebook.core.formats.PageSpan,
    color: Color,
) {
    val width = ((span.right - span.left) * size.width).coerceAtLeast(0f)
    val height = ((span.bottom - span.top) * size.height).coerceAtLeast(0f)
    drawRect(
        color = color,
        topLeft = Offset(span.left * size.width, span.top * size.height),
        size = Size(width, height),
    )
}

@Composable
private fun ScrollSwitch(layout: ReaderLayout, onLayout: (ReaderLayout) -> Unit, text: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Scroll", color = text, style = MaterialTheme.typography.labelLarge)
        Switch(
            checked = layout == ReaderLayout.SCROLL,
            onCheckedChange = { onLayout(if (it) ReaderLayout.SCROLL else ReaderLayout.PAGED) },
        )
    }
}

private class LocalChapterClient(var onWord: (Int) -> Unit) : WebViewClient() {
    var ready: Boolean = false
    var pendingJs: String? = null

    override fun onPageFinished(view: WebView?, url: String?) {
        ready = true
        pendingJs?.let { script -> view?.evaluateJavascript(script, null) }
    }

    override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
        android.util.Log.e(
            "EbookTts",
            "webview-render-gone didCrash=${detail.didCrash()} priority=${detail.rendererPriorityAtExit()}",
        )
        ready = false
        view.post { runCatching { view.reload() } }
        return true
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
