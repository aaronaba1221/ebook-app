// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.os.Bundle
import android.os.StrictMode
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.ebook.core.formats.AcceptedFileTypes
import app.ebook.core.formats.ChapterPrep
import app.ebook.core.formats.KindleCodecs
import app.ebook.core.formats.LoadedReading
import app.ebook.core.formats.PdfPageSpeech
import app.ebook.core.formats.ReadingLibrary
import app.ebook.core.model.Book
import app.ebook.feature.library.LibraryScreen
import app.ebook.feature.player.ListenStart
import app.ebook.feature.player.ReadAloudHost
import app.ebook.feature.player.ReadAloudStart
import app.ebook.feature.player.ReadAloudTextRequests
import app.ebook.feature.reader.ChapterAdvance
import app.ebook.feature.reader.ReaderChrome
import app.ebook.feature.reader.ReaderMark
import app.ebook.tts.BundledVoiceState
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.bundledVoicePreferences
import app.ebook.ui.theme.PageTheme
import app.ebook.importing.DeviceBookImporter
import app.ebook.importing.ImportDocumentsContract
import app.ebook.importing.ImportScheduler
import app.ebook.tts.playback.PlaybackRate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import app.ebook.feature.player.PlayerScreen
import app.ebook.feature.player.ReadAloudDisclosurePreferences
import app.ebook.feature.player.readAloudDisclosurePreferences
import app.ebook.feature.player.ReadAloudExplainerHost
import app.ebook.feature.player.ReadAloudSettingsScreen
import app.ebook.feature.reader.ReaderScreen
import app.ebook.notices.NoticesScreen
import app.ebook.settings.DisplayScreen
import app.ebook.settings.SettingsScreen
import app.ebook.settings.ThemeScreen
import app.ebook.ui.theme.ArtLoopLease
import app.ebook.ui.theme.EbookTheme
import app.ebook.ui.theme.MotionPolicy
import app.ebook.ui.theme.ReaderArtBackground
import app.ebook.ui.theme.ReaderBackgroundMath
import app.ebook.ui.theme.ThemeFlags
import app.ebook.ui.theme.ThemeRepository
import app.ebook.ui.theme.ThemeSettings
import app.ebook.ui.theme.themePreferences
import kotlinx.coroutines.launch

/**
 * Single activity. Navigation is a plain back-stack of route strings until navigation-compose
 * is added. The launcher start destination is [Routes.LIBRARY].
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().penaltyLog().build(),
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().penaltyLog().build(),
            )
        }
        enableEdgeToEdge()
        val repo = ThemeRepository(this)
        val themePrefs = themePreferences()
        setContent {
            var themes by remember { mutableStateOf<List<app.ebook.ui.theme.ArtThemeSpec>>(emptyList()) }
            var artNeutral by remember { mutableStateOf<Map<String, app.ebook.ui.theme.ArtNeutralTheme>?>(null) }
            LaunchedEffect(repo) {
                val loaded = withContext(Dispatchers.IO) { repo.all() to repo.artNeutralTable() }
                themes = loaded.first
                artNeutral = loaded.second
            }
            val settings by themePrefs.settings.collectAsState(initial = ThemeSettings())
            val scope = rememberCoroutineScope()
            val context = LocalContext.current
            val importer = remember { DeviceBookImporter(context) }
            var books by remember { mutableStateOf<List<Book>?>(null) }
            var importMessage by remember { mutableStateOf<String?>(null) }
            val importNotice by ImportScheduler.status.collectAsState()
            LaunchedEffect(importNotice?.id) {
                val notice = importNotice
                importMessage = notice?.message
                books = withContext(Dispatchers.IO) { importer.books() }
            }
            var openBookId by rememberSaveable { mutableStateOf<String?>(null) }
            val shelf = books.orEmpty()
            val openBook = shelf.firstOrNull { it.id == openBookId }
            var reading by remember(openBookId) { mutableStateOf<LoadedReading?>(null) }
            var missingCopy by remember { mutableStateOf<String?>(null) }
            var pageRevision by remember { mutableIntStateOf(ReadingLibrary.contentGeneration()) }
            DisposableEffect(Unit) {
                val remove = ReadingLibrary.addContentListener {
                    scope.launch { pageRevision = ReadingLibrary.contentGeneration() }
                }
                onDispose(remove)
            }
            LaunchedEffect(openBook?.readingCopyPath, importNotice?.id, pageRevision) {
                val book = openBook
                val loaded = withContext(Dispatchers.IO) { book?.let { importer.load(it) } }
                reading = loaded
                missingCopy = if (book != null && loaded == null) {
                    "That book’s copy is missing or can’t be opened."
                } else {
                    null
                }
            }
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) {
                    importer.dropUnfinished()
                    importer.repairLegacyFixedLayout()
                }
                books = withContext(Dispatchers.IO) { importer.books() }
            }
            val importLauncher = rememberLauncherForActivityResult(ImportDocumentsContract()) { uris ->
                if (uris.isEmpty()) return@rememberLauncherForActivityResult
                ImportScheduler.enqueue(context, uris)
            }
            val themeId = settings.resolvedArtThemeId()
            val highlight = settings.highlight()
            var stack by rememberSaveable { mutableStateOf(listOf(Routes.LIBRARY)) }
            var chapterTitle by remember { mutableStateOf<String?>(null) }
            var chapterPlain by remember { mutableStateOf("") }
            var chapterPlan by remember { mutableStateOf(ReadAloudTextRequests.plan("")) }
            LaunchedEffect(chapterPlain) {
                val text = chapterPlain
                chapterPlan = withContext(Dispatchers.Default) { ReadAloudTextRequests.plan(text) }
            }
            var resumed by remember { mutableStateOf(true) }
            var transport by remember { mutableStateOf(ReadAloudHost.connected()) }
            val idleHighlight = remember { kotlinx.coroutines.flow.MutableStateFlow<app.ebook.tts.WordHighlight?>(null) }
            val idlePlaying = remember { kotlinx.coroutines.flow.MutableStateFlow(false) }
            val idleSentence = remember { kotlinx.coroutines.flow.MutableStateFlow(0) }
            val speaking by (transport?.isPlaying ?: idlePlaying).collectAsState()
            val sentenceIndex by (transport?.sentenceIndex ?: idleSentence).collectAsState()
            var chapterIndex by rememberSaveable(openBookId) { mutableIntStateOf(0) }
            val positions = remember { context.readingPositionStore() }
            var pendingScroll by rememberSaveable(openBookId) { mutableIntStateOf(0) }
            var savedChar by rememberSaveable(openBookId) { mutableIntStateOf(0) }
            var savedSentence by rememberSaveable(openBookId) { mutableIntStateOf(0) }
            var pageZoom by rememberSaveable(openBookId) { mutableFloatStateOf(1f) }
            var positionReady by remember(openBookId) { mutableStateOf(false) }
            var placeTouched by remember(openBookId) { mutableStateOf(false) }
            LaunchedEffect(openBookId) {
                val id = openBookId ?: return@LaunchedEffect
                val saved = positions.read(id)
                if (saved != null && !placeTouched) {
                    chapterIndex = saved.chapter
                    pendingScroll = saved.scrollY
                    savedChar = saved.charOffset
                    savedSentence = saved.sentenceIndex
                    pageZoom = saved.zoom
                }
                positionReady = true
            }
            LaunchedEffect(positionReady, openBookId, chapterIndex, sentenceIndex, pendingScroll, chapterPlan, pageZoom) {
                if (!positionReady || pendingScroll < 0) return@LaunchedEffect
                val id = openBookId ?: return@LaunchedEffect
                val offset = chapterPlan.utterances.getOrNull(sentenceIndex)?.sourceRange?.start ?: savedChar
                positions.write(
                    id,
                    ReadingPositionStore.Position(chapterIndex, pendingScroll, offset, sentenceIndex, pageZoom),
                )
            }
            var pendingNarration by remember(openBookId) { mutableStateOf<app.ebook.feature.reader.ReaderNav.Place?>(null) }
            var playbackChapter by remember(openBookId) { mutableIntStateOf(-1) }
            var requestedNext by remember(openBookId) { mutableIntStateOf(-1) }
            var reportedIndex by remember { mutableIntStateOf(-1) }
            var reportedTitle by remember { mutableStateOf("") }
            var reportedPlain by remember { mutableStateOf("") }
            val marks = remember(transport, chapterPlan) {
                (transport?.highlight ?: idleHighlight).map { spoken ->
                    val word = spoken?.word?.let { range ->
                        ReadAloudTextRequests.plainWord(chapterPlan, spoken.sentenceIndex, range)
                    }
                    ReaderMark(
                        wordStart = word?.start,
                        sentence = spoken?.let { chapterPlan.utterances.getOrNull(it.sentenceIndex)?.sourceRange },
                    )
                }.distinctUntilChanged()
            }
            val idleEnded = remember { MutableStateFlow(false) }
            val ended by (transport?.ended ?: idleEnded).collectAsState()
            val disclosure = remember { context.readAloudDisclosurePreferences() }
            val idleSpeed = remember { MutableStateFlow(PlaybackRate.TRACK) }
            val liveSpeed by (transport?.speed ?: idleSpeed).collectAsState()
            val savedSpeed by disclosure.playbackSpeed.collectAsState(initial = PlaybackRate.TRACK)
            val dismissed by produceState<Boolean?>(null, disclosure) {
                disclosure.explainerDismissed.collect { value = it }
            }
            var playbackNotice by remember { mutableStateOf<String?>(null) }
            var pendingRead by remember { mutableStateOf<PendingRead?>(null) }
            val accepted = AcceptedFileTypes.catalog(
                djvuLoaded = KindleCodecs.djvuPages != null,
                huffLoaded = KindleCodecs.huff != null,
            )
            fun deleteBook(book: Book) {
                scope.launch {
                    if (openBookId == book.id) {
                        ReadAloudHost.stop()
                        openBookId = null
                        if (stack.last() != Routes.LIBRARY) stack = listOf(Routes.LIBRARY)
                    }
                    withContext(Dispatchers.IO) { importer.removeBook(book) }
                    books = withContext(Dispatchers.IO) { importer.books() }
                }
            }
            val bundled by context.bundledVoicePreferences().state.collectAsState(initial = BundledVoiceState())
            val voiceKind = if (bundled.useBundled) ReadAloudVoiceKind.CLONED else ReadAloudVoiceKind.SYSTEM
            fun readAloud(text: String, title: String?, fromSource: Int?): Boolean {
                if (text.isBlank()) return false
                val reason = ReadAloudDisclosurePreferences.playbackBlockReason(dismissed, voiceKind)
                if (reason != null) {
                    playbackNotice = reason
                    pendingRead = PendingRead(text, title, fromSource)
                    return false
                }
                playbackNotice = null
                pendingRead = null
                playbackChapter = chapterIndex
                val bookTitle = reading?.title ?: openBook?.title ?: "Book"
                val bookId = openBookId
                val cachedPlan = chapterPlan
                val cachedPlain = chapterPlain
                scope.launch(Dispatchers.Default) {
                    try {
                    val plan = if (text == cachedPlain && cachedPlan.utterances.isNotEmpty()) {
                        cachedPlan
                    } else {
                        ReadAloudTextRequests.plan(text)
                    }
                    if (plan.utterances.isEmpty()) return@launch
                    val controls = ReadAloudHost.connect(context)
                    val saved = disclosure.playbackSpeed.first()
                    val located = fromSource?.let { ReadAloudTextRequests.locate(plan, it) }
                    val same = bookId != null &&
                        controls.session()?.bookId == bookId &&
                        controls.session()?.chapterTitle == title &&
                        controls.sentenceCount() == plan.utterances.size &&
                        controls.ended.value == false
                    when (ReadAloudStart.choose(same, fromSource)) {
                        ListenStart.SEEK -> if (located != null) {
                            controls.seekToWord(located.first, located.second)
                            if (!controls.isPlaying.value) controls.play()
                        }
                        ListenStart.RESUME -> if (!controls.isPlaying.value) controls.play()
                        ListenStart.RELOAD -> {
                            if (controls.speed.value != saved) controls.setSpeed(saved)
                            ReadAloudHost.playBook(
                                context = context,
                                title = bookTitle,
                                requests = plan.utterances.map { it.request },
                                voiceKind = voiceKind,
                                chapterTitle = title,
                                bookId = bookId,
                                ranges = plan.utterances.map { it.sourceRange },
                                startSentence = located?.first,
                                startChar = located?.second ?: 0,
                            )
                        }
                    }
                    withContext(Dispatchers.Main) {
                        transport = ReadAloudHost.connected()
                    }
                    } catch (error: Exception) {
                        withContext(Dispatchers.Main) {
                            playbackNotice = if (app.ebook.feature.player.foregroundStartBlocked(error)) {
                                "Playback can’t start from the background. Open the book and press Play."
                            } else {
                                error.message ?: "Couldn't start the voice. The device voice will be used if you try again."
                            }
                        }
                    }
                }
                return true
            }
            LaunchedEffect(stack.last()) {
                if (stack.last() != Routes.READER && stack.last() != Routes.PLAYER) return@LaunchedEffect
                withContext(Dispatchers.IO) {
                    runCatching { ReadAloudHost.warm(context) }
                }
            }
            LaunchedEffect(stack.last(), openBookId, reportedPlain, reportedTitle, voiceKind, dismissed, speaking) {
                if (stack.last() != Routes.READER || speaking) return@LaunchedEffect
                val text = reportedPlain
                val bookId = openBookId
                if (text.isBlank() || bookId == null) return@LaunchedEffect
                val known = dismissed ?: return@LaunchedEffect
                if (ReadAloudDisclosurePreferences.playbackBlockReason(known, voiceKind) != null) return@LaunchedEffect
                val title = reportedTitle
                val bookTitle = reading?.title ?: openBook?.title ?: "Book"
                withContext(Dispatchers.Default) {
                    val plan = ReadAloudTextRequests.plan(text)
                    if (plan.utterances.isEmpty()) return@withContext
                    ReadAloudHost.prepareBook(
                        context = context,
                        title = bookTitle,
                        requests = plan.utterances.map { it.request },
                        voiceKind = voiceKind,
                        chapterTitle = title,
                        bookId = bookId,
                        ranges = plan.utterances.map { it.sourceRange },
                    )
                }
                transport = ReadAloudHost.connected()
            }
            LaunchedEffect(dismissed, pendingRead, voiceKind) {
                val pending = pendingRead ?: return@LaunchedEffect
                val known = dismissed ?: return@LaunchedEffect
                if (ReadAloudDisclosurePreferences.playbackBlockReason(known, voiceKind) != null) return@LaunchedEffect
                pendingRead = null
                readAloud(pending.text, pending.title, pending.fromSource)
            }
            var prefetchedNext by remember { mutableIntStateOf(-1) }
            var prefetchedPlain by remember { mutableStateOf("") }
            var prefetchedTitle by remember { mutableStateOf("") }
            LaunchedEffect(reading, chapterIndex) {
                val book = reading ?: return@LaunchedEffect
                val next = chapterIndex + 1
                if (next > book.chapters.lastIndex) {
                    prefetchedNext = -1
                    prefetchedPlain = ""
                    return@LaunchedEffect
                }
                val chapter = book.chapters[next]
                val root = book.contentRoot
                val prepared = withContext(Dispatchers.Default) {
                    ChapterPrep.prepare(chapter.html, chapter.baseDir, root)
                }
                prefetchedNext = next
                prefetchedPlain = prepared.plain
                prefetchedTitle = chapter.title
            }
            LaunchedEffect(ended, playbackChapter, reading?.chapters?.size, reading?.pageCount, openBookId) {
                if (!ended) {
                    requestedNext = -1
                    return@LaunchedEffect
                }
                val pages = reading?.mode == app.ebook.core.formats.ReadMode.PAGES && (reading?.pageCount ?: 0) > 0
                val count = if (pages) reading?.pageCount ?: return@LaunchedEffect else reading?.chapters?.size ?: return@LaunchedEffect
                val next = if (pages) PdfPageSpeech.nextPage(playbackChapter, count) else ChapterAdvance.next(playbackChapter, count)
                if (next == null) return@LaunchedEffect
                if (transport?.session()?.bookId != openBookId) return@LaunchedEffect
                if (requestedNext == next) return@LaunchedEffect
                requestedNext = next
                chapterIndex = next
                savedChar = 0
                savedSentence = 0
                if (pages) {
                    val book = openBook ?: return@LaunchedEffect
                    val text = withContext(Dispatchers.IO) { importer.pageSpeech(book, next) }
                    val cue = PdfPageSpeech.play(listOf(text), 0)
                    if (cue.message != null) {
                        playbackNotice = cue.message
                        return@LaunchedEffect
                    }
                    reportedIndex = next
                    reportedTitle = "Page ${next + 1}"
                    reportedPlain = cue.text
                    val following = PdfPageSpeech.nextPage(next, count)
                    if (following != null) withContext(Dispatchers.IO) { importer.pageSpeech(book, following) }
                } else if (prefetchedNext == next && prefetchedPlain.isNotBlank()) {
                    reportedIndex = next
                    reportedTitle = prefetchedTitle
                    reportedPlain = prefetchedPlain
                }
            }
            LaunchedEffect(requestedNext, reportedIndex, reportedPlain) {
                val next = requestedNext
                if (next < 0 || reportedIndex != next || reportedPlain.isBlank()) return@LaunchedEffect
                chapterTitle = reportedTitle
                chapterPlain = reportedPlain
                readAloud(reportedPlain, reportedTitle, null)
            }
            fun go(r: String) { stack = stack + r }
            fun back() { if (stack.size > 1) stack = stack.dropLast(1) }
            BackHandler(enabled = stack.size > 1) { back() }
            val systemDark = isSystemInDarkTheme()
            val dark = settings.appearance.isDark(systemDark)
            var motionScale by remember {
                mutableFloatStateOf(MotionPolicy.animatorDurationScale(contentResolver))
            }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                motionScale = MotionPolicy.animatorDurationScale(contentResolver)
                resumed = true
                scope.launch { books = withContext(Dispatchers.IO) { importer.books() } }
            }
            LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
                resumed = false
                val id = openBookId ?: return@LifecycleEventEffect
                val offset = chapterPlan.utterances.getOrNull(sentenceIndex)?.sourceRange?.start ?: savedChar
                scope.launch {
                    positions.write(id, ReadingPositionStore.Position(chapterIndex, pendingScroll, offset, sentenceIndex, pageZoom))
                }
            }
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                val id = openBookId ?: return@LifecycleEventEffect
                val offset = chapterPlan.utterances.getOrNull(sentenceIndex)?.sourceRange?.start ?: savedChar
                scope.launch {
                    positions.write(id, ReadingPositionStore.Position(chapterIndex, pendingScroll, offset, sentenceIndex, pageZoom))
                }
            }
            Crossfade(
                targetState = themeId to dark,
                animationSpec = tween(MotionPolicy.transitionDurationMs(motionScale)),
                label = "theme",
            ) { (fadeThemeId, fadeDark) ->
                EbookTheme(
                    spec = themes.firstOrNull { it.id == fadeThemeId },
                    dark = fadeDark,
                    artNeutralTable = artNeutral,
                ) {
                    Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                        when (stack.last()) {
                            Routes.LIBRARY -> LibraryScreen(
                                shelf,
                                onImport = { importLauncher.launch(true) },
                                onOpenBook = { book ->
                                    openBookId = book.id
                                    go(Routes.READER)
                                },
                                onOpenSettings = { go(Routes.SETTINGS) },
                                onDeleteBook = ::deleteBook,
                                accepted = accepted,
                                statusMessage = importMessage,
                                onCancelImport = if (app.ebook.core.formats.PdfImportPlan.busy(importMessage)) {
                                    { ImportScheduler.cancel() }
                                } else {
                                    null
                                },
                                loaded = books != null,
                                backdrop = {
                                    val fontScale = LocalDensity.current.fontScale
                                    val strength = settings.readerBackgroundStrength
                                    if (ReaderBackgroundMath.showArt(strength, fontScale, pageImageMode = false)) {
                                        ReaderArtBackground(
                                            slug = fadeThemeId,
                                            strength = strength,
                                            playLoop = MotionPolicy.shouldPlayLibraryLoop(
                                                animatedOptIn = settings.animatedLibraryHeader,
                                                animatorDurationScale = motionScale,
                                                isIdle = true,
                                            ),
                                            modifier = Modifier.fillMaxSize(),
                                            leaseOwner = ArtLoopLease.LIBRARY,
                                        )
                                        Box(
                                            Modifier.fillMaxSize().background(
                                                MaterialTheme.colorScheme.background.copy(
                                                    alpha = ReaderBackgroundMath.textPlateAlpha(
                                                        ReaderBackgroundMath.artAlpha(strength),
                                                    ),
                                                ),
                                            ),
                                        )
                                    }
                                },
                            )
                            Routes.READER -> ReaderScreen(
                                book = openBook,
                                onWord = { title, plain, offset ->
                                    chapterTitle = title
                                    chapterPlain = plain
                                    readAloud(plain, title, offset)
                                },
                                onBack = ::back,
                                reading = reading,
                                chrome = ReaderChrome(
                                    highlight = highlight,
                                    pageTheme = if (dark) PageTheme.DARK else PageTheme.LIGHT,
                                    backgroundStrength = settings.readerBackgroundStrength,
                                    animatedArt = settings.animatedLibraryHeader,
                                    motionScale = motionScale,
                                    themeSlug = fadeThemeId,
                                    speaking = speaking && (playbackChapter < 0 || playbackChapter == chapterIndex),
                                    resumed = resumed,
                                ),
                                onDelete = openBook?.let { book -> { deleteBook(book) } },
                                onLoadPage = { page, width ->
                                    val current = openBook
                                    if (current == null) null
                                    else withContext(Dispatchers.IO) { importer.pageImage(current, page, width) }
                                },
                                zoom = pageZoom,
                                onZoom = { value ->
                                    placeTouched = true
                                    pageZoom = value
                                },
                                onSpeakPlace = { place ->
                                    placeTouched = true
                                    val pageMode = reading?.mode == app.ebook.core.formats.ReadMode.PAGES && (reading?.pageCount ?: 0) > 0
                                    val movedChapter = !pageMode && place.chapter != chapterIndex
                                    if (movedChapter) chapterIndex = place.chapter
                                    if (place.scrollY >= 0) pendingScroll = place.scrollY
                                    val active = speaking || playbackChapter >= 0
                                    if (active && movedChapter) {
                                        pendingNarration = place
                                    } else if (active && pageMode) {
                                        val book = openBook
                                        val page = place.chapter
                                        if (book != null) {
                                            scope.launch {
                                                val text = withContext(Dispatchers.IO) { importer.pageSpeech(book, page) }
                                                val cue = PdfPageSpeech.play(listOf(text), 0)
                                                playbackNotice = cue.message
                                                if (cue.text.isNotBlank()) {
                                                    chapterPlain = cue.text
                                                    readAloud(cue.text, "Page ${page + 1}", null)
                                                }
                                            }
                                        }
                                    } else if (active) {
                                        val text = reportedPlain.ifBlank { chapterPlain }
                                        if (text.isBlank()) {
                                            pendingNarration = place
                                        } else {
                                            val offset = (text.length * place.fraction).toInt().coerceIn(0, (text.length - 1).coerceAtLeast(0))
                                            readAloud(text, reportedTitle.ifBlank { reading?.title }, offset)
                                        }
                                    }
                                },
                                onReimport = openBook?.let { book ->
                                    {
                                        scope.launch {
                                            val repaired = withContext(Dispatchers.IO) { importer.retryPdf(book) }
                                            if (!repaired && book.sourceUri.startsWith("content:")) {
                                                ImportScheduler.enqueue(context, listOf(android.net.Uri.parse(book.sourceUri)))
                                            }
                                        }
                                    }
                                },
                                chapterIndex = chapterIndex,
                                onChapterIndex = { next ->
                                    placeTouched = true
                                    if (next != chapterIndex) {
                                        chapterIndex = next
                                        savedChar = 0
                                        savedSentence = 0
                                    }
                                },
                                scrollY = pendingScroll,
                                onScroll = { y -> pendingScroll = y },
                                onChapterReady = { index, title, plain ->
                                    reportedIndex = index
                                    reportedTitle = title
                                    reportedPlain = plain
                                    if (playbackChapter < 0 || playbackChapter == index) {
                                        chapterTitle = title
                                        chapterPlain = plain
                                    }
                                    val pending = pendingNarration
                                    if (pending != null && pending.chapter == index && (speaking || playbackChapter >= 0)) {
                                        pendingNarration = null
                                        val offset = (plain.length * pending.fraction).toInt().coerceIn(0, (plain.length - 1).coerceAtLeast(0))
                                        readAloud(plain, title, offset)
                                    }
                                },
                                marks = if (playbackChapter < 0 || playbackChapter == chapterIndex) marks else kotlinx.coroutines.flow.flowOf(ReaderMark()),
                                notice = playbackNotice ?: missingCopy,
                                playback = app.ebook.feature.reader.ReaderPlaybackBarState(
                                    playing = speaking,
                                    speed = if (transport == null) savedSpeed else liveSpeed,
                                    enabled = transport != null,
                                    onPlayPause = {
                                        val controls = transport
                                        val pdf = reading?.mode == app.ebook.core.formats.ReadMode.PAGES && (reading?.pageCount ?: 0) > 0
                                        if (speaking && controls != null) {
                                            controls.pause()
                                        } else if (pdf) {
                                            val book = openBook
                                            val page = chapterIndex
                                            if (book != null) {
                                                scope.launch {
                                                    val text = withContext(Dispatchers.IO) { importer.pageSpeech(book, page) }
                                                    val cue = PdfPageSpeech.play(listOf(text), 0)
                                                    if (cue.message != null) {
                                                        playbackNotice = cue.message
                                                    } else {
                                                        playbackNotice = null
                                                        val pageTitle = "Page ${page + 1}"
                                                        chapterTitle = pageTitle
                                                        chapterPlain = cue.text
                                                        reportedPlain = cue.text
                                                        reportedTitle = pageTitle
                                                        readAloud(cue.text, pageTitle, savedChar.takeIf { it > 0 })
                                                        val following = PdfPageSpeech.nextPage(page, reading?.pageCount ?: 0)
                                                        if (following != null) {
                                                            withContext(Dispatchers.IO) { importer.pageSpeech(book, following) }
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            val text = reportedPlain.ifBlank { chapterPlain }
                                            val title = reportedTitle.ifBlank { chapterTitle }
                                            if (text.isBlank()) {
                                                playbackNotice = "This book has no readable text."
                                            } else {
                                                readAloud(text, title, savedChar.takeIf { it > 0 })
                                            }
                                        }
                                    },
                                    onPrevious = {
                                        val pdf = reading?.mode == app.ebook.core.formats.ReadMode.PAGES && (reading?.pageCount ?: 0) > 0
                                        if (pdf) {
                                            val next = app.ebook.feature.reader.ReaderNav.step(chapterIndex, reading?.pageCount ?: 0, -1)
                                            if (next != null) {
                                                placeTouched = true
                                                chapterIndex = next
                                                savedChar = 0
                                                if (speaking || playbackChapter >= 0) {
                                                    val book = openBook
                                                    if (book != null) {
                                                        scope.launch {
                                                            val text = withContext(Dispatchers.IO) { importer.pageSpeech(book, next) }
                                                            val cue = PdfPageSpeech.play(listOf(text), 0)
                                                            playbackNotice = cue.message
                                                            if (cue.text.isNotBlank()) {
                                                                chapterPlain = cue.text
                                                                readAloud(cue.text, "Page ${next + 1}", null)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            transport?.previous()
                                        }
                                    },
                                    onNext = {
                                        val pdf = reading?.mode == app.ebook.core.formats.ReadMode.PAGES && (reading?.pageCount ?: 0) > 0
                                        if (pdf) {
                                            val next = PdfPageSpeech.nextPage(chapterIndex, reading?.pageCount ?: 0)
                                            if (next != null) {
                                                placeTouched = true
                                                chapterIndex = next
                                                savedChar = 0
                                                if (speaking || playbackChapter >= 0) {
                                                    val book = openBook
                                                    if (book != null) {
                                                        scope.launch {
                                                            val text = withContext(Dispatchers.IO) { importer.pageSpeech(book, next) }
                                                            val cue = PdfPageSpeech.play(listOf(text), 0)
                                                            playbackNotice = cue.message
                                                            if (cue.text.isNotBlank()) {
                                                                chapterPlain = cue.text
                                                                readAloud(cue.text, "Page ${next + 1}", null)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            transport?.next()
                                        }
                                    },
                                    onSpeed = { value ->
                                        transport?.setSpeed(value)
                                        scope.launch { disclosure.setPlaybackSpeed(value) }
                                    },
                                    onOpenPlayer = { go(Routes.PLAYER) },
                                ),
                            )
                            Routes.PLAYER -> PlayerScreen(
                                onBack = ::back,
                                bookText = chapterPlain.takeIf { it.isNotBlank() },
                                bookTitle = reading?.title ?: openBook?.title,
                                chapterTitle = chapterTitle,
                                bookId = openBookId,
                            )
                            Routes.SETTINGS -> SettingsScreen(
                                onDisplay = { go(Routes.DISPLAY) },
                                onReadAloud = { go(Routes.SETTINGS_READ_ALOUD) },
                                onNotices = { go(Routes.NOTICES) },
                                onBack = ::back,
                                onPrivacy = {
                                    val url = getString(R.string.privacy_policy_url)
                                    if (url.startsWith("http://") || url.startsWith("https://")) {
                                        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                                    }
                                },
                                onReportVoice = {
                                    sendVoiceReport(this@MainActivity, bookTitle = openBook?.title, sentence = null)
                                },
                            )
                            Routes.DISPLAY -> DisplayScreen(
                                highlight,
                                onHighlightChange = { next -> scope.launch { themePrefs.setHighlight(next) } },
                                animatedLibraryHeader = settings.animatedLibraryHeader,
                                onAnimatedLibraryHeaderChange = { enabled ->
                                    scope.launch { themePrefs.setAnimatedLibraryHeader(enabled) }
                                },
                                readerBackgroundStrength = settings.readerBackgroundStrength,
                                onReaderBackgroundStrength = { value ->
                                    scope.launch { themePrefs.setReaderBackgroundStrength(value) }
                                },
                                onTheme = { go(Routes.THEME) },
                                onBack = ::back,
                            )
                            Routes.THEME -> ThemeScreen(
                                themes,
                                themeId,
                                ThemeFlags.artThemesDefault,
                                appearance = settings.appearance,
                                onSelect = { id -> scope.launch { themePrefs.setArtTheme(id) } },
                                onAppearance = { mode -> scope.launch { themePrefs.setAppearance(mode) } },
                                onBack = ::back,
                            )
                            Routes.SETTINGS_READ_ALOUD -> ReadAloudSettingsScreen(onBack = ::back)
                            Routes.NOTICES -> NoticesScreen(onBack = ::back)
                        }
                        // Same sheet and DataStore flag as the player. First install opens
                        // on the library, before another app can be the first thing to speak
                        // with the system engine. Got it on either host hides both.
                        ReadAloudExplainerHost { known ->
                            ReadAloudDisclosurePreferences.shouldShowOnFirstOpen(
                                explainerDismissed = known,
                                atStartDestination = stack.last() == Routes.LIBRARY,
                            ) || (
                                stack.last() == Routes.READER &&
                                    ReadAloudDisclosurePreferences.shouldShowExplainer(known, voiceKind)
                                )
                        }
                    }
                }
            }
        }
    }
}

private data class PendingRead(val text: String, val title: String?, val fromSource: Int?)

private fun sendVoiceReport(context: android.content.Context, bookTitle: String?, sentence: String?) {
    val email = context.getString(R.string.voice_report_email)
    @Suppress("DEPRECATION")
    val version = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty()
    val body = app.ebook.feature.player.VoiceReport.message(version, bookTitle, sentence)
    val subject = "Ebook Reader voice problem"
    val uri = android.net.Uri.parse(
        "mailto:$email?subject=${android.net.Uri.encode(subject)}&body=${android.net.Uri.encode(body)}",
    )
    val intent = android.content.Intent(android.content.Intent.ACTION_SENDTO, uri)
    runCatching { context.startActivity(intent) }
}

object Routes {
    const val LIBRARY = "library"
    const val READER = "reader"
    const val PLAYER = "player"
    const val SETTINGS = "settings"
    const val DISPLAY = "settings/display"
    const val THEME = "settings/display/theme"
    const val NOTICES = "settings/notices"
    const val SETTINGS_READ_ALOUD = "settings/read-aloud"
}
