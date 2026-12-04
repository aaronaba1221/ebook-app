// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.HighlightStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import app.ebook.core.model.Locator
import app.ebook.ui.theme.PageTheme
import app.ebook.ui.theme.ReaderPalettes
import java.io.File
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.shared.publication.services.content.Content

private const val READIUM_TAG = "readium-epub"
private const val WORD_GROUP = "tts-word"
private const val SENTENCE_GROUP = "tts-sentence"
private const val LINE_GROUP = "tts-line"

/**
 * EPUB navigator spike. Paginated unless [scroll] is on. Themes come from [theme].
 * The spoken string is the content iterator's text. Page turns are the side arrows
 * and the navigator's own swipe. A tap does not turn the page.
 */
@Composable
fun ReadiumEpub(
    file: File,
    initial: Locator,
    theme: PageTheme,
    scroll: Boolean,
    onReady: (String) -> Unit,
    onMoved: (Locator) -> Unit,
    onTurned: (Locator, String) -> Unit,
    onFailure: (String, Boolean) -> Unit,
    onWord: (String, Int) -> Unit = { _, _ -> },
    anchor: ReaderAnchor? = null,
    onVisible: (String, Int, Int) -> Unit = { _, _, _ -> },
    visibleToken: () -> Int = { 0 },
    highlightOffset: Int = 0,
    highlight: HighlightSettings = HighlightSettings(),
    voiceFollow: ReaderSession.VoiceFollow = ReaderSession.VoiceFollow.FOLLOWING,
    onRejoinVoice: () -> Unit = {},
    artBehind: Boolean = false,
    textPercent: Int = 100,
    narrationEnded: Boolean = false,
    onNarrationChapter: (String, String) -> Unit = { _, _ -> },
    continueReading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val appContext = context.applicationContext
    if (activity == null) {
        Text("The Readium navigator needs a fragment host.")
        return
    }
    var status by remember(file.absolutePath) { mutableStateOf("Opening…") }
    var publication by remember(file.absolutePath) { mutableStateOf<org.readium.r2.shared.publication.Publication?>(null) }
    var spans by remember(file.absolutePath) { mutableStateOf<List<ReadiumSpan>>(emptyList()) }
    val containerId = remember { View.generateViewId() }
    var host by remember { mutableStateOf<FragmentContainerView?>(null) }
    var fragment by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    var userMoved by remember { mutableStateOf(false) }
    var suppressTurnUntil by remember { mutableLongStateOf(0L) }
    var following by remember { mutableStateOf(false) }
    var narration by remember(file.absolutePath) { mutableStateOf<SpineNarration?>(null) }
    var narrationStep by remember(file.absolutePath) { mutableIntStateOf(0) }
    var consumedStep by remember(file.absolutePath) { mutableIntStateOf(0) }
    var followedHref by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var scrolledLine by remember(file.absolutePath) { mutableStateOf<IntRange?>(null) }
    var latestLocator by remember(file.absolutePath) { mutableStateOf(initial) }
    var arrowUntil by remember { mutableLongStateOf(0L) }

    LaunchedEffect(file.absolutePath) {
        val held = ReadiumRestore.publication?.takeIf { ReadiumRestore.path == file.absolutePath }
        val openedPublication = if (held != null) {
            held
        } else {
            if (ReadiumRestore.path != null) ReadiumRestore.release()
            when (val opened = ReadiumBooks.open(appContext, file)) {
                is ReadiumBooks.Opened.Refused -> {
                    status = opened.message
                    onFailure(opened.message, opened.restricted)
                    null
                }
                is ReadiumBooks.Opened.Ready -> {
                    ReadiumRestore.hold(file.absolutePath, opened.publication)
                    opened.publication
                }
            }
        }
        if (openedPublication == null) return@LaunchedEffect
        val pull = ReadiumNarration.source(openedPublication)
        val stream = SpineNarration(
            pull,
            lookAhead = SpineNarration.LOOK_AHEAD,
            reopen = { ReadiumNarration.source(openedPublication) },
        )
        val first = stream.start()
        narration = stream
        spans = first?.spans.orEmpty()
        onReady(first?.text.orEmpty())
        publication = openedPublication
        status = ""
    }

    val current = publication
    if (current == null) {
        if (status.isNotEmpty()) Text(status, modifier = modifier)
        return
    }
    val scheduleVisible = remember {
        mutableStateOf<(EpubNavigatorFragment) -> Unit>({ })
    }
    val tapScope = rememberCoroutineScope()

    Box(modifier) {
        AndroidView(
            factory = { ctx ->
                FragmentContainerView(ctx).apply {
                    id = containerId
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    host = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (voiceFollow == ReaderSession.VoiceFollow.DETACHED) {
            androidx.compose.material3.TextButton(
                onClick = onRejoinVoice,
                modifier = Modifier.align(Alignment.Center),
            ) { Text("Back to voice") }
        }
        ReaderTurnArrows(
            canBack = true,
            canForward = true,
            onTurn = { delta ->
                val nav = fragment
                arrowUntil = android.os.SystemClock.uptimeMillis() + 1_500L
                tapScope.launch {
                    val stayed = if (scroll && nav != null) scrollWithinChapter(nav, delta > 0) else false
                    if (!stayed) {
                        userMoved = true
                        if (delta < 0) {
                            nav?.goBackward(animated = false)
                            if (scroll && nav != null) {
                                kotlinx.coroutines.delay(350)
                                runCatching { nav.evaluateJavascript(ViewportScroll.toEndScript()) }
                            }
                        } else {
                            nav?.goForward(animated = true)
                        }
                    }
                    if (nav != null) scheduleVisible.value(nav)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }

    LaunchedEffect(current, host) {
        val view = host ?: return@LaunchedEffect
        val fm = activity.supportFragmentManager
        val restored = fm.findFragmentByTag(READIUM_TAG) as? EpubNavigatorFragment
        if (restored != null) {
            fragment = restored
            return@LaunchedEffect
        }
        val factory = EpubNavigatorFactory(current)
        val created = factory.createFragmentFactory(
            initialLocator = initial.toReadium(),
            initialPreferences = ReadiumThemes.preferences(theme, scroll, artBehind, textPercent),
        )
        ReadiumRestore.rememberFactory(created)
        fm.fragmentFactory = created
        runCatching {
            fm.commitNow {
                setReorderingAllowed(true)
                replace(view.id, EpubNavigatorFragment::class.java, null, READIUM_TAG)
            }
        }.onFailure { error ->
            onFailure(error.message ?: "The navigator could not be attached.", false)
            return@LaunchedEffect
        }
        fragment = fm.findFragmentByTag(READIUM_TAG) as? EpubNavigatorFragment
    }

    LaunchedEffect(fragment, theme, scroll, artBehind, textPercent) {
        val nav = fragment ?: return@LaunchedEffect
        // Scroll mode often never emits a new locator, so latestLocator can still
        // be the cover. Capture the element on screen before the layout rebuilds.
        val captured = runCatching { nav.firstVisibleElementLocator() }.getOrNull()
        nav.submitPreferences(ReadiumThemes.preferences(theme, scroll, artBehind, textPercent))
        if (artBehind) nav.view?.let { clearReaderBackground(it) }
        val target = captured ?: latestLocator.toReadium()
        if (target != null) nav.go(target, false)
    }

    val tapSpans = rememberUpdatedState(spans)
    val tapOffset = rememberUpdatedState(highlightOffset)
    val chapterNow = remember(file.absolutePath) { mutableStateOf("") }
    val reportVisible = rememberUpdatedState(onVisible)
    val tokenNow = rememberUpdatedState(visibleToken)
    val wordNow = rememberUpdatedState(onWord)
    val visibleJob = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    scheduleVisible.value = { nav ->
        visibleJob.value?.cancel()
        val token = tokenNow.value()
        visibleJob.value = tapScope.launch {
            kotlinx.coroutines.delay(320)
            val chapter = chapterNow.value.ifBlank { ReadiumNarration.text(tapSpans.value) }
            if (chapter.isBlank()) return@launch
            val offset = readVisibleOffset(nav, chapter)
            if (offset == null) {
                ebookTts("page-start offset=none chars=${chapter.length}")
                return@launch
            }
            ebookTts("page-start offset=$offset chars=${chapter.length}")
            reportVisible.value(chapter, offset, token)
        }
    }
    DisposableEffect(fragment) {
        val nav = fragment ?: return@DisposableEffect onDispose {}
        val listener = object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                visibleJob.value?.cancel()
                suppressTurnUntil = android.os.SystemClock.uptimeMillis() + 800L
                val point = event.point
                val element = event.targetElement?.content as? Content.TextElement
                ebookTts("tap x=${point.x} y=${point.y} element=${element?.text?.take(40)}")
                tapScope.launch {
                    val chapter = chapterNow.value.ifBlank { ReadiumNarration.text(tapSpans.value) }
                    val found = resolveTap(nav, point.x, point.y, chapter, tapOffset.value)
                    ebookTts("tap-word word=${found?.first?.take(40)} offset=${found?.second}")
                    if (found != null) wordNow.value(chapter, found.second)
                }
                return true
            }

            override fun onDrag(event: org.readium.r2.navigator.input.DragEvent): Boolean {
                scheduleVisible.value(nav)
                return false
            }
        }
        val decoration = object : DecorableNavigator.Listener {
            override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
                val quote = event.decoration.locator.text.highlight
                val point = event.point
                ebookTts("decoration-tap group=${event.group} quote=${quote?.take(40)}")
                suppressTurnUntil = android.os.SystemClock.uptimeMillis() + 800L
                tapScope.launch {
                    val chapter = chapterNow.value.ifBlank { ReadiumNarration.text(tapSpans.value) }
                    val found = resolveTap(nav, point?.x ?: 0f, point?.y ?: 0f, chapter, tapOffset.value)
                    ebookTts("decoration-word word=${found?.first?.take(40)} offset=${found?.second}")
                    if (found != null) wordNow.value(chapter, found.second)
                }
                return true
            }
        }
        nav.addInputListener(listener)
        putTapListenerFirst(nav, listener)
        nav.addDecorationListener(WORD_GROUP, decoration)
        nav.addDecorationListener(SENTENCE_GROUP, decoration)
        nav.addDecorationListener(LINE_GROUP, decoration)
        anchor?.captureVisible = suspend {
            val chapter = chapterNow.value.ifBlank { ReadiumNarration.text(tapSpans.value) }
            val offset = if (chapter.isBlank()) null else readVisibleOffset(nav, chapter)
            if (chapter.isBlank() || offset == null) {
                null
            } else {
                VisibleAnchor(chapter, offset)
            }
        }
        onDispose {
            nav.removeInputListener(listener)
            nav.removeDecorationListener(decoration)
            anchor?.captureVisible = null
        }
    }

    LaunchedEffect(fragment, narration) {
        val nav = fragment ?: return@LaunchedEffect
        val stream = narration ?: return@LaunchedEffect
        var seen = false
        nav.currentLocator.collect { raw ->
            val ours = raw.toOurs() ?: return@collect
            latestLocator = ours
            val chapter = stream.focus(ours.href)
            if (chapter != null) spans = chapter.spans
            val spoken = chapter?.text ?: ReadiumNarration.text(spans)
            if (spoken.isNotBlank()) chapterNow.value = spoken
            val now = android.os.SystemClock.uptimeMillis()
            val turn = LocatorTurns.isPageTurn(
                firstEvent = !seen,
                suppressed = now < suppressTurnUntil,
                userMoved = userMoved,
                arrow = now < arrowUntil,
                following = following,
                scroll = scroll,
            )
            seen = true
            if (turn) {
                userMoved = false
                arrowUntil = 0L
                following = false
                onTurned(ours, spoken)
                publishVisible(tapScope, nav, spoken, tokenNow.value(), reportVisible.value)
            } else {
                if (following) following = false
                onMoved(ours)
            }
        }
    }

    LaunchedEffect(narrationEnded) {
        if (narrationEnded) narrationStep++
    }
    LaunchedEffect(narrationStep, voiceFollow, narration, continueReading) {
        if (narrationStep == 0 || narrationStep == consumedStep) return@LaunchedEffect
        val intoNext = SentenceWindow.advance(
            sentenceIndex = 0,
            sentenceCount = 1,
            chapterIndex = 0,
            chapterCount = 2,
            continueReading = continueReading,
        )?.newChapter == true
        if (!intoNext) {
            consumedStep = narrationStep
            return@LaunchedEffect
        }
        val next = narration?.advance()
        consumedStep = narrationStep
        if (next == null || next.text.isBlank()) return@LaunchedEffect
        spans = next.spans
        val href = next.spans.firstOrNull()?.locator?.href?.toString()?.substringBefore('#') ?: next.id
        onNarrationChapter(next.text, href)
    }

    LaunchedEffect(fragment, spans, highlightOffset, voiceFollow) {
        val nav = fragment ?: return@LaunchedEffect
        if (voiceFollow != ReaderSession.VoiceFollow.FOLLOWING || spans.isEmpty()) return@LaunchedEffect
        val span = spans.firstOrNull { highlightOffset in it.range } ?: return@LaunchedEffect
        val href = span.locator.href.toString()
        // A pause can report offset 0 on the chapter already on screen.
        // Following that jumps the viewport to the start. A new resource still moves.
        val sameResource = href.substringBefore('#') == followedHref?.substringBefore('#')
        if (highlightOffset <= 1 && sameResource) return@LaunchedEffect
        if (href == followedHref) return@LaunchedEffect
        followedHref = href
        following = true
        nav.go(span.locator, false)
    }

    val liveSpans = rememberUpdatedState(spans)
    val liveOffset = rememberUpdatedState(highlightOffset)
    LaunchedEffect(fragment, theme, highlight, scroll) {
        val nav = fragment ?: return@LaunchedEffect
        val gate = DecorationApplicator()
        snapshotFlow { liveSpans.value to liveOffset.value }
            .collect { (spansNow, offset) ->
                if (!coroutineContext.isActive || spansNow.isEmpty()) return@collect
                val text = ReadiumNarration.text(spansNow)
                val colors = ReaderPalettes.of(theme)
                val here = spansNow.firstOrNull { offset in it.range }
                val plan = DecorationPlanner.plan(
                    text,
                    offset,
                    DisplayText.sentences(text),
                    lineBand = highlight.highlightLine,
                    wordMark = highlight.style != HighlightStyle.OFF,
                    limit = here?.range,
                )
                if (!coroutineContext.isActive) return@collect
                gate.apply(WORD_GROUP, styled(spansNow, plan, DecorationKind.WORD, highlight, colors.readerHighlight)) {
                    nav.applyDecorations(it, WORD_GROUP)
                }
                if (!coroutineContext.isActive) return@collect
                gate.apply(
                    SENTENCE_GROUP,
                    if (highlight.tintCurrentSentence) {
                        styled(spansNow, plan, DecorationKind.SENTENCE, highlight, colors.readerHighlight)
                    } else {
                        emptyList()
                    },
                ) { nav.applyDecorations(it, SENTENCE_GROUP) }
                if (!coroutineContext.isActive) return@collect
                gate.apply(
                    LINE_GROUP,
                    if (highlight.highlightLine) {
                        styled(spansNow, plan, DecorationKind.LINE, highlight, colors.readerHighlight)
                    } else {
                        emptyList()
                    },
                ) { nav.applyDecorations(it, LINE_GROUP) }
                val spoken = plan.firstOrNull { it.kind == DecorationKind.SENTENCE }?.range
                    ?: plan.firstOrNull { it.kind == DecorationKind.WORD }?.range
                if (spoken != null && SpokenFollow.moveViewport(scroll, scrolledLine, spoken) && here != null) {
                    scrolledLine = spoken
                    following = true
                    nav.go(narrowed(here, spoken), false)
                }
            }
    }

    DisposableEffect(current) {
        onDispose {
            // Rotation recreates the activity. The fragment is restored from
            // the factory installed before super.onCreate, so leave it in place.
            if (activity.isChangingConfigurations) return@onDispose
            val fm = activity.supportFragmentManager
            fm.findFragmentByTag(READIUM_TAG)?.let { existing ->
                runCatching {
                    fm.commitNow { remove(existing) }
                }
            }
            fm.fragmentFactory = androidx.fragment.app.FragmentFactory()
            if (!ReadiumRestore.release()) current.close()
            fragment = null
        }
    }
}

private suspend fun resolveTap(
    nav: EpubNavigatorFragment,
    x: Float,
    y: Float,
    chapter: String,
    near: Int,
): Pair<String, Int>? {
    val script = runCatching { nav.evaluateJavascript(WordTap.caretScript(x, y)) }.getOrNull()
    val hit = WordTap.parseTapHit(script) ?: return null
    val offset = WordTap.locate(chapter, hit.context, hit.indexInContext, near) ?: return null
    return hit.word to offset
}

/** Scroll one viewport. True when the chapter did not have to change. */
private suspend fun scrollWithinChapter(nav: EpubNavigatorFragment, forward: Boolean): Boolean {
    val raw = runCatching { nav.evaluateJavascript(ViewportScroll.script(forward)) }.getOrNull()
    return WordTap.parseScriptResult(raw) == "page"
}

private fun putTapListenerFirst(nav: EpubNavigatorFragment, listener: InputListener) {
    runCatching {
        val compositeField = nav.javaClass.getDeclaredField("inputListener")
        compositeField.isAccessible = true
        val composite = compositeField.get(nav) ?: return
        val listField = composite.javaClass.getDeclaredField("listeners")
        listField.isAccessible = true
        val list = listField.get(composite) as? MutableList<*> ?: return
        list.remove(listener)
        @Suppress("UNCHECKED_CAST")
        (list as MutableList<Any>).add(0, listener)
        ebookTts("tap-listener-order first")
    }.onFailure { error ->
        ebookTts("tap-listener-order ${error.javaClass.simpleName}: ${error.message}")
    }
}

private fun publishVisible(
    scope: kotlinx.coroutines.CoroutineScope,
    nav: EpubNavigatorFragment,
    chapter: String,
    token: Int,
    onVisible: (String, Int, Int) -> Unit,
) {
    if (chapter.isBlank()) return
    scope.launch {
        val offset = readVisibleOffset(nav, chapter) ?: run {
            ebookTts("page-start offset=none chars=${chapter.length}")
            return@launch
        }
        ebookTts("page-start offset=$offset chars=${chapter.length}")
        onVisible(chapter, offset, token)
    }
}

private suspend fun readVisibleOffset(nav: EpubNavigatorFragment, chapter: String): Int? {
    val located = runCatching { nav.firstVisibleElementLocator() }.getOrNull()?.toOurs()
    val raw = runCatching { nav.evaluateJavascript(WordTap.firstVisibleScript()) }.getOrNull()
    val hit = WordTap.parseTapHit(raw)
    val near = located?.progression?.let { (it.coerceIn(0.0, 1.0) * chapter.length).toInt() } ?: (chapter.length / 2)
    val fromWord = hit?.let { WordTap.locate(chapter, it.context, it.indexInContext, near) }
    val snippet = hit?.word ?: WordTap.parseScriptResult(raw)
    val offset = fromWord ?: snippet?.let { VisiblePage.start(chapter, located?.progression, null, it) }
    ebookTts(
        "visible-resolve offset=${offset ?: "none"} progression=${located?.progression} " +
            "highlight=${snippet?.take(40)}",
    )
    return offset
}

private fun clearReaderBackground(view: View, schedule: Boolean = true) {
    view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    if (view is android.webkit.WebView) {
        view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }
    if (view is android.view.ViewGroup) {
        for (index in 0 until view.childCount) {
            clearReaderBackground(view.getChildAt(index), schedule = false)
        }
    }
    if (schedule) {
        view.post { clearReaderBackground(view, schedule = false) }
    }
}

private fun styled(
    spans: List<ReadiumSpan>,
    planned: List<PlannedDecoration>,
    kind: DecorationKind,
    settings: HighlightSettings,
    color: Int,
): List<Decoration> {
    val items = planned.filter { it.kind == kind }
    val style = when (kind) {
        DecorationKind.WORD -> when (settings.style) {
            HighlightStyle.PILL -> Decoration.Style.Highlight(tint = withAlpha(color, 0.72f), isActive = true)
            HighlightStyle.UNDERLINE -> Decoration.Style.Underline(tint = color, isActive = true)
            HighlightStyle.OFF -> return emptyList()
        }
        DecorationKind.SENTENCE -> Decoration.Style.Highlight(tint = withAlpha(color, 0.28f))
        DecorationKind.LINE -> Decoration.Style.Underline(tint = color, isActive = true)
    }
    return decorations(spans, items, style)
}

private fun decorations(
    spans: List<ReadiumSpan>,
    planned: List<PlannedDecoration>,
    style: Decoration.Style,
): List<Decoration> {
    val out = ArrayList<Decoration>()
    for (item in planned) {
        spans.forEachIndexed { index, span ->
            val itemEnd = item.range.last + 1
            val spanEnd = span.range.last + 1
            if (span.range.first >= itemEnd || item.range.first >= spanEnd) return@forEachIndexed
            out += Decoration(
                id = "${item.id}-$index",
                locator = narrowed(span, item.range),
                style = style,
            )
        }
    }
    return out
}

private fun narrowed(span: ReadiumSpan, range: IntRange): org.readium.r2.shared.publication.Locator {
    val quote = DecorationPlanner.quote(span.text, span.range, range) ?: return span.locator
    return span.locator.copy(
        text = org.readium.r2.shared.publication.Locator.Text(
            before = quote.before,
            highlight = quote.highlight,
            after = quote.after,
        ),
    )
}

private fun withAlpha(color: Int, alpha: Float): Int {
    val a = (alpha * 255f).toInt().coerceIn(0, 255)
    return (color and 0x00FFFFFF) or (a shl 24)
}
