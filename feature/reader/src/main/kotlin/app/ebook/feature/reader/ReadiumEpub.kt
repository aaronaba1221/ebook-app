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
    speaking: Boolean = false,
    onRejoinVoice: () -> Unit = {},
    artBehind: Boolean = false,
    textPercent: Int = 100,
    narrationEnded: Boolean = false,
    onNarrationChapter: (String, String) -> Unit = { _, _ -> },
    continueReading: Boolean = false,
    onLeftPage: () -> Unit = {},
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
    val restoring = remember(file.absolutePath) {
        mutableStateOf(ResumePlace.awayFromStart(initial.charOffset(), initial.progression))
    }
    var scrolledLine by remember(file.absolutePath) { mutableStateOf<IntRange?>(null) }
    var latestLocator by remember(file.absolutePath) { mutableStateOf(initial) }
    var arrowUntil by remember { mutableLongStateOf(0L) }
    val edgeToken = remember { intArrayOf(0) }
    val backToken = remember { intArrayOf(0) }
    var spokeHere by remember { mutableStateOf(false) }
    LaunchedEffect(speaking) {
        if (speaking) spokeHere = true
    }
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
        if (ReaderSession.showBackToVoice(voiceFollow, speaking)) {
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
                    if (delta > 0) backToken[0]++
                    val stayed = if (scroll && nav != null) scrollWithinChapter(nav, delta > 0) else false
                    if (!stayed) {
                        userMoved = true
                        if (delta < 0 && scroll && nav != null) {
                            // Cancel a forward "scroll to start" that is still in flight,
                            // then keep asking. A cached chapter opens at the top and
                            // often never fires the load event the locator path waits for.
                            edgeToken[0]++
                            val beforeHref = runCatching { nav.firstVisibleElementLocator()?.href?.toString() }
                                .getOrNull().orEmpty()
                            nav.goBackward(animated = false)
                            val mine = ++backToken[0]
                            repeat(8) { attempt ->
                                kotlinx.coroutines.delay(250)
                                if (mine != backToken[0]) return@launch
                                val after = runCatching { nav.firstVisibleElementLocator() }.getOrNull()
                                val href = after?.href?.toString().orEmpty()
                                val crossed = href.isNotBlank() && !ResourceRef.same(beforeHref, href)
                                val progression = after?.locations?.progression
                                if (ChapterEdge.forceEnd(crossed, progression)) {
                                    runCatching { nav.evaluateJavascript(ViewportScroll.toEndScript()) }
                                } else if (crossed && attempt >= 2) {
                                    return@launch
                                }
                            }
                        } else if (delta < 0) {
                            nav?.goBackward(animated = false)
                        } else {
                            nav?.goForward(animated = false)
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
    }

    LaunchedEffect(fragment, narration, theme, scroll, artBehind, textPercent) {
        val nav = fragment ?: return@LaunchedEffect
        val switching = appliedResume
        if (switching) restoring.value = true
        nav.submitPreferences(ReadiumThemes.preferences(theme, scroll, artBehind, textPercent))
        if (artBehind) nav.view?.let { clearReaderBackground(it) }
        if (!appliedResume) {
            val stream = narration ?: return@LaunchedEffect
            val order = current.readingOrder.map { it.href.toString() }
            val openHref = ResourceRef.resolvedOpening(opening.href, order)
            val chapter = stream.focus(openHref) ?: stream.start()
            val text = chapter?.text.orEmpty()
            val fraction = PlaceHold.progression(opening.charOffset(), text.length, opening.progression)
            val away = ResumePlace.awayFromStart(opening.charOffset(), fraction)
            // Claim the restore before the delay. A second start of this effect
            // was applying a different progression and winning.
            appliedResume = true
            // After the first locator the web view has a document. One go(); a second
            // one was leaving the page blank until Play.
            if (!away || fraction == null) {
                ebookTts(
                    "paged-relayout href=${opening.href} progression=${opening.progression} " +
                        "offset=${opening.charOffset()} width=${nav.view?.width} reason=start",
                )
            }
            if (away && fraction != null) {
                val href = chapter?.id?.takeIf { it.isNotBlank() } ?: opening.href
                val target = PagedRelayout.locator(opening.copy(href = href, progression = fraction))
                val key = "${file.absolutePath}|${target.href}|${opening.charOffset()}|$fraction"
                if (ReadiumRestore.lastRestoreKey == key) {
                    ebookTts("restore-skip duplicate href=${target.href} progression=$fraction")
                    // Scroll keeps the restored web view. Paged columns do not:
                    // the old page index is blank, or a couple of pages back.
                    if (!scroll) goToPlace(nav, target, scroll = false)
                } else {
                    ReadiumRestore.lastRestoreKey = key
                    ebookTts("restore href=${target.href} progression=$fraction offset=${opening.charOffset()} book=${file.name}")
                    goToPlace(nav, target, scroll)
                }
            }
            restoring.value = false
        } else {
            // submitPreferences reloads at the first resource. Paged columns do not
            // survive that reload, so go to the same locator again and log its offset.
            val place = latestLocator
            if (!scroll) {
                goToPlace(nav, place, scroll = false)
            } else {
                val target = place.toReadium()
                kotlinx.coroutines.delay(500)
                if (target != null) runCatching { nav.go(target, false) }
                kotlinx.coroutines.delay(700)
            }
            restoring.value = false
        }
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
    /** The resource actually on screen, not the first spine item loaded at open. */
    suspend fun focusOnScreen(nav: EpubNavigatorFragment): NarrationChapter? {
        val locatedHref = runCatching { nav.firstVisibleElementLocator() }.getOrNull()?.href?.toString()
        if (locatedHref.isNullOrBlank() || ResourceRef.isSynthetic(locatedHref)) return null
        val focused = narrationNow.value?.focus(locatedHref) ?: return null
        if (!focused.text.any { it.isLetterOrDigit() }) return null
        chapterNow.value = focused.text
        chapterHrefNow.value = focused.id
        spans = focused.spans
        return focused
    }
    suspend fun chapterForVisible(nav: EpubNavigatorFragment): String =
        focusOnScreen(nav)?.text ?: chapterNow.value.ifBlank { ReadiumNarration.text(tapSpans.value) }
    scheduleVisible.value = { nav ->
        visibleJob.value?.cancel()
        val token = tokenNow.value()
        visibleJob.value = tapScope.launch {
            kotlinx.coroutines.delay(320)
            focusOnScreen(nav)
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
            val onScreen = focusOnScreen(nav)
            val chapter = onScreen?.text ?: chapterForVisible(nav)
            val href = onScreen?.id ?: chapterHrefNow.value
            val offset = if (chapter.isBlank()) null else readVisibleOffset(nav, chapter, href.ifBlank { null })
            if (chapter.isBlank() || offset == null) {
                null
            } else {
                VisibleAnchor(chapter, offset, href)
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
            if (!seen && restoring.value &&
                ResumePlace.awayFromStart(initial.charOffset(), initial.progression) &&
                ours.charOffset() + 1 < initial.charOffset()
            ) {
                // The navigator emits the chapter start before the saved progression
                // is applied. Ignore it. Going to that href opens the top.
                seen = true
                following = true
                return@collect
            }
            if (!restoring.value) focusOnScreen(nav)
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
            var reportDelay = 0L
            if (chapter != null) {
                val previous = chapterHrefNow.value
                val orderNow = current.readingOrder.map { it.href.toString() }
                val fromIndex = orderNow.indexOfFirst { ResourceRef.same(it, previous) }
                val toIndex = orderNow.indexOfFirst { ResourceRef.same(it, chapter.id) }
                spans = chapter.spans
                chapterHrefNow.value = chapter.id
                if (chapter.text.isNotBlank()) chapterNow.value = chapter.text
                val userArrow = android.os.SystemClock.uptimeMillis() < arrowUntil
                val edge = ChapterEdge.shouldReset(userArrow, fromIndex, toIndex)
                if (edge) reportDelay = 2_200L
                if (edge) {
                    suppressTurnUntil = android.os.SystemClock.uptimeMillis() + 2_500L
                    val toStart = ChapterEdge.toStart(fromIndex, toIndex)
                    val edgeLocator = if (toStart) {
                        chapter.spans.firstOrNull()?.locator
                    } else {
                        chapter.spans.lastOrNull()?.locator
                    }
                    val mine = ++edgeToken[0]
                    // Land after layout, then check the rendered progression. A go() that
                    // arrives before the resource exists opens the chapter at the top.
                    // A newer arrow cancels this one so its scroll cannot hit the next chapter.
                    tapScope.launch {
                        val script = if (toStart) ViewportScroll.toStartScript() else ViewportScroll.toEndScript()
                        kotlinx.coroutines.delay(700)
                        if (mine != edgeToken[0]) return@launch
                        if (edgeLocator != null) {
                            val progressed = edgeLocator.copy(
                                locations = edgeLocator.locations.copy(
                                    progression = if (toStart) 0.0 else 0.995,
                                ),
                            )
                            runCatching { nav.go(progressed, false) }
                        }
                        kotlinx.coroutines.delay(500)
                        if (mine != edgeToken[0]) return@launch
                        val visibleNow = runCatching { nav.firstVisibleElementLocator() }.getOrNull()
                        val hrefOk = edgeLocator == null || ResourceRef.same(
                            visibleNow?.href?.toString().orEmpty(),
                            edgeLocator.href.toString(),
                        )
                        val progressed = visibleNow?.locations?.progression
                        if (!toStart && (!hrefOk || progressed == null || progressed < 0.5)) {
                            runCatching { nav.evaluateJavascript(script) }
                            kotlinx.coroutines.delay(600)
                            if (mine != edgeToken[0]) return@launch
                            val again = runCatching { nav.firstVisibleElementLocator() }.getOrNull()
                                ?.locations?.progression
                            if (again == null || again < 0.5) runCatching { nav.evaluateJavascript(script) }
                        } else if (toStart && (progressed == null || progressed > 0.2)) {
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
                restoring = restoring.value,
            )
            seen = true
            if (turn) {
                val onScreen = focusOnScreen(nav)
                val spokenNow = onScreen?.text?.takeIf { it.isNotBlank() } ?: spoken
                val hrefNow = onScreen?.id?.takeIf { it.isNotBlank() } ?: located.href
                userMoved = false
                arrowUntil = 0L
                following = false
                if (!speaking) spokeHere = false
                onTurned(located.copy(href = hrefNow), spokenNow)
                publishVisible(
                    tapScope,
                    nav,
                    spokenNow,
                    tokenNow.value(),
                    reportVisible.value,
                    hrefNow,
                    // A chapter crossing scrolls after layout. Read the rendered position then.
                    delayMs = reportDelay,
                )
            } else {
                if (following) following = false
                val visibleHrefNow = chapterHrefNow.value
                val withHref = if (visibleHrefNow.isBlank()) located else located.copy(href = visibleHrefNow)
                val reported = if (restoring.value) PlaceHold.hold(withHref, initial, userMoved = false) else withHref
                onMoved(reported)
            }
        }
    }

    LaunchedEffect(narrationEnded) {
        if (narrationEnded) narrationStep++
    }
    LaunchedEffect(narrationStep, voiceFollow, narration, continueReading, speaking) {
        if (narrationStep == 0 || narrationStep == consumedStep) return@LaunchedEffect
        // A page turn while nothing is playing must not start the next chapter.
        // spokeHere stays set when playback itself reaches the end of the chapter.
        if (!spokeHere) {
            consumedStep = narrationStep
            return@LaunchedEffect
        }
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

    LaunchedEffect(fragment, spans, highlightOffset, voiceFollow, speaking) {
        val nav = fragment ?: return@LaunchedEffect
        if (!speaking || voiceFollow != ReaderSession.VoiceFollow.FOLLOWING || spans.isEmpty()) return@LaunchedEffect
        val span = spans.firstOrNull { highlightOffset in it.range } ?: return@LaunchedEffect
        val href = span.locator.href.toString()
        val held = chapterHrefNow.value
        if (held.isNotBlank() && !ResourceRef.same(held, href)) return@LaunchedEffect
        // A pause can report offset 0 on the chapter already on screen.
        // Following that jumps the viewport to the start. A new resource still moves.
        val resource = href.substringBefore('#')
        val followedResource = followedHref?.substringBefore('#')
        val sameResource = resource == followedResource
        if (highlightOffset <= 1 && sameResource) return@LaunchedEffect
        val progression = span.locator.locations.progression ?: 0.0
        // The span that contains a mid-chapter word often locates the start of that
        // element. Going there jumps the view to the chapter top.
        if (progression < 0.08 && highlightOffset > 400) return@LaunchedEffect
        if (href == followedHref) return@LaunchedEffect
        followedHref = href
        following = true
        nav.go(span.locator, false)
    }

    val liveSpans = rememberUpdatedState(spans)
    val liveOffset = rememberUpdatedState(highlightOffset)
    val playingNow = rememberUpdatedState(speaking)
    val continueNow = rememberUpdatedState(continueReading)
    val leftPageNow = rememberUpdatedState(onLeftPage)
    val offPageWord = remember { arrayOfNulls<IntRange>(1) }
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
                // The sentence start stays on screen when the sentence runs off the
                // bottom of the page. The word under the playhead is what has to be
                // on this page. A later word in the same sentence can be off.
                val word = if (text.isEmpty()) null else DecorationPlanner.wordRange(text, offset)
                if (!scroll && playingNow.value && word != null && !word.isEmpty() && word != offPageWord[0]) {
                    offPageWord[0] = word
                    val quote = text.substring(word.first, word.last + 1).trim()
                    val sentenceStart = DisplayText.sentences(text).firstOrNull { offset in it }?.first ?: spoken?.first ?: -1
                    if (quote.length >= 2) {
                        val raw = runCatching {
                            nav.evaluateJavascript(WordTap.inViewScript(quote, word.first))
                        }.getOrNull()
                        val placement = WordTap.parseScriptResult(raw).orEmpty()
                        ebookTts("off-page check placement=$placement at=${word.first} sentence=$sentenceStart")
                        if (OffPageSpeech.pause(continueNow.value, paged = true, placement)) {
                            ebookTts("off-page pause at=${word.first} sentence=$sentenceStart quote=${quote.take(24)}")
                            leftPageNow.value()
                        }
                    }
                }
                if (spoken != null && SpokenFollow.moveViewport(scroll, playingNow.value, scrolledLine, spoken) && here != null) {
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

/**
 * Scroll mode can go after a short wait. Paged mode waits until the view has
 * a width, asks the document to recompute its columns, then goes once.
 * A second go with a different progression was leaving the page blank.
 */
private suspend fun goToPlace(
    nav: EpubNavigatorFragment,
    target: app.ebook.core.model.Locator,
    scroll: Boolean,
) {
    if (scroll) {
        kotlinx.coroutines.delay(800)
        target.toReadium()?.let { runCatching { nav.go(it, false) } }
        return
    }
    var spins = 0
    while (spins < 40 && (nav.view?.width ?: 0) == 0) {
        kotlinx.coroutines.delay(50)
        spins++
    }
    runCatching { nav.evaluateJavascript(PagedRelayout.reflowScript()) }
    kotlinx.coroutines.delay(200)
    ebookTts(
        "paged-relayout href=${target.href} progression=${target.progression} " +
            "offset=${target.charOffset()} width=${nav.view?.width}",
    )
    val locator = target.toReadium() ?: return
    runCatching { nav.go(locator, false) }
    revealReader(nav.view)
    // The first go can land before the document has columns, which leaves the
    // art showing. Wake the WebView and go to the same locator once it is up.
    kotlinx.coroutines.delay(350)
    revealReader(nav.view)
    runCatching { nav.evaluateJavascript(PagedRelayout.revealScript()) }
    kotlinx.coroutines.delay(250)
    runCatching { nav.go(locator, false) }
    revealReader(nav.view)
}

private fun revealReader(view: android.view.View?) {
    if (view == null) return
    view.visibility = android.view.View.VISIBLE
    view.alpha = 1f
    if (view is android.webkit.WebView) {
        view.onResume()
        view.resumeTimers()
        view.invalidate()
    }
    if (view is android.view.ViewGroup) {
        for (index in 0 until view.childCount) revealReader(view.getChildAt(index))
    }
    view.requestLayout()
    view.invalidate()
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
    delayMs: Long = 0L,
) {
    if (chapter.isBlank()) return
    scope.launch {
        if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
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
    val (docIndex, docTotal) = WordTap.docIndex(raw) ?: (0 to 0)
    val progression = if (sameHref) WordTap.progressionOf(raw) ?: located?.progression else null
    // A column walker reports the first word on the page (index 0 of a short total).
    // That is not an offset in the chapter, and it must not be applied to another resource.
    val offset = if (!sameHref) {
        null
    } else {
        VisiblePlace.offset(chapter, docIndex, docTotal, progression, snippet)
    }
    if (offset == null && !snippet.isNullOrBlank()) {
        ebookTts("visible-resolve offset=none highlight=${snippet.take(40)} chars=${chapter.length} doc=$docIndex/$docTotal")
        return null
    }
    ebookTts(
        "visible-resolve offset=${offset ?: "none"} href=${visibleHref?.let { ResourceRef.key(it) } ?: "none"} " +
            "progression=${located?.progression} doc=$docIndex/$docTotal highlight=${snippet?.take(40)}",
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
