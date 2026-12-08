// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import android.os.Bundle
import android.util.Log
import android.os.StrictMode
import androidx.activity.compose.BackHandler
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
import app.ebook.core.model.BookFormat
import app.ebook.core.model.Locator
import app.ebook.core.model.LocatorMigration
import app.ebook.core.model.NarrationGate
import app.ebook.core.model.isFixedPage
import app.ebook.core.model.placeMediaType
import app.ebook.core.model.NarrationRuns
import app.ebook.core.model.NarrationSource
import app.ebook.core.model.PageTurn
import app.ebook.core.model.readsAsText
import app.ebook.feature.library.LibraryScreen
import app.ebook.feature.player.ListenStart
import app.ebook.feature.player.ReadAloudHost
import app.ebook.feature.player.ReadAloudStart
import app.ebook.feature.player.ReadAloudTextRequests
import app.ebook.feature.reader.ChapterAdvance
import app.ebook.feature.reader.PageStart
import app.ebook.feature.reader.ReaderAnchor
import app.ebook.feature.reader.ReaderChrome
import app.ebook.feature.reader.ReaderRoute
import app.ebook.feature.reader.ReaderLayout
import app.ebook.feature.reader.ReadingMode
import app.ebook.feature.reader.ReaderMark
import app.ebook.feature.reader.ReaderSession
import app.ebook.feature.reader.SpeechController
import app.ebook.feature.reader.SystemReaderClock
import app.ebook.feature.reader.turnedLocator
import app.ebook.tts.BundledVoiceState
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.bundledVoicePreferences
import app.ebook.ui.theme.ReaderPageChoice
import app.ebook.importing.DeviceBookImporter
import app.ebook.importing.ImportDocumentsContract
import app.ebook.importing.ImportScheduler
import app.ebook.tts.playback.PlaybackRate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // The navigator fragment is recreated inside super.onCreate. Its factory
        // has to be installed first. After a process death the publication is
        // gone, so the unrestorable fragment state is dropped instead of crash-looping.
        app.ebook.feature.reader.ReadiumRestore.install(supportFragmentManager)
        app.ebook.feature.reader.ReadiumRestore.dropIfUnrestorable(savedInstanceState)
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
            val requestedBook = (context as? android.app.Activity)?.intent?.getStringExtra("ebook_open_id")
            var openBookId by rememberSaveable { mutableStateOf(requestedBook) }
            var boundBook by remember { mutableStateOf<String?>(null) }
            var placedFor by remember { mutableStateOf<String?>(null) }
            var placedLocator by remember { mutableStateOf<app.ebook.core.model.Locator?>(null) }
            val shelf = books.orEmpty()
            val openBook = shelf.firstOrNull { it.id == openBookId }
            DisposableEffect(openBook?.id, openBook?.format) {
                CrashLog.bookFormat = openBook?.format?.name.orEmpty()
                onDispose { CrashLog.bookFormat = "" }
            }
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
                if (loaded != null && book != null && book.title != loaded.title) {
                    books = withContext(Dispatchers.IO) { importer.books() }
                }
                missingCopy = if (book != null && loaded == null) {
                    "That book’s copy is missing or can’t be opened."
                } else {
                    null
                }
            }
            var loggedOpen by remember { mutableStateOf<String?>(null) }
            var openMark by remember(openBookId) { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
            LaunchedEffect(reading, openBookId) {
                val book = openBook ?: return@LaunchedEffect
                if (reading == null || loggedOpen == book.id) return@LaunchedEffect
                loggedOpen = book.id
                val copyDir = book.readingCopyPath?.let { java.io.File(it) }
                val bytes = listOf("source.bin", "book.epub").firstNotNullOfOrNull { leaf ->
                    copyDir?.let { java.io.File(it, leaf) }?.takeIf { file -> file.isFile }?.length()
                } ?: 0L
                app.ebook.qa.QaRuntime.bookOpen(
                    format = book.format.name,
                    fileName = importer.originalName(book),
                    bytes = bytes,
                    firstPageMs = android.os.SystemClock.elapsedRealtime() - openMark,
                )
            }
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) {
                    importer.dropUnfinished()
                    importer.repairLegacyFixedLayout()
                }
                books = withContext(Dispatchers.IO) { importer.books() }
            }
            val notificationPermission = rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
            ) { }
            val importLauncher = rememberLauncherForActivityResult(ImportDocumentsContract()) { uris ->
                if (uris.isEmpty()) return@rememberLauncherForActivityResult
                ImportScheduler.enqueue(context, uris)
            }
            val themeId = settings.resolvedArtThemeId()
            val highlight = settings.highlight()
            var stack by rememberSaveable { mutableStateOf(listOf(Routes.LIBRARY)) }
            var chapterTitle by remember { mutableStateOf<String?>(null) }
            var chapterPlain by remember { mutableStateOf("") }
            LaunchedEffect(openBookId, chapterPlain) {
                val shown = chapterPlain
                if (openBookId == null || shown.isBlank()) return@LaunchedEffect
                Log.i(
                    "EbookTts",
                    "page-shown chars=${shown.length} head=${shown.take(32).replace('\n', ' ')}",
                )
            }
            var chapterPlan by remember { mutableStateOf(ReadAloudTextRequests.plan("")) }
            var planFor by remember { mutableStateOf("") }
            LaunchedEffect(chapterPlain) {
                val text = chapterPlain
                val built = withContext(Dispatchers.Default) { ReadAloudTextRequests.plan(text) }
                if (chapterPlain != text) return@LaunchedEffect
                chapterPlan = built
                planFor = text
            }
            var resumed by remember { mutableStateOf(true) }
            var transport by remember { mutableStateOf(ReadAloudHost.connected()) }
            val idleHighlight = remember { kotlinx.coroutines.flow.MutableStateFlow<app.ebook.tts.WordHighlight?>(null) }
            val idlePlaying = remember { kotlinx.coroutines.flow.MutableStateFlow(false) }
            val idleSentence = remember { kotlinx.coroutines.flow.MutableStateFlow(0) }
            val speaking by (transport?.isPlaying ?: idlePlaying).collectAsState()
            var playedThisVisit by remember(openBookId) { mutableStateOf(false) }
            LaunchedEffect(speaking, openBookId) {
                if (speaking) playedThisVisit = true
            }
            val sentenceIndex by (transport?.sentenceIndex ?: idleSentence).collectAsState()
            val bridge = remember { BridgeTts() }
            val positions = remember { context.readingPositionStore() }
            val session = viewModel(key = openBookId ?: "shelf") {
                ReaderSession(SpeechController(bridge), SystemReaderClock())
            }
            // Rotation keeps this ViewModel and drops the old bridge. Bind the bridge
            // this composition owns, or Play logs and never synthesizes.
            SideEffect { session.bind(bridge) }
            val place by session.state.collectAsState()
            val chapterIndex = place.locator.chapterIndex()
            val pendingScroll = place.locator.scrollY()
            val savedChar = place.locator.charOffset()
            val savedSentence = place.locator.sentenceIndex()
            val pageZoom = place.locator.zoom()
            LaunchedEffect(openBook?.id, openBook?.format, openBook?.lastLocator) {
                val book = openBook ?: return@LaunchedEffect
                val switching = boundBook != book.id
                if (place.touched && !switching) return@LaunchedEffect
                val stored = LocatorMigration.resolve(
                    positions.storedText(book.id),
                    book.lastLocator?.json,
                    book.format,
                ) ?: if (book.format.isFixedPage()) {
                    Locator.fixed(0, 0, book.format.placeMediaType())
                } else {
                    Locator.reflowStart()
                }
                val live = app.ebook.feature.player.LivePlace.mark
                if (live != null && live.bookId != book.id) app.ebook.feature.player.LivePlace.clear()
                // The saved locator is the last page on screen. A playback mark
                // must not reopen the book at an older playhead.
                val locator = stored
                session.restore(locator, force = switching)
                placedLocator = locator
                placedFor = book.id
                boundBook = book.id
                val layout = ReadingMode.opening(
                    book.format.readsAsText(),
                    session.state.value.locator.readerLayout(),
                    settings.readerLayout,
                )
                session.setLayout(layout, touch = false)
                val parked = session.state.value.locator
                positions.writeLocator(book.id, parked)
                withContext(Dispatchers.IO) { importer.rememberPlace(book.id, parked.json()) }
            }
            LaunchedEffect(openBook?.id, settings.readerLayout, place.ready) {
                val book = openBook ?: return@LaunchedEffect
                if (!place.ready || place.touched) return@LaunchedEffect
                val layout = ReadingMode.opening(
                    book.format.readsAsText(),
                    place.locator.readerLayout(),
                    settings.readerLayout,
                )
                if (place.layout != layout) session.setLayout(layout, touch = false)
            }
            LaunchedEffect(place.locator.href, openBookId) {
                val id = openBookId ?: return@LaunchedEffect
                app.ebook.feature.player.LivePlace.noteHref(id, place.locator.href)
            }
            LaunchedEffect(place.ready, place.locator, openBookId, resumed) {
                if (!place.ready || !resumed) return@LaunchedEffect
                val id = openBookId ?: return@LaunchedEffect
                val locator = place.locator.withReaderLayout(place.layout.name)
                positions.writeLocator(id, locator)
                withContext(Dispatchers.IO) { importer.rememberPlace(id, locator.json()) }
            }
            LaunchedEffect(speaking, sentenceIndex, chapterPlan) {
                if (!speaking) return@LaunchedEffect
                val offset = chapterPlan.utterances.getOrNull(sentenceIndex)?.sourceRange?.start ?: return@LaunchedEffect
                session.noteSpoken(sentenceIndex, offset, chapterPlain)
            }
            var playbackChapter by remember(openBookId) { mutableIntStateOf(-1) }
            LaunchedEffect(speaking) {
                if (!speaking) playbackChapter = -1
            }
            val narrationRuns = remember(openBookId) { NarrationRuns() }
            var pdfSpeech by remember(openBookId) { mutableStateOf<Job?>(null) }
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
            val spokenMark by marks.collectAsState(initial = ReaderMark())
            LaunchedEffect(spokenMark.wordStart, spokenMark.sentence?.start) {
                if (spokenMark.wordStart == null && spokenMark.sentence == null) return@LaunchedEffect
                Log.i(
                    "EbookTts",
                    "highlight word=${spokenMark.wordStart ?: -1} sentence=${spokenMark.sentence?.start ?: -1}",
                )
            }
            val idleEnded = remember { MutableStateFlow(false) }
            val ended by (transport?.ended ?: idleEnded).collectAsState()
            val disclosure = remember { context.readAloudDisclosurePreferences() }
            val idleSpeed = remember { MutableStateFlow(PlaybackRate.TRACK) }
            val liveSpeed by (transport?.speed ?: idleSpeed).collectAsState()
            val savedSpeed by disclosure.playbackSpeed.collectAsState(initial = PlaybackRate.TRACK)
            val continueWhileTurning by disclosure.continueWhileTurning.collectAsState(initial = false)
            val usePreviousReader by disclosure.usePreviousReader.collectAsState(initial = false)
            var playbackNotice by remember { mutableStateOf<String?>(null) }
            var readiumIncompatible by remember(openBookId) { mutableStateOf(false) }
            val readiumAnchor = remember { ReaderAnchor() }
            LaunchedEffect(continueWhileTurning) { session.setContinueWhenTurning(continueWhileTurning) }
            LaunchedEffect(place.voiceFollow) {
                app.ebook.qa.QaRuntime.event("voice", mapOf("follow" to place.voiceFollow.name))
            }
            LaunchedEffect(usePreviousReader, readiumIncompatible) {
                session.setLegacyReader(usePreviousReader || readiumIncompatible)
            }
            LaunchedEffect(openBook?.id, openBook?.readingCopyPath) {
                val book = openBook ?: return@LaunchedEffect
                val failed = withContext(Dispatchers.IO) { importer.readiumFailed(book) }
                readiumIncompatible = failed
                playbackNotice = if (failed) COMPATIBILITY_READER else {
                    if (playbackNotice == COMPATIBILITY_READER) null else playbackNotice
                }
            }
            fun parked(chapter: Int, scrollY: Int, fraction: Float, charOffset: Int): Locator {
                val format = openBook?.format ?: BookFormat.EPUB
                return turnedLocator(format, chapter, scrollY, fraction, charOffset, session.state.value.locator.zoom())
            }
            val dismissed by produceState<Boolean?>(null, disclosure) {
                disclosure.explainerDismissed.collect { value = it }
            }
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
            fun readAloud(text: String, title: String?, fromSource: Int?, source: NarrationSource?): Boolean {
                if (source != null && !NarrationGate.startsSpeech(source)) return false
                if (source == null && !speaking) return false
                if (text.isBlank()) return false
                val reason = ReadAloudDisclosurePreferences.playbackBlockReason(dismissed, voiceKind)
                if (reason != null) {
                    playbackNotice = reason
                    pendingRead = PendingRead(text, title, fromSource, source ?: NarrationSource.PLAY_BUTTON)
                    return false
                }
                playbackNotice = null
                pendingRead = null
                playbackChapter = chapterIndex
                val bookTitle = reading?.title ?: openBook?.title ?: "Book"
                val bookId = openBookId
                val cachedPlan = chapterPlan
                val cachedFor = planFor
                scope.launch(Dispatchers.Default) {
                    try {
                    val covered = cachedPlan.utterances.lastOrNull()?.sourceRange?.end ?: 0
                    val plan = if (
                        text == cachedFor &&
                        cachedPlan.utterances.isNotEmpty() &&
                        covered >= text.length * 8 / 10
                    ) {
                        cachedPlan
                    } else {
                        ReadAloudTextRequests.plan(text)
                    }
                    if (plan.utterances.isEmpty()) return@launch
                    val controls = ReadAloudHost.connect(context)
                    val saved = disclosure.playbackSpeed.first()
                    val located = fromSource?.let { ReadAloudTextRequests.locate(plan, it) }
                    android.util.Log.i(
                        "EbookTts",
                        "offset→index offset=${fromSource ?: -1} index=${located?.first ?: "none"} " +
                            "href=${session.state.value.locator.href} chars=${text.length} " +
                            "sentences=${plan.utterances.size} " +
                            "last=${plan.utterances.lastOrNull()?.sourceRange?.end ?: 0}",
                    )
                    val loadedCount = controls.sentenceCount()
                    val same = bookId != null &&
                        controls.session()?.bookId == bookId &&
                        controls.session()?.chapterTitle == title &&
                        loadedCount == plan.utterances.size &&
                        (located == null || located.first < loadedCount) &&
                        controls.ended.value == false
                    when (ReadAloudStart.choose(same, fromSource)) {
                        ListenStart.SEEK -> {
                            if (located != null) controls.seekToWord(located.first, located.second)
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
            fun speakPdf(start: Int, source: NarrationSource?, fromStart: Boolean = false) {
                if (source != null && !NarrationGate.startsSpeech(source)) return
                if (source == null && !speaking) return
                val book = openBook ?: return
                val count = reading?.pageCount ?: return
                if (start >= count) return
                val token = narrationRuns.open()
                pdfSpeech?.cancel()
                // pageSpeech suspends for OCR. The highlight follower writes the
                // playhead into the locator during that gap, so a tap at 330 was
                // spoken from 41. The tap's offset has to be the one tapWord just set.
                val tappedOffset = if (source == app.ebook.core.model.NarrationSource.TAP_WORD) {
                    session.state.value.locator.inPageOffset()
                } else {
                    null
                }
                pdfSpeech = scope.launch {
                    var page = start
                    var skipped = 0
                    while (page < count && coroutineContext[Job]?.isActive != false && narrationRuns.isCurrent(token)) {
                        val text = withContext(Dispatchers.IO) { importer.pageSpeech(book, page) }
                        if (coroutineContext[Job]?.isActive == false || !narrationRuns.isCurrent(token)) return@launch
                        val cue = PdfPageSpeech.play(listOf(text), 0)
                        if (cue.text.isNotBlank()) {
                            playbackNotice = if (skipped > 0) PdfPageSpeech.EMPTY_MESSAGE else null
                            val pageTitle = "Page ${page + 1}"
                            chapterTitle = pageTitle
                            chapterPlain = cue.text
                            reportedPlain = cue.text
                            reportedTitle = pageTitle
                            // Read the tap before notePlace. notePlace used to write offset 0 first,
                            // so a word at 1381 started at the top of the page.
                            val onThisPage = tappedOffset
                                ?: session.state.value.locator.takeIf { it.pageIndex() == page }?.inPageOffset()
                            val resume = PdfSpeakOffset.chars(
                                source,
                                fromStart,
                                freshPage = session.pendingPageStart(),
                                onPage = onThisPage,
                            )
                            val spoken = cue.text
                            val prefix = text.takeWhile { it.isWhitespace() }.length
                            val spokenAt = resume?.minus(prefix)?.coerceAtLeast(0)
                            session.notePlace(parked(page, 0, 0f, resume ?: 0))
                            Log.i("EbookTts", "page-play index=$page fromStart=$fromStart offset=${spokenAt ?: -1}")
                            readAloud(spoken, pageTitle, spokenAt, source)
                            val follow = page + 1
                            if (follow < count && narrationRuns.isCurrent(token)) {
                                withContext(Dispatchers.IO) { importer.pageSpeech(book, follow) }
                            }
                            return@launch
                        }
                        skipped++
                        playbackNotice = PdfPageSpeech.EMPTY_MESSAGE
                        session.notePlace(parked(page, 0, 0f, 0))
                        page++
                    }
                }
            }
            LaunchedEffect(stack.last()) {
                if (stack.last() != Routes.READER && stack.last() != Routes.PLAYER) return@LaunchedEffect
                withContext(Dispatchers.IO) {
                    runCatching { ReadAloudHost.warm(context) }
                }
            }
            LaunchedEffect(stack.last(), openBookId, reportedPlain, reportedTitle, voiceKind, dismissed, speaking, place.play) {
                if (stack.last() != Routes.READER || speaking) return@LaunchedEffect
                // Play was pressed and the page text is still being read (OCR).
                // Preparing now loads a paused session over the play that is about to start.
                if (place.play == ReaderSession.Play.PLAYING) return@LaunchedEffect
                val text = reportedPlain
                val bookId = openBookId
                if (text.isBlank() || bookId == null) return@LaunchedEffect
                // Pause must not load another resource over the chapter that just stopped.
                if (place.play == app.ebook.feature.reader.ReaderSession.Play.PAUSED) {
                    val live = ReadAloudHost.connected()
                    if (live?.session()?.bookId == bookId && live.sentenceCount() > 0) return@LaunchedEffect
                }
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
                readAloud(pending.text, pending.title, pending.fromSource, pending.source)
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
            LaunchedEffect(ended, playbackChapter, reading?.chapters?.size, reading?.pageCount, openBookId, place.legacyReader, readiumIncompatible) {
                if (!ended) {
                    requestedNext = -1
                    return@LaunchedEffect
                }
                val pages = reading?.mode == app.ebook.core.formats.ReadMode.PAGES && (reading?.pageCount ?: 0) > 0
                val count = if (pages) reading?.pageCount ?: return@LaunchedEffect else reading?.chapters?.size ?: return@LaunchedEffect
                val next = if (pages) PdfPageSpeech.nextPage(chapterIndex, count) else ChapterAdvance.next(chapterIndex, count)
                if (next == null) {
                    playbackChapter = -1
                    return@LaunchedEffect
                }
                if (transport?.session()?.bookId != openBookId) return@LaunchedEffect
                val bookNow = openBook
                val readiumActive = bookNow != null && ReaderRoute.opensNewReader(
                    bookNow.format,
                    readiumIncompatible,
                    bookNow.readingCopyPath?.let { java.io.File(it, "book.epub").isFile } == true,
                )
                if (!pages && readiumActive) return@LaunchedEffect
                if (requestedNext == next) return@LaunchedEffect
                requestedNext = next
                val locator = parked(next, 0, 0f, 0)
                if (pages) {
                    val at = session.state.value.locator.inPageOffset()
                    val pageLength = chapterPlain.length
                    if (!app.ebook.core.formats.PdfPageSpeech.reachedEnd(at, pageLength)) {
                        android.util.Log.i("EbookTts", "page-follow skip offset=$at chars=$pageLength")
                        return@LaunchedEffect
                    }
                    if (session.state.value.voiceFollow == app.ebook.feature.reader.ReaderSession.VoiceFollow.FOLLOWING) {
                        session.follow(NarrationSource.AUTO_FOLLOW, locator, "page", "Page ${next + 1}")
                    }
                } else {
                    session.notePlace(locator)
                }
                if (!pages && prefetchedNext == next && prefetchedPlain.isNotBlank()) {
                    reportedIndex = next
                    reportedTitle = prefetchedTitle
                    reportedPlain = prefetchedPlain
                }
            }
            LaunchedEffect(requestedNext, reportedIndex, reportedPlain) {
                val pages = reading?.mode == app.ebook.core.formats.ReadMode.PAGES && (reading?.pageCount ?: 0) > 0
                if (pages) return@LaunchedEffect
                val next = requestedNext
                if (next < 0 || reportedIndex != next || reportedPlain.isBlank()) return@LaunchedEffect
                chapterTitle = reportedTitle
                chapterPlain = reportedPlain
                session.follow(
                    NarrationSource.AUTO_FOLLOW,
                    session.state.value.locator,
                    reportedPlain,
                    reportedTitle,
                )
            }
            LaunchedEffect(requestedBook, books) {
                val id = requestedBook ?: return@LaunchedEffect
                if (books.orEmpty().none { it.id == id }) return@LaunchedEffect
                if (openBookId != id) openBookId = id
                if (stack.last() != Routes.READER) stack = stack + Routes.READER
            }
            fun go(r: String) { stack = stack + r }
            fun back() {
                if (stack.size <= 1) return
                if (stack.last() == Routes.READER) {
                    openBookId = null
                    app.ebook.feature.player.LivePlace.clear()
                    app.ebook.feature.reader.ReadiumRestore.lastRestoreKey = null
                }
                stack = stack.dropLast(1)
            }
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
                val state = session.state.value
                scope.launch {
                    val visible = readiumAnchor.captureVisible?.invoke()
                    val base = state.locator.withReaderLayout(state.layout.name)
                    val locator = if (visible != null && visible.text.isNotBlank() && visible.charOffset > 1) {
                        base.copy(href = visible.href.ifBlank { base.href })
                            .withResume(visible.charOffset, base.sentenceIndex(), visible.text)
                    } else {
                        base
                    }
                    positions.writeLocator(id, locator)
                    withContext(Dispatchers.IO) { importer.rememberPlace(id, locator.json()) }
                }
            }
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                val id = openBookId ?: return@LifecycleEventEffect
                val state = session.state.value
                val locator = state.locator.withReaderLayout(state.layout.name)
                scope.launch {
                    positions.writeLocator(id, locator)
                    withContext(Dispatchers.IO) { importer.rememberPlace(id, locator.json()) }
                }
            }
            val pageModeNow = reading?.mode == app.ebook.core.formats.ReadMode.PAGES && (reading?.pageCount ?: 0) > 0
            bridge.onStart = { request ->
                playbackChapter = request.locator.chapterIndex()
                if (pageModeNow) {
                    val pageOffset = request.locator.inPageOffset()
                    app.ebook.testlog.TestLog.finishPending(
                        if (request.startAtLocator) "started at offset $pageOffset" else "resumed",
                    )
                    speakPdf(request.locator.pageIndex(), request.source, request.startAtLocator)
                } else {
                    val offset = request.locator.charOffset()
                    val from = if (request.startAtLocator) offset else offset.takeIf { it > 0 }
                    app.ebook.testlog.TestLog.finishPending("started at offset ${from ?: 0}")
                    app.ebook.testlog.TestLog.livePlayhead = from ?: offset
                    readAloud(request.text, request.title, from, request.source)
                }
            }
            bridge.onPause = {
                pdfSpeech?.cancel()
                transport?.pause()
                playbackChapter = -1
            }
            bridge.onSeekTo = { target ->
                val placeNow = session.state.value.locator
                playbackChapter = placeNow.chapterIndex()
                val controls = transport
                if (pageModeNow) {
                    speakPdf(placeNow.pageIndex(), null)
                } else if (controls != null && controls.session()?.bookId == openBookId) {
                    val source = target.sourceChar
                    val located = source?.let { ReadAloudTextRequests.locate(chapterPlan, it) }
                    if (located != null) {
                        controls.seekTo(app.ebook.core.model.SeekTo(located.first, located.second))
                    } else {
                        controls.seekTo(target)
                    }
                } else if (target.sourceChar != null) {
                    readAloud(reportedPlain.ifBlank { chapterPlain }, reportedTitle, target.sourceChar, null)
                } else {
                    readAloud(reportedPlain, reportedTitle, target.spokenOffset.takeIf { it > 0 }, null)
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
                        Box(Modifier.fillMaxSize()) {
                        when (stack.last()) {
                            Routes.LIBRARY -> LibraryScreen(
                                shelf,
                                onImport = { importLauncher.launch(true) },
                                onOpenBook = { book ->
                                    val root = book.readingCopyPath?.let { path -> java.io.File(path) }
                                    val bytes = root?.let { dir ->
                                        java.io.File(dir, "source.bin").takeIf { it.isFile }?.length()
                                            ?: java.io.File(dir, "book.epub").takeIf { it.isFile }?.length()
                                    } ?: 0L
                                    app.ebook.testlog.TestLog.event(
                                        "open",
                                        "format=${book.format.name} bytes=$bytes",
                                        "reader opens",
                                        "reader opens",
                                    )
                                    app.ebook.testlog.TestLog.liveLocator = book.format.name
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
                            Routes.READER -> {
                                val heard by (transport?.highlight ?: idleHighlight).collectAsState()
                                val spoken = heard
                                val heardIndex = spoken?.sentenceIndex ?: sentenceIndex
                                val utterance = chapterPlan.utterances.getOrNull(heardIndex)
                                val word = if (spoken != null && spoken.sentenceIndex == heardIndex) {
                                    ReadAloudTextRequests.plainWord(chapterPlan, heardIndex, spoken.word)
                                } else {
                                    null
                                }
                                val pageHighlight = if (utterance == null) {
                                    place.locator.charOffset()
                                } else {
                                    app.ebook.tts.playback.HighlightSync.displayOffset(
                                        utterance.sourceRange.start,
                                        utterance.sourceRange.end,
                                        word?.start,
                                    )
                                }
                                LaunchedEffect(pageHighlight, word, speaking) {
                                    if (speaking && !pageModeNow && chapterPlain.isNotBlank() && pageHighlight > 0) {
                                        session.noteSpoken(heardIndex, pageHighlight, chapterPlain)
                                    }
                                    if (!speaking && word == null) return@LaunchedEffect
                                    val snippet = word?.let { range ->
                                        val end = range.end.coerceAtMost(chapterPlain.length)
                                        if (range.start in chapterPlain.indices && end > range.start) {
                                            chapterPlain.substring(range.start, end).take(24)
                                        } else {
                                            ""
                                        }
                                    }.orEmpty()
                                    app.ebook.testlog.TestLog.liveWord = if (snippet.isBlank()) "offset=$pageHighlight" else snippet
                                    app.ebook.testlog.TestLog.event(
                                        "highlight",
                                        "offset=$pageHighlight",
                                        "mark follows playhead offset $pageHighlight",
                                        if (snippet.isBlank()) "offset=$pageHighlight" else "offset=$pageHighlight word=$snippet",
                                    )
                                }
                                LaunchedEffect(pageHighlight, speaking, pageModeNow) {
                                    if (!pageModeNow || !speaking) return@LaunchedEffect
                                    if (session.state.value.voiceFollow != app.ebook.feature.reader.ReaderSession.VoiceFollow.FOLLOWING) {
                                        return@LaunchedEffect
                                    }
                                    val loc = session.state.value.locator
                                    if (loc.inPageOffset() == pageHighlight) return@LaunchedEffect
                                    session.notePlace(loc.withInPageOffset(pageHighlight), touch = false)
                                }
                                ReaderScreen(
                                book = openBook,
                                onWord = { title, plain, offset ->
                                    chapterTitle = title
                                    chapterPlain = plain
                                    reportedPlain = plain
                                    val word = app.ebook.testlog.TestJournal.snippet(
                                        plain.substring(offset.coerceIn(0, plain.length)).take(24),
                                    )
                                    app.ebook.testlog.TestLog.liveTap = "$word @$offset"
                                    app.ebook.testlog.TestLog.begin("tap", "word=$word", "start at offset $offset")
                                    session.tapWord(plain, offset, title)
                                },
                                onReportProblem = { go(Routes.TEST_LOG) },
                                onBack = ::back,
                                reading = reading,
                                chrome = ReaderChrome(
                                    highlight = highlight,
                                    pageTheme = (
                                        settings.readerPageChoice
                                            ?: if (dark) ReaderPageChoice.DARK else ReaderPageChoice.LIGHT
                                        ).pageTheme(dark),
                                    backgroundStrength = settings.readerBackgroundStrength,
                                    animatedArt = settings.animatedLibraryHeader,
                                    motionScale = motionScale,
                                    themeSlug = fadeThemeId,
                                    speaking = speaking,
                                    resumed = resumed,
                                    textPercent = settings.readerTextPercent,
                                ),
                                onDelete = openBook?.let { book -> { deleteBook(book) } },
                                onLoadPage = { page, width ->
                                    val current = openBook
                                    if (current == null) null
                                    else withContext(Dispatchers.IO) { importer.pageImage(current, page, width) }
                                },
                                onLoadLayout = { page ->
                                    val current = openBook
                                    if (current == null) null
                                    else withContext(Dispatchers.IO) { importer.pageLayout(current, page) }
                                },
                                spokenText = chapterPlain,
                                zoom = pageZoom,
                                onZoom = { value -> session.setZoom(value) },
                                onSpeakPlace = { turned, kind ->
                                    val pageMode = reading?.mode == app.ebook.core.formats.ReadMode.PAGES && (reading?.pageCount ?: 0) > 0
                                    val movedChapter = turned.chapter != chapterIndex
                                    val text = reportedPlain.ifBlank { chapterPlain }
                                    val char = NarrationGate.resumeChar(text.length, turned.fraction)
                                    val next = parked(turned.chapter, turned.scrollY, turned.fraction, char)
                                    val spoken = when {
                                        pageMode -> "page"
                                        movedChapter || text.isBlank() -> ""
                                        else -> text
                                    }
                                    session.turn(kind, next, spoken)
                                    val action = if (kind == PageTurn.SWIPE) "swipe" else "arrow"
                                    app.ebook.testlog.TestLog.event(
                                        action,
                                        kind.name,
                                        "page ${turned.chapter}",
                                        "page ${session.state.value.locator.chapterIndex()}",
                                    )
                                    Log.i("EbookTts", "page-turn kind=$kind page=${turned.chapter}")
                                    app.ebook.qa.QaRuntime.event("page-turn", mapOf("kind" to kind.name))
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
                                    if (next != chapterIndex) session.notePlace(parked(next, 0, 0f, 0))
                                },
                                scrollY = pendingScroll,
                                onScroll = { y -> session.noteScroll(y, null) },
                                onChapterReady = { index, title, plain ->
                                    reportedIndex = index
                                    reportedTitle = title
                                    reportedPlain = plain
                                    chapterTitle = title
                                    chapterPlain = plain
                                    if (session.state.value.pendingSeek && session.state.value.locator.chapterIndex() == index) {
                                        session.onTextReady(plain, title)
                                    }
                                },
                                layout = place.layout,
                                onLayout = { chosen ->
                                    Log.i("EbookTts", "reader-layout ${chosen.name}")
                                    session.setLayout(chosen)
                                    session.notePlace(session.state.value.locator.withReaderLayout(chosen.name))
                                    scope.launch { themePrefs.setReaderLayout(chosen.name) }
                                    app.ebook.testlog.TestLog.event("mode", chosen.name, chosen.name, chosen.name)
                                },
                                chromeVisible = place.chromeVisible,
                                onToggleChrome = { session.toggleChrome() },
                                readiumFile = openBook?.let { book ->
                                    if (boundBook != book.id) return@let null
                                    val copy = book.readingCopyPath
                                        ?.let { java.io.File(it, "book.epub") }
                                        ?.takeIf { it.isFile }
                                    if (
                                        place.ready && copy != null &&
                                        ReaderRoute.opensNewReader(book.format, readiumIncompatible, hasEpubCopy = true)
                                    ) {
                                        copy
                                    } else {
                                        null
                                    }
                                },
                                initialLocator = if (placedFor == openBook?.id) placedLocator else null,
                                onReadiumMoved = { locator ->
                                    val kept = locator.carrySpokenPlace(session.state.value.locator)
                                    session.notePlace(kept, touch = false)
                                },
                                onReadiumTurned = { locator, text ->
                                    val kept = locator.carrySpokenPlace(session.state.value.locator)
                                    session.turn(PageTurn.SWIPE, kept, text)
                                    app.ebook.testlog.TestLog.event(
                                        "arrow",
                                        kept.href,
                                        "href=${kept.href}",
                                        "href=${kept.href}",
                                    )
                                    Log.i("EbookTts", "readium-turn href=${locator.href}")
                                    app.ebook.qa.QaRuntime.event("page-turn", mapOf("kind" to "SWIPE"))
                                },
                                onReadiumVisible = { text, offset, token ->
                                    if (text.isNotBlank()) {
                                        chapterPlain = text
                                        reportedPlain = text
                                    }
                                    session.armVisible(text, offset, token)
                                },
                                visibleToken = { session.visibleToken() },
                                readiumAnchor = readiumAnchor,
                                onReadiumText = { text ->
                                    if (text.isNotBlank()) {
                                        chapterPlain = text
                                        reportedPlain = text
                                    }
                                },
                                onReadiumFailed = { message, restricted ->
                                    if (restricted) {
                                        playbackNotice = message
                                    } else {
                                        playbackNotice = COMPATIBILITY_READER
                                        readiumIncompatible = true
                                        session.setLegacyReader(true)
                                        app.ebook.qa.QaRuntime.event("readium-fallback", mapOf("format" to openBook?.format?.name.orEmpty()))
                                        openBook?.let { book ->
                                            scope.launch(Dispatchers.IO) { importer.markReadiumFailed(book) }
                                        }
                                    }
                                },
                                voiceFollow = place.voiceFollow,
                                onRejoinVoice = { session.rejoinVoice() },
                                highlightOffset = pageHighlight,
                                narrationEnded = ended && playedThisVisit && !pageModeNow,
                                continueReading = place.continueWhenTurning,
                                onLeftPage = {
                                    session.pause()
                                    transport?.pause()
                                    pdfSpeech?.cancel()
                                },
                                onNarrationChapter = { text, href ->
                                    chapterPlain = text
                                    reportedPlain = text
                                    val current = session.state.value.locator
                                    val next = if (href.isBlank()) current else current.copy(href = href, progression = 0.0)
                                    session.follow(
                                        app.ebook.core.model.NarrationSource.AUTO_FOLLOW,
                                        next,
                                        text,
                                        reading?.title,
                                    )
                                },
                                textPercent = settings.readerTextPercent,
                                onTextPercent = { percent -> scope.launch { themePrefs.setReaderTextPercent(percent) } },
                                pageChoice = settings.readerPageChoice
                                    ?: if (dark) ReaderPageChoice.DARK else ReaderPageChoice.LIGHT,
                                onPageChoice = { choice -> scope.launch { themePrefs.setReaderPageChoice(choice) } },
                                throughPages = settings.showArtThroughPages,
                                onThroughPages = { enabled -> scope.launch { themePrefs.setShowArtThroughPages(enabled) } },
                                compatibilityFallback = readiumIncompatible,
                                onTryReadiumAgain = {
                                    readiumIncompatible = false
                                    session.setLegacyReader(usePreviousReader)
                                    playbackNotice = null
                                    openBook?.let { book ->
                                        scope.launch(Dispatchers.IO) { importer.clearReadiumFailed(book) }
                                    }
                                },
                                marks = marks,
                                notice = playbackNotice ?: missingCopy,
                                playback = app.ebook.feature.reader.ReaderPlaybackBarState(
                                    playing = speaking,
                                    speed = if (transport == null) savedSpeed else liveSpeed,
                                    enabled = transport != null,
                                    onPlayPause = {
                                        val pdf = reading?.mode == app.ebook.core.formats.ReadMode.PAGES && (reading?.pageCount ?: 0) > 0
                                        app.ebook.qa.QaRuntime.event(if (speaking) "pause" else "play")
                                        if (speaking) {
                                            app.ebook.testlog.TestLog.event("pause", "", "paused", "paused")
                                            if (!pageModeNow && chapterPlain.isNotBlank() && pageHighlight > 0) {
                                                session.noteSpoken(heardIndex, pageHighlight, chapterPlain)
                                            }
                                            session.pause()
                                        } else {
                                            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                                                androidx.core.content.ContextCompat.checkSelfPermission(
                                                    context,
                                                    android.Manifest.permission.POST_NOTIFICATIONS,
                                                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                            ) {
                                                notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                            scope.launch {
                                                val captured = if (pdf) null else readiumAnchor.captureVisible?.invoke()
                                                if (captured != null && captured.text.isNotBlank()) {
                                                    fun sameResource(a: String, b: String): Boolean {
                                                        val left = a.substringBefore('#').substringAfterLast('/')
                                                        val right = b.substringBefore('#').substringAfterLast('/')
                                                        return left.isNotBlank() && left.equals(right, ignoreCase = true)
                                                    }
                                                    if (captured.href.isNotBlank() &&
                                                        !sameResource(session.state.value.locator.href, captured.href)
                                                    ) {
                                                        session.notePlace(
                                                            session.state.value.locator.copy(
                                                                href = captured.href,
                                                                progression = null,
                                                            ),
                                                            touch = false,
                                                        )
                                                    }
                                                    val playhead = session.state.value.locator.charOffset()
                                                    val sameChapter = captured.href.isBlank() ||
                                                        sameResource(session.state.value.locator.href, captured.href)
                                                    val restart = PageStart.restart(
                                                        playhead,
                                                        captured.charOffset,
                                                        captured.text,
                                                        session.pendingPageStart() || !sameChapter,
                                                    )
                                                    Log.i(
                                                        "EbookTts",
                                                        "play visible=${captured.charOffset} playhead=$playhead restart=$restart",
                                                    )
                                                    if (!session.pendingPageStart() &&
                                                        kotlin.math.abs(playhead - captured.charOffset) > app.ebook.testlog.TestMatch.OFFSET_TOLERANCE
                                                    ) {
                                                        app.ebook.testlog.TestLog.begin(
                                                            "visible",
                                                            "offset $playhead",
                                                            "offset ${captured.charOffset}",
                                                        )
                                                        app.ebook.testlog.TestLog.finishPending("offset ${captured.charOffset}")
                                                    }
                                                    chapterPlain = captured.text
                                                    reportedPlain = captured.text
                                                    if (restart) {
                                                        session.armVisible(captured.text, captured.charOffset)
                                                    }
                                                    val started = if (restart) captured.charOffset else playhead
                                                    app.ebook.testlog.TestLog.event(
                                                        "play",
                                                        "visible=${captured.charOffset} playhead=$playhead restart=$restart",
                                                        "start at offset $started",
                                                        "started at offset $started",
                                                    )
                                                    val title = reportedTitle.ifBlank { chapterTitle }
                                                    session.play(NarrationSource.PLAY_BUTTON, captured.text, title)
                                                } else if (pdf) {
                                                    val pageOffset = session.state.value.locator.inPageOffset()
                                                    app.ebook.testlog.TestLog.begin(
                                                        "play",
                                                        "page",
                                                        if (pageOffset > 0) "resumed" else "start at offset 0",
                                                    )
                                                    session.play(NarrationSource.PLAY_BUTTON, "page", "Page ${chapterIndex + 1}")
                                                } else {
                                                    val text = reportedPlain.ifBlank { chapterPlain }
                                                    val title = reportedTitle.ifBlank { chapterTitle }
                                                    if (text.isBlank()) {
                                                        playbackNotice = "This book has no readable text."
                                                    } else {
                                                        session.play(NarrationSource.PLAY_BUTTON, text, title)
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    onPrevious = {
                                        app.ebook.testlog.TestLog.breadcrumb("prev", "sentence")
                                        app.ebook.qa.QaRuntime.event("prev")
                                        val text = reportedPlain.ifBlank { chapterPlain }
                                        val sentences = chapterPlan.utterances.map { it.sourceRange.start until it.sourceRange.end }
                                        session.skipSentence(forward = false, sentences, text)
                                    },
                                    onNext = {
                                        app.ebook.testlog.TestLog.breadcrumb("next", "sentence")
                                        app.ebook.qa.QaRuntime.event("next")
                                        val text = reportedPlain.ifBlank { chapterPlain }
                                        val sentences = chapterPlan.utterances.map { it.sourceRange.start until it.sourceRange.end }
                                        session.skipSentence(forward = true, sentences, text)
                                    },
                                    onSpeed = { value ->
                                        transport?.setSpeed(value)
                                        scope.launch { disclosure.setPlaybackSpeed(value) }
                                    },
                                    onOpenPlayer = { go(Routes.PLAYER) },
                                ),
                            )
                            }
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
                                onCrashLog = { go(Routes.CRASH_LOG) },
                                onTestLog = { go(Routes.TEST_LOG) },
                                debugOverlay = settings.debugOverlay,
                                onDebugOverlay = { enabled -> scope.launch { themePrefs.setDebugOverlay(enabled) } },
                                versionLabel = "Version ${app.ebook.BuildConfig.VERSION_NAME} (${app.ebook.BuildConfig.VERSION_CODE}) ${app.ebook.BuildConfig.GIT_SHA}",
                                debugBuild = app.ebook.BuildConfig.DEBUG,
                                onTestSession = { go(Routes.TEST_SESSION) },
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
                            Routes.CRASH_LOG -> app.ebook.settings.CrashLogScreen(onBack = ::back)
                            Routes.TEST_LOG -> app.ebook.settings.TestLogScreen(
                                header = app.ebook.testlog.TestReportHeader(
                                    versionName = app.ebook.BuildConfig.VERSION_NAME,
                                    versionCode = app.ebook.BuildConfig.VERSION_CODE.toLong(),
                                    commit = app.ebook.testlog.stampedCommit(context, app.ebook.BuildConfig.GIT_SHA),
                                    mappingId = app.ebook.BuildConfig.MAPPING_ID,
                                    device = android.os.Build.MODEL,
                                    androidVersion = android.os.Build.VERSION.RELEASE,
                                    tts = voiceKind.name,
                                    book = "${openBook?.format?.name ?: "-"} ${place.locator.href} offset=${place.locator.charOffset()} mode=${place.layout.name}",
                                    settings = "highlight=${highlight.style.name} layout=${place.layout.name} session=${app.ebook.testlog.TestLog.sessionId}",
                                ),
                                onBack = ::back,
                            )
                            Routes.TEST_SESSION -> app.ebook.qa.QaSessionScreen(onBack = ::back)
                        }
                        val qaRunning by app.ebook.qa.QaRuntime.running.collectAsState()
                        val qaSteps by app.ebook.qa.QaRuntime.steps.collectAsState()
                        if (qaRunning || qaSteps.isNotEmpty()) {
                            app.ebook.qa.QaMarkChip(Modifier.align(Alignment.TopEnd).padding(8.dp))
                        }
                        val qaCrash by app.ebook.qa.QaRuntime.crashPrompt.collectAsState()
                        val qaShare by app.ebook.qa.QaRuntime.sharePrompt.collectAsState()
                        if (qaCrash) {
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { app.ebook.qa.QaRuntime.continueAfterCrash() },
                                title = { androidx.compose.material3.Text("Test session") },
                                text = {
                                    androidx.compose.material3.Text(
                                        "This session was still open when the app crashed. Continue it, or end it?",
                                    )
                                },
                                confirmButton = {
                                    androidx.compose.material3.TextButton(
                                        onClick = { app.ebook.qa.QaRuntime.continueAfterCrash() },
                                    ) { androidx.compose.material3.Text("Continue") }
                                },
                                dismissButton = {
                                    androidx.compose.material3.TextButton(
                                        onClick = { app.ebook.qa.QaRuntime.endAfterCrash() },
                                    ) { androidx.compose.material3.Text("End") }
                                },
                            )
                        }
                        if (qaShare) {
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { app.ebook.qa.QaRuntime.dismissShare() },
                                title = { androidx.compose.material3.Text("Share session log") },
                                text = {
                                    androidx.compose.material3.Text(
                                        "Share the event log and the summary, or save those files to Downloads.",
                                    )
                                },
                                confirmButton = {
                                    androidx.compose.material3.TextButton(onClick = {
                                        app.ebook.qa.QaShare.share(this@MainActivity, app.ebook.qa.QaRuntime.filesToShare())
                                        app.ebook.qa.QaRuntime.dismissShare()
                                    }) { androidx.compose.material3.Text("Share") }
                                },
                                dismissButton = {
                                    androidx.compose.material3.TextButton(onClick = {
                                        app.ebook.qa.QaShare.saveToDownloads(this@MainActivity, app.ebook.qa.QaRuntime.filesToShare())
                                        app.ebook.qa.QaRuntime.dismissShare()
                                    }) { androidx.compose.material3.Text("Save to Downloads") }
                                },
                            )
                        }
                        // Same sheet and DataStore flag as the player. First install opens
                        // on the library, before another app can be the first thing to speak
                        // with the system engine. Got it on either host hides both.
                        if (settings.debugOverlay) {
                            androidx.compose.material3.Text(
                                "session=${app.ebook.testlog.TestLog.sessionId} playhead=${place.locator.charOffset()} ${place.layout}\n" +
                                    "tap=${app.ebook.testlog.TestLog.liveTap} ${app.ebook.testlog.TestLog.liveRender}\n" +
                                    "${place.locator.href}",
                                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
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
}

private const val COMPATIBILITY_READER = "Opened in the compatibility reader."

private data class PendingRead(
    val text: String,
    val title: String?,
    val fromSource: Int?,
    val source: NarrationSource,
)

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
    const val CRASH_LOG = "settings/crash-log"
    const val TEST_LOG = "settings/test-log"
    const val TEST_SESSION = "settings/test-session"
}
