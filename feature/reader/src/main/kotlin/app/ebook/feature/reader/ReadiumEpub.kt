// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.isActive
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
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment

private const val READIUM_TAG = "readium-epub"
private const val SENTENCE_GROUP = "tts-sentence"
private const val LINE_GROUP = "tts-line"

/**
 * EPUB navigator spike. Paginated unless [scroll] is on. Themes come from [theme].
 * A [ManualClock] moves a sentence tint and a line band. The spoken string is the content iterator's text.
 * Edge quarters turn a page. The centre toggles chrome. Volume keys are not handled here.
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
    onToggleChrome: () -> Unit,
    onFailure: (String, Boolean) -> Unit,
    highlightOffset: Int = 0,
    voiceFollow: ReaderSession.VoiceFollow = ReaderSession.VoiceFollow.FOLLOWING,
    onRejoinVoice: () -> Unit = {},
    artBehind: Boolean = false,
    textPercent: Int = 100,
    narrationEnded: Boolean = false,
    onNarrationChapter: (String) -> Unit = {},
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
    var following by remember { mutableStateOf(false) }
    var narration by remember(file.absolutePath) { mutableStateOf<SpineNarration?>(null) }
    var narrationStep by remember(file.absolutePath) { mutableIntStateOf(0) }
    var consumedStep by remember(file.absolutePath) { mutableIntStateOf(0) }

    LaunchedEffect(file.absolutePath) {
        when (val opened = ReadiumBooks.open(appContext, file)) {
            is ReadiumBooks.Opened.Refused -> {
                status = opened.message
                onFailure(opened.message, opened.restricted)
            }
            is ReadiumBooks.Opened.Ready -> {
                val pull = ReadiumNarration.source(opened.publication)
                val stream = SpineNarration(
                    pull,
                    lookAhead = SpineNarration.LOOK_AHEAD,
                    reopen = { ReadiumNarration.source(opened.publication) },
                )
                val first = stream.start()
                narration = stream
                spans = first?.spans.orEmpty()
                onReady(first?.text.orEmpty())
                publication = opened.publication
                status = ""
            }
        }
    }

    val current = publication
    if (current == null) {
        if (status.isNotEmpty()) Text(status, modifier = modifier)
        return
    }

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
        Row(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxHeight().weight(ReaderGestures.EDGE_FRACTION).clickable {
                    userMoved = true
                    fragment?.goBackward(animated = true)
                },
            )
            Box(
                Modifier.fillMaxHeight().weight(1f - 2 * ReaderGestures.EDGE_FRACTION).clickable(onClick = onToggleChrome),
            ) {
                if (voiceFollow == ReaderSession.VoiceFollow.DETACHED) {
                    androidx.compose.material3.TextButton(
                        onClick = onRejoinVoice,
                        modifier = Modifier.align(androidx.compose.ui.Alignment.Center),
                    ) { Text("Back to voice") }
                }
            }
            Box(
                Modifier.fillMaxHeight().weight(ReaderGestures.EDGE_FRACTION).clickable {
                    userMoved = true
                    fragment?.goForward(animated = true)
                },
            )
        }
    }

    LaunchedEffect(current, host) {
        val view = host ?: return@LaunchedEffect
        val fm = activity.supportFragmentManager
        if (fm.findFragmentByTag(READIUM_TAG) != null) return@LaunchedEffect
        val factory = EpubNavigatorFactory(current)
        fm.fragmentFactory = factory.createFragmentFactory(
            initialLocator = initial.toReadium(),
            initialPreferences = ReadiumThemes.preferences(theme, scroll, artBehind, textPercent),
        )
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
        fragment?.submitPreferences(ReadiumThemes.preferences(theme, scroll, artBehind, textPercent))
        if (artBehind) fragment?.view?.let { clearReaderBackground(it) }
    }

    LaunchedEffect(fragment, narration) {
        val nav = fragment ?: return@LaunchedEffect
        val stream = narration ?: return@LaunchedEffect
        var seen = false
        nav.currentLocator.collect { raw ->
            val ours = raw.toOurs() ?: return@collect
            val chapter = stream.focus(ours.href)
            if (chapter != null) spans = chapter.spans
            val spoken = chapter?.text ?: ReadiumNarration.text(spans)
            if (!seen) {
                seen = true
                onMoved(ours)
            } else if (following) {
                following = false
                onMoved(ours)
            } else if (userMoved) {
                userMoved = false
                onTurned(ours, spoken)
            } else {
                onTurned(ours, spoken)
            }
        }
    }

    LaunchedEffect(narrationEnded) {
        if (narrationEnded) narrationStep++
    }
    LaunchedEffect(narrationStep, voiceFollow, narration) {
        if (narrationStep == 0 || narrationStep == consumedStep) return@LaunchedEffect
        if (voiceFollow != ReaderSession.VoiceFollow.FOLLOWING) {
            consumedStep = narrationStep
            return@LaunchedEffect
        }
        val next = narration?.advance()
        consumedStep = narrationStep
        if (next == null || next.text.isBlank()) return@LaunchedEffect
        spans = next.spans
        onNarrationChapter(next.text)
    }

    LaunchedEffect(fragment, spans, highlightOffset, voiceFollow) {
        val nav = fragment ?: return@LaunchedEffect
        if (voiceFollow != ReaderSession.VoiceFollow.FOLLOWING || spans.isEmpty()) return@LaunchedEffect
        val span = spans.firstOrNull { highlightOffset in it.range } ?: spans.firstOrNull() ?: return@LaunchedEffect
        following = true
        nav.go(span.locator, false)
    }

    LaunchedEffect(fragment, theme) {
        val nav = fragment ?: return@LaunchedEffect
        val gate = DecorationApplicator()
        snapshotFlow { spans to highlightOffset }
            .conflate()
            .collect { (spansNow, offset) ->
                if (!coroutineContext.isActive || spansNow.isEmpty()) return@collect
                val text = ReadiumNarration.text(spansNow)
                val colors = ReaderPalettes.of(theme)
                val plan = DecorationPlanner.plan(text, offset, DisplayText.sentences(text), lineBand = true)
                val sentence = plan.filter { it.kind == DecorationKind.SENTENCE }
                val line = plan.filter { it.kind == DecorationKind.LINE }
                gate.apply(
                    SENTENCE_GROUP,
                    decorations(spansNow, sentence, withAlpha(colors.readerHighlight, 0.28f)),
                ) { list -> nav.applyDecorations(list, SENTENCE_GROUP) }
                if (!coroutineContext.isActive) return@collect
                gate.apply(
                    LINE_GROUP,
                    decorations(spansNow, line, withAlpha(colors.readerHighlight, 0.45f)),
                ) { list -> nav.applyDecorations(list, LINE_GROUP) }
            }
    }

    DisposableEffect(current) {
        onDispose {
            val fm = activity.supportFragmentManager
            fm.findFragmentByTag(READIUM_TAG)?.let { existing ->
                runCatching {
                    fm.commitNow { remove(existing) }
                }
            }
            fm.fragmentFactory = androidx.fragment.app.FragmentFactory()
            current.close()
            fragment = null
        }
    }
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

private fun decorations(
    spans: List<ReadiumSpan>,
    planned: List<PlannedDecoration>,
    tint: Int,
): List<Decoration> {
    val out = ArrayList<Decoration>()
    for (item in planned) {
        spans.forEachIndexed { index, span ->
            if (span.range.first >= item.range.last || item.range.first >= span.range.last) return@forEachIndexed
            out += Decoration(
                id = "${item.id}-$index",
                locator = narrowed(span, item.range),
                style = Decoration.Style.Highlight(tint = tint, isActive = item.kind == DecorationKind.LINE),
            )
        }
    }
    return out
}

private fun narrowed(span: ReadiumSpan, range: IntRange): org.readium.r2.shared.publication.Locator {
    val highlight = span.locator.text.highlight
    if (highlight == null || highlight != span.text) return span.locator
    val start = (range.first - span.range.first).coerceIn(0, highlight.length)
    val end = (range.last - span.range.first).coerceIn(start, highlight.length)
    if (end <= start) return span.locator
    return span.locator.copy(text = span.locator.text.substring(start until end))
}

private fun withAlpha(color: Int, alpha: Float): Int {
    val a = (alpha * 255f).toInt().coerceIn(0, 255)
    return (color and 0x00FFFFFF) or (a shl 24)
}
