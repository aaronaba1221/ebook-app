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
    val containerId = remember { ReadiumRestore.containerId() }
    var host by remember { mutableStateOf<FragmentContainerView?>(null) }
    var fragment by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    var userMoved by remember { mutableStateOf(false) }
    var suppressTurnUntil by remember { mutableLongStateOf(0L) }
    var following by remember { mutableStateOf(false) }
    var narration by remember(file.absolutePath) { mutableStateOf<SpineNarration?>(null) }
    var narrationStep by remember(file.absolutePath) { mutableIntStateOf(0) }
    var consumedStep by remember(file.absolutePath) { mutableIntStateOf(0) }
    var followedHref by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var appliedResume by remember(file.absolutePath) { mutableStateOf(false) }
    var scrolledLine by remember(file.absolutePath) { mutableStateOf<IntRange?>(null) }
    var latestLocator by remember(file.absolutePath) { mutableStateOf(initial) }
    var arrowUntil by remember { mutableLongStateOf(0L) }
    var allowHrefUntil by remember { mutableLongStateOf(0L) }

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
                val now = android.os.SystemClock.uptimeMillis()
                arrowUntil = now + 1_500L
                allowHrefUntil = now + 1_500L
                tapScope.launch {
                    val stayed = if (scroll && nav != null) scrollWithinChapter(nav, delta > 0) else false
                    if (!stayed) {
                        userMoved = true
                        if (delta < 0) {
                            nav?.goBackward(animated = false)
                            if (nav != null) {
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

    val opening = run {
        val first = current.readingOrder.firstOrNull()?.href?.toString()
        if (first.isNullOrBlank() || !ResourceRef.isSynthetic(initial.href)) initial else initial.copy(href = first)
    }
    LaunchedEffect(current, host) {
        val view = host ?: return@LaunchedEffect
        val fm = activity.supportFragmentManager
        val restored = fm.findFragmentByTag(READIUM_TAG) as? EpubNavigatorFragment
        val parentId = (restored?.view?.parent as? android.view.View)?.id ?: -1
        val attached = restored?.view?.isAttachedToWindow == true && restored.view?.parent === view
        val sameBook = ReadiumRestore.fragmentPath == file.absolutePath
        if (restored != null && sameBook && NavigatorAttach.reuse(parentId, view.id, attached)) {
            fragment = restored
            if (ResumePlace.awayFromStart(initial.charOffset(), initial.progression)) {
                opening.toReadium()?.let { runCatching { restored.go(it, false) } }
            }
            return@LaunchedEffect
        }
        if (restored != null) {
            runCatching { fm.commitNow { remove(restored) } }
        }
        val factory = EpubNavigatorFactory(current)
        val created = factory.createFragmentFactory(
            initialLocator = opening.toReadium(),
            initialPreferences = ReadiumThemes.preferences(theme, scroll, artBehind, textPercent),
        )
        ReadiumRestore.rememberFactory(created)
        ReadiumRestore.fragmentPath = file.absolutePath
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
        val opened = fragment
        if (opened != null && ResumePlace.awayFromStart(initial.charOffset(), initial.progression)) {
            opening.toReadium()?.let { runCatching { opened.go(it, false) } }
        }
    }

    LaunchedEffect(fragment, theme, scroll, artBehind, textPercent) {
        val nav = fragment ?: return@LaunchedEffect
        // Scroll mode often never emits a new locator, so latestLocator can still
        // be the cover. Capture the element on screen before the layout rebuilds.
        val captured = runCatching { nav.firstVisibleElementLocator() }.getOrNull()
        nav.submitPreferences(ReadiumThemes.preferences(theme, scroll, artBehind, textPercent))
        if (artBehind) nav.view?.let { clearReaderBackground(it) }
        val resume = if (!appliedResume) {
            appliedResume = true
            if (ResumePlace.awayFromStart(initial.charOffset(), initial.progression)) opening.toReadium() else null
        } else {
            null
        }
        val target = resume ?: captured ?: latestLocator.toReadium()
        if (target != null) nav.go(target, false)
    }

    val tapSpans = rememberUpdatedState(spans)
    val tapOffset = rememberUpdatedState(highlightOffset)
    val chapterNow = remember(file.absolutePath) { mutableStateOf("") }
    val chapterHrefNow = remember(file.absolutePath) { mutableStateOf("") }
    val narrationNow = rememberUpdatedState(narration)
    val reportVisible = rememberUpdatedState(onVisible)
    val tokenNow = rememberUpdatedState(visibleToken)
    val wordNow = rememberUpdatedState(onWord)
    val visibleJob = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    scheduleVisible.value = { nav ->
        visibleJob.value?.cancel()
        val token = tokenNow.value()
        visibleJob.value = tapScope.launch {
            kotlinx.coroutines.delay(320)
            val locatedHref = runCatching { nav.firstVisibleElementLocator() }.getOrNull()?.href?.toString()
            var chapter = chapterNow.value.ifBlank { ReadiumNarration.text(tapSpans.value) }
            var href = chapterHrefNow.value
            if (!locatedHref.isNullOrBlank() && href.isNotBlank() && !ResourceRef.same(href, locatedHref)) {
                val focused = narrationNow.value?.focus(locatedHref)
                if (focused == null || !focused.text.any { it.isLetterOrDigit() }) {
                    ebookTts(
                        "page-start offset=none resource=${ResourceRef.key(locatedHref)} chapter=${ResourceRef.key(href)}",
                    )
                    return@launch
                }
                chapter = focused.text
                href = focused.id
                chapterNow.value = chapter
                chapterHrefNow.value = href
                spans = focused.spans
            }
            if (chapter.isBlank()) return@launch
            val offset = readVisibleOffset(nav, chapter, href.ifBlank { null })
            if (offset == null) {
                ebookTts("page-start offset=none chars=${chapter.length}")
                return@launch
            }
            ebookTts("page-start offset=$offset chars=${chapter.length}")
            reportVisible.value(chapter, offset, token)
        }
    }
    suspend fun chapterForVisible(nav: EpubNavigatorFragment): String {
        val locatedHref = runCatching { nav.firstVisibleElementLocator() }.getOrNull()?.href?.toString()
        var chapter = chapterNow.value.ifBlank { ReadiumNarration.text(tapSpans.value) }
        val order = current.readingOrder.map { it.href.toString() }
        val userChose = userMoved || android.os.SystemClock.uptimeMillis() < allowHrefUntil
        if (!locatedHref.isNullOrBlank() && chapterHrefNow.value.isNotBlank() &&
            !ResourceRef.same(chapterHrefNow.value, locatedHref) &&
            ChapterStay.allows(chapterHrefNow.value, locatedHref, order, userChose)
        ) {
            val focused = narrationNow.value?.focus(locatedHref)
            if (focused == null || !focused.text.any { it.isLetterOrDigit() }) {
                ebookTts("tap-chapter miss resource=${ResourceRef.key(locatedHref)} held=${ResourceRef.key(chapterHrefNow.value)}")
                return ""
            }
            chapter = focused.text
            chapterNow.value = chapter
            chapterHrefNow.value = focused.id
            spans = focused.spans
        }
        return chapter
    }
    DisposableEffect(fragment) {
        val nav = fragment ?: return@DisposableEffect onDispose {}
        var lastTapMs = 0L
        var lastTapX = Float.NaN
        var lastDelivered = 0L
        fun deliver(chapter: String, found: Pair<String, Int>?) {
            val now = android.os.SystemClock.uptimeMillis()
            if (found == null || now - lastDelivered < 400L) return
            lastDelivered = now
            wordNow.value(chapter, found.second)
        }
        val listener = object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                val now = android.os.SystemClock.uptimeMillis()
                val point = event.point
                if (now - lastTapMs < 350L && !lastTapX.isNaN() && kotlin.math.abs(point.x - lastTapX) < 12f) {
                    return true
                }
                lastTapMs = now
                lastTapX = point.x
                allowHrefUntil = now + 1_500L
                visibleJob.value?.cancel()
                suppressTurnUntil = now + 800L
                val element = event.targetElement?.content as? Content.TextElement
                ebookTts("tap x=${point.x} y=${point.y} element=${element?.text?.take(40)}")
                tapScope.launch {
                    val chapter = chapterForVisible(nav)
                    val raw = runCatching { nav.evaluateJavascript(WordTap.caretScript(point.x, point.y)) }.getOrNull()
                    val found = WordTap.resolve(chapter, raw)
                    ebookTts(
                        "tap-word word=${found?.first?.take(40)} offset=${found?.second} " +
                            "raw=${WordTap.parseScriptResult(raw)?.take(80)}",
                    )
                    deliver(chapter, found)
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
                    val chapter = chapterForVisible(nav)
                    val found = resolveTap(nav, point?.x ?: 0f, point?.y ?: 0f, chapter)
                    ebookTts("decoration-word word=${found?.first?.take(40)} offset=${found?.second}")
                    deliver(chapter, found)
                }
                return true
            }
        }
        nav.addInputListener(listener)
        putTapListenerFirst(nav, listener)
        val hostView = nav.view
        val taps = { view: android.view.View ->
            val fresh = WebViewTaps.attach(view) { web, x, y ->
                allowHrefUntil = android.os.SystemClock.uptimeMillis() + 1_500L
                tapScope.launch {
                    val chapter = chapterForVisible(nav)
                    val raw = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                        web.evaluateJavascript(WordTap.caretScript(x, y)) { value ->
                            if (cont.isActive) cont.resume(value) {}
                        }
                    }
                    val found = WordTap.resolve(chapter, raw)
                    ebookTts(
                        "tap-word word=${found?.first?.take(40)} offset=${found?.second} " +
                            "web=${web.url?.take(80)} raw=${WordTap.parseScriptResult(raw)?.take(60)}",
                    )
                    deliver(chapter, found)
                }
            }
            fresh.forEach { web ->
                web.evaluateJavascript(WordTap.tapBridgeScript(), null)
            }
            fresh
        }
        val layoutListener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            val view = nav.view ?: return@OnGlobalLayoutListener
            taps(view)
        }
        if (hostView != null) taps(hostView)
        hostView?.viewTreeObserver?.addOnGlobalLayoutListener(layoutListener)
        tapScope.launch { installTapBridge(nav) }
        nav.addDecorationListener(WORD_GROUP, decoration)
        nav.addDecorationListener(SENTENCE_GROUP, decoration)
        nav.addDecorationListener(LINE_GROUP, decoration)
        anchor?.captureVisible = suspend {
            val chapter = chapterForVisible(nav)
            val offset = if (chapter.isBlank()) null else readVisibleOffset(nav, chapter, chapterHrefNow.value.ifBlank { null })
            if (chapter.isBlank() || offset == null) {
                null
            } else {
                VisibleAnchor(chapter, offset)
            }
        }
        onDispose {
            hostView?.viewTreeObserver?.let { observer ->
                if (observer.isAlive) observer.removeOnGlobalLayoutListener(layoutListener)
            }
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
            if (!seen && ResumePlace.awayFromStart(initial.charOffset(), initial.progression) &&
                ours.charOffset() + 1 < initial.charOffset()
            ) {
                seen = true
                following = true
                opening.toReadium()?.let { runCatching { nav.go(it, false) } }
                return@collect
            }
            val rawHref = raw.href.toString().substringBefore('#')
            val visibleHref = runCatching {
                nav.firstVisibleElementLocator()?.href?.toString()?.substringBefore('#')
            }.getOrNull()
            val candidate = ResourceRef.current(visibleHref, rawHref, chapterHrefNow.value)
            val order = current.readingOrder.map { it.href.toString() }
            val userChose = userMoved || android.os.SystemClock.uptimeMillis() < allowHrefUntil
            val href = if (ChapterStay.allows(chapterHrefNow.value, candidate, order, userChose)) {
                candidate
            } else {
                ebookTts("href-keep held=${chapterHrefNow.value} ignored=$candidate")
                chapterHrefNow.value
            }
            val located = when {
                href.isBlank() -> ours
                ResourceRef.same(ours.href, href) -> ours.copy(href = href)
                else -> ours.copy(href = href, progression = null)
            }
            latestLocator = located
            val sameHeld = href.isNotBlank() &&
                ResourceRef.same(href, chapterHrefNow.value) &&
                chapterNow.value.isNotBlank()
            val chapter = if (href.isBlank() || sameHeld) null else stream.focus(href)
            if (!sameHeld && chapter == null) {
                ebookTts("focus-miss href=$href raw=$rawHref visible=$visibleHref held=${chapterHrefNow.value}")
            }
            if (chapter != null) {
                val previous = chapterHrefNow.value
                val orderNow = current.readingOrder.map { it.href.toString() }
                val fromIndex = orderNow.indexOfFirst { ResourceRef.same(it, previous) }
                val toIndex = orderNow.indexOfFirst { ResourceRef.same(it, chapter.id) }
                spans = chapter.spans
                chapterHrefNow.value = chapter.id
                if (chapter.text.isNotBlank()) chapterNow.value = chapter.text
                if (fromIndex >= 0 && toIndex >= 0 && fromIndex != toIndex) {
                    val script = if (toIndex > fromIndex) ViewportScroll.toStartScript() else ViewportScroll.toEndScript()
                    // The new resource lays out after this locator event and can restore the
                    // previous chapter's scroll. Put it at the edge again once it has laid out.
                    tapScope.launch {
                        repeat(4) { attempt ->
                            kotlinx.coroutines.delay(if (attempt == 0) 60L else 320L)
                            runCatching { nav.evaluateJavascript(script) }
                        }
                    }
                }
                tapScope.launch {
                    kotlinx.coroutines.delay(400)
                    installTapBridge(nav)
                }
            }
            val spoken = chapter?.text?.takeIf { it.isNotBlank() } ?: chapterNow.value.ifBlank { ReadiumNarration.text(spans) }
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
                onTurned(located, spoken)
                publishVisible(
                    tapScope,
                    nav,
                    spoken,
                    tokenNow.value(),
                    reportVisible.value,
                    chapter?.id,
                )
            } else {
                if (following) following = false
                onMoved(located)
            }
        }
    }

    LaunchedEffect(narrationEnded) {
        if (narrationEnded) narrationStep++
    }
    LaunchedEffect(narrationStep, voiceFollow, narration, continueReading) {
        if (narrationStep == 0 || narrationStep == consumedStep) return@LaunchedEffect
        if (!continueReading) {
            consumedStep = narrationStep
            return@LaunchedEffect
        }
        val href = chapterHrefNow.value.ifBlank { latestLocator.href }
        val next = narration?.nextAfter(href) ?: ReadiumNarration.nextSpeakable(current, href)
        consumedStep = narrationStep
        if (next == null || !next.text.any { it.isLetterOrDigit() }) {
            ebookTts("chapter-advance none from=${ResourceRef.key(href)}")
            return@LaunchedEffect
        }
        ebookTts("chapter-advance href=${next.id}")
        spans = next.spans
        chapterHrefNow.value = next.id
        val target = next.spans.firstOrNull()?.locator?.href?.toString()?.substringBefore('#') ?: next.id
        onNarrationChapter(next.text, target)
    }

    LaunchedEffect(fragment, spans, highlightOffset, voiceFollow) {
        val nav = fragment ?: return@LaunchedEffect
        if (voiceFollow != ReaderSession.VoiceFollow.FOLLOWING || spans.isEmpty()) return@LaunchedEffect
        val span = spans.firstOrNull { highlightOffset in it.range } ?: return@LaunchedEffect
        val href = span.locator.href.toString()
        // A pause can report offset 0 on the chapter already on screen.
        // Following that jumps the viewport to the start. A new resource still moves.
        val resource = href.substringBefore('#')
        val followedResource = followedHref?.substringBefore('#')
        val sameResource = resource == followedResource
        if (highlightOffset <= 1 && sameResource) return@LaunchedEffect
        val progression = span.locator.locations.progression ?: 0.0
        val quote = span.locator.text.highlight
        // A bare resource locator has no position. Going there reopens the chapter at the top.
        if (sameResource && progression < 0.02 && quote.isNullOrBlank() && highlightOffset > 200) return@LaunchedEffect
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
): Pair<String, Int>? {
    val script = runCatching { nav.evaluateJavascript(WordTap.caretScript(x, y)) }.getOrNull()
    return WordTap.resolve(chapter, script)
}

/** Scroll one viewport. True when the chapter did not have to change. */
private suspend fun scrollWithinChapter(nav: EpubNavigatorFragment, forward: Boolean): Boolean {
    val raw = runCatching { nav.evaluateJavascript(ViewportScroll.script(forward)) }.getOrNull()
    return WordTap.parseScriptResult(raw) == "page"
}

private suspend fun installTapBridge(nav: EpubNavigatorFragment) {
    val webs = ArrayList<android.webkit.WebView>()
    fun walk(view: android.view.View) {
        if (view is android.webkit.WebView) webs += view
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) walk(view.getChildAt(index))
        }
    }
    nav.view?.let { walk(it) }
    if (webs.isEmpty()) {
        val raw = runCatching { nav.evaluateJavascript(WordTap.tapBridgeScript()) }.getOrNull()
        ebookTts("tap-bridge ${WordTap.parseScriptResult(raw) ?: "none"}")
        return
    }
    webs.forEach { web ->
        val raw = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            web.evaluateJavascript(WordTap.tapBridgeScript()) { value ->
                if (cont.isActive) cont.resume(value) {}
            }
        }
        ebookTts("tap-bridge ${WordTap.parseScriptResult(raw) ?: "none"} web=${web.url?.take(60)}")
    }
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
    chapterHref: String? = null,
) {
    if (chapter.isBlank()) return
    scope.launch {
        val offset = readVisibleOffset(nav, chapter, chapterHref) ?: run {
            ebookTts("page-start offset=none chars=${chapter.length}")
            return@launch
        }
        ebookTts("page-start offset=$offset chars=${chapter.length}")
        onVisible(chapter, offset, token)
    }
}

private suspend fun readVisibleOffset(
    nav: EpubNavigatorFragment,
    chapter: String,
    chapterHref: String? = null,
): Int? {
    val located = runCatching { nav.firstVisibleElementLocator() }.getOrNull()?.toOurs()
    val visibleHref = located?.href
    if (!chapterHref.isNullOrBlank() && !visibleHref.isNullOrBlank() && !ResourceRef.same(chapterHref, visibleHref)) {
        ebookTts(
            "visible-resolve offset=none resource=${ResourceRef.key(visibleHref)} chapter=${ResourceRef.key(chapterHref)}",
        )
        return null
    }
    val raw = runCatching { nav.evaluateJavascript(WordTap.firstVisibleScript()) }.getOrNull()
    val hit = WordTap.parseTapHit(raw)
    val snippet = hit?.word ?: WordTap.parseScriptResult(raw)
    val sameHref = chapterHref.isNullOrBlank() || visibleHref.isNullOrBlank() || ResourceRef.same(chapterHref, visibleHref)
    val fromWord = WordTap.resolve(chapter, raw)?.second
    // A snippet that is not in this chapter belongs to the resource now on screen.
    if (fromWord == null && !snippet.isNullOrBlank() && snippet.length >= 12 && !chapter.contains(snippet)) {
        ebookTts("visible-resolve offset=none highlight=${snippet.take(40)} chars=${chapter.length}")
        return null
    }
    // A fraction belongs to the resource it was measured on. Ch I's 0.8 is not a place in Ch II.
    val fromProgression = if (sameHref) {
        (WordTap.progressionOf(raw) ?: located?.progression)?.let { fraction ->
            val at = (fraction.coerceIn(0.0, 1.0) * chapter.length).toInt().coerceIn(0, (chapter.length - 1).coerceAtLeast(0))
            VisibleSpeech.wordOffset(chapter, at)
        }
    } else {
        null
    }
    val offset = when {
        fromWord != null && fromProgression != null && fromWord < 80 && fromProgression > chapter.length / 3 -> fromWord
        fromWord != null -> fromWord
        else -> fromProgression
    }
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
