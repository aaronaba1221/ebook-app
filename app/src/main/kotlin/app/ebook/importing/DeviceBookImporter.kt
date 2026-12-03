// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import app.ebook.core.formats.EbookImporter
import app.ebook.core.formats.ImportResult
import app.ebook.core.formats.ImportedDocument
import app.ebook.core.formats.LoadedReading
import app.ebook.core.formats.ReadMode
import app.ebook.core.formats.ReadingLibrary
import app.ebook.core.formats.SafImportPolicy
import app.ebook.core.model.BookFormat
import app.ebook.core.model.Book
import app.ebook.ocr.OcrEngine
import app.ebook.ocr.OcrImage
import app.ebook.ocr.OcrPageRouter
import app.ebook.ocr.OcrRequest
import app.ebook.ocr.PageColumnClassifier
import app.ebook.ocr.flavor.FlavorOcr
import app.ebook.ocr.pdf.DocumentTextVerdict
import app.ebook.ocr.pdf.PdfTextLayerGate
import app.ebook.ocr.pdf.PdfTextProbeFactory
import app.ebook.ocr.text.OcrTextMapBuilder
import app.ebook.ocr.text.SpeechPolicy
import app.ebook.codecs.DjvuNative
import app.ebook.codecs.MobiNative
import app.ebook.core.formats.KindleCodecs
import app.ebook.core.formats.NativeBook
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import app.ebook.CrashLog
import app.ebook.core.formats.ImportMessages
import app.ebook.core.formats.PdfImportPlan
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

/**
 * Copies a SAF URI into app storage, persists the read grant when the provider allows it,
 * and adds the book. A SecurityException from takePersistableUriPermission keeps the local copy.
 */
class DeviceBookImporter(private val context: Context) {
    private val library = ReadingLibrary(context.filesDir)
    private val pdfBackground = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        installCodecs()
    }

    /** Includes a book that is still importing so the shelf can show page progress. */
    fun books(): List<Book> = library.books()

    fun dropUnfinished() = library.removeUnfinished()

    fun load(book: Book): LoadedReading? {
        if (book.format == BookFormat.PDF) {
            library.repairFixedPdf(book) { source, pageDir ->
                openablePdfPages(book, source, pageDir, "open") { true }
            }
        }
        return library.load(book)
    }

    /** Re-render fixed-layout PDFs that older builds saved with an empty page list. */
    fun repairLegacyFixedLayout() {
        for (book in library.books()) {
            if (book.format != BookFormat.PDF) continue
            library.repairFixedPdf(book) { source, pageDir ->
                openablePdfPages(book, source, pageDir, "startup") { true }
            }
        }
    }

    fun retryPdf(book: Book): Boolean =
        library.retryFixedPdf(book) { source, pageDir ->
            openablePdfPages(book, source, pageDir, "retry") { true }
        }

    /** Removes the app's copy and releases a persisted content URI. Does not delete the user's file. */
    fun removeBook(book: Book) {
        library.remove(book)
        if (!SafImportPolicy.releaseStoredGrant(book.sourceUri)) return
        val uri = android.net.Uri.parse(book.sourceUri)
        runCatching {
            context.contentResolver.releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun renderPdfPage(book: Book, index: Int): File? {
        if (book.format != BookFormat.PDF || index < 0) return null
        val dir = book.readingCopyPath?.let(::File) ?: return null
        val out = File(dir, "pages/page-%04d.png".format(index + 1))
        if (out.isFile && out.length() > 0L) return out
        val source = File(dir, "source.bin")
        if (!source.isFile) return null
        val rendered = FlavorPdfPages.renderRange(source, File(dir, "pages"), index, index + 1, { true })
        val file = rendered.firstOrNull() ?: return null
        val loaded = library.load(book)
        val names = (loaded?.pages.orEmpty().map { "pages/${it.name}" } + "pages/${file.name}").distinct()
        library.updateText(book, loaded?.speakableText.orEmpty(), names, loaded?.pageCount)
        return file
    }

    suspend fun importAll(uris: List<Uri>, onStatus: (String) -> Unit = {}): String? = withContext(Dispatchers.IO) {
        installCodecs()
        val messages = mutableListOf<String>()
        var engines: List<OcrEngine>? = null
        try {
            for (uri in uris) {
                val message = importOne(uri, onStatus) { page, index ->
                    val router = FlavorOcr.router(engines ?: FlavorPdfOcr.engines(context).also { engines = it })
                    recognize(router, page, index)
                }
                if (message != null) messages += message
            }
        } finally {
            engines?.forEach { runCatching { it.close() } }
        }
        messages.joinToString("\n").ifBlank { null }
    }

    private suspend fun importOne(
        uri: Uri,
        onStatus: (String) -> Unit,
        recognize: suspend (File, Int) -> String,
    ): String? {
        val name = displayName(uri)
        val temp = File.createTempFile("import-", ".bin", context.cacheDir)
        var placeholder: Book? = null
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return "Couldn't read that file."
            input.use { stream -> temp.outputStream().use { stream.copyTo(it) } }
            val persistError = runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.exceptionOrNull()
            val persisted = persistError == null
            // SecurityException: the provider refused a durable grant. The bytes are already copied.
            if (persistError != null && !SafImportPolicy.keepLocalCopy(persistError)) {
                return "Couldn't keep permission for that file."
            }
            val id = UUID.randomUUID().toString()
            val addedAt = System.currentTimeMillis()
            val stub = ImportedDocument(
                format = BookFormat.TXT,
                title = (name ?: "Book").substringBeforeLast('.').ifBlank { name ?: "Book" },
                authors = emptyList(),
                fixedLayout = false,
                mode = ReadMode.REFLOW,
                speakableText = "",
                epubBytes = null,
            )
            val placeholderBook = library.add(uri.toString(), stub, id, addedAt, importing = true)
            placeholder = placeholderBook
            onStatus("Importing…")
            val parseStarted = System.nanoTime()
            when (val outcome = EbookImporter.read(temp, name)) {
                is ImportResult.Rejected -> {
                    library.remove(placeholderBook)
                    placeholder = null
                    onStatus("Importing…")
                    if (SafImportPolicy.releaseGrant(persisted, addedToLibrary = false)) {
                        runCatching {
                            context.contentResolver.releasePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION,
                            )
                        }
                    }
                    return outcome.message
                }
                is ImportResult.Ok -> {
                    if (app.ebook.BuildConfig.DEBUG) {
                        android.util.Log.i(
                            "Import",
                            "parse ${(System.nanoTime() - parseStarted) / 1_000_000}ms name=$name",
                        )
                    }
                    val book = library.replace(placeholderBook, outcome.document)
                    placeholder = book
                    val path = book.readingCopyPath ?: return "The imported copy is missing."
                    val dir = File(path)
                    val source = File(dir, "source.bin")
                    return try {
                        temp.copyTo(source, overwrite = true)
                        syncFile(source)
                        logImport("copied source bytes=${source.length()} name=$name")
                        val job = coroutineContext[Job]
                        val blocked = publishForReading(book, outcome.document, source, onStatus) { job?.isActive != false }
                        if (blocked != null) {
                            library.remove(book)
                            placeholder = null
                            onStatus("Importing…")
                            if (SafImportPolicy.releaseGrant(persisted, addedToLibrary = false)) {
                                runCatching {
                                    context.contentResolver.releasePersistableUriPermission(
                                        uri,
                                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                    )
                                }
                            }
                            return blocked
                        }
                        val ready = library.markReady(book)
                        placeholder = ready
                        if (outcome.document.needsPlatformPdf) {
                            pdfBackground.launch {
                                try {
                                    enrich(ready, outcome.document, source, recognize)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Throwable) {
                                    logImport("pdf text pass failed id=${ready.id}", error)
                                }
                            }
                            null
                        } else {
                            try {
                                enrich(ready, outcome.document, source, recognize)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Throwable) {
                                logImport("text pass failed id=${ready.id}", error)
                                failureText(error)
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        library.remove(book)
                        placeholder = null
                        throw cancelled
                    } catch (error: Throwable) {
                        logImport("import failed after parse name=$name", error)
                        library.remove(book)
                        placeholder = null
                        onStatus("Importing…")
                        if (SafImportPolicy.releaseGrant(persisted, addedToLibrary = false)) {
                            runCatching {
                                context.contentResolver.releasePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                )
                            }
                        }
                        failureText(error)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            placeholder?.let { library.remove(it) }
            throw cancelled
        } catch (error: Throwable) {
            logImport("import failed name=$name", error)
            placeholder?.let {
                library.remove(it)
                onStatus("Importing…")
            }
            return failureText(error)
        } finally {
            temp.delete()
        }
    }

    private fun installCodecs() {
        if (KindleCodecs.huff != null || KindleCodecs.djvuPages != null) return
        try {
            KindleCodecs.huff = { file ->
                try {
                    val raw = MobiNative.nativeText(file.absolutePath)
                    when {
                        raw.startsWith("E") -> NativeBook.Encrypted
                        raw.startsWith("T") -> {
                            val parts = raw.removePrefix("T").removePrefix("\u001f").split('\u001f', limit = 3)
                            NativeBook.Text(
                                parts.getOrElse(0) { "" },
                                parts.getOrElse(1) { "" }.split(", ").filter { it.isNotBlank() },
                                parts.getOrElse(2) { "" },
                            )
                        }
                        else -> NativeBook.Failed(raw.removePrefix("F\n").ifBlank { "Could not read that Kindle book." })
                    }
                } catch (_: LinkageError) {
                    NativeBook.Failed("Kindle reader is not loaded.")
                }
            }
            KindleCodecs.djvuPages = { file, directory ->
                try {
                    DjvuNative.render(file, directory)
                } catch (error: LinkageError) {
                    throw java.io.IOException("DjVu reader is not loaded.", error)
                }
            }
        } catch (_: LinkageError) {
            KindleCodecs.huff = null
            KindleCodecs.djvuPages = null
        }
    }

    /**
     * Page files are written into meta before the row can be opened and before OCR.
     * A renderer that throws or reports zero pages fails the import. The shelf must
     * not keep a fixed-layout book with an empty page list.
     */
    private suspend fun publishForReading(
        book: Book,
        document: ImportedDocument,
        source: File,
        onStatus: (String) -> Unit,
        running: () -> Boolean,
    ): String? {
        if (!document.needsPlatformPdf) return null
        val path = book.readingCopyPath ?: return "The imported copy is missing."
        if (!source.isFile || source.length() <= 0L) {
            logImport("pdf source missing before render bytes=${source.length()}")
            return "The imported copy is missing."
        }
        val last = AtomicLong(System.currentTimeMillis())
        return kotlinx.coroutines.coroutineScope {
            val watch = launch {
                while (isActive) {
                    delay(5_000)
                    if (PdfImportPlan.stalled(last.get(), System.currentTimeMillis())) {
                        val message = "This PDF made no progress for 60 seconds."
                        logImport("pdf stalled bytes=${source.length()} ${PdfRenderTrace.last}")
                        onStatus(message)
                        throw IllegalStateException(message)
                    }
                }
            }
            val count = try {
                FlavorPdfPages.pageCount(source)
            } catch (error: Throwable) {
                logImport("pdf page count failed bytes=${source.length()}", error)
                throw error
            }
            if (count <= 0) {
                logImport("pdf page count is 0 bytes=${source.length()} ${PdfRenderTrace.last}")
                return@coroutineScope ImportMessages.PDF_NO_PAGES
            }
            val goal = PdfImportPlan.openableCount(count)
            last.set(System.currentTimeMillis())
            onStatus(PdfImportPlan.label(0, count))
            try {
                val rendered = FlavorPdfPages.renderRange(
                    source,
                    File(path, "pages"),
                    0,
                    goal,
                    running,
                ) { done ->
                    last.set(System.currentTimeMillis())
                    onStatus(PdfImportPlan.label(done, count))
                }
                if (rendered.isEmpty()) {
                    logImport("pdf render produced no pages bytes=${source.length()} ${PdfRenderTrace.last}")
                    return@coroutineScope ImportMessages.PDF_NO_PAGES
                }
                library.updateText(book, document.speakableText, rendered.map { "pages/${it.name}" }, count)
                logImport("pdf openable ${rendered.size}/$count bytes=${source.length()} ${PdfRenderTrace.last}")
                null
            } finally {
                watch.cancel()
            }
        }
    }

    private fun openablePdfPages(
        book: Book,
        source: File,
        pageDir: File,
        reason: String,
        isActive: () -> Boolean,
    ): List<File> {
        val count = FlavorPdfPages.pageCount(source)
        val goal = PdfImportPlan.openableCount(count)
        val pages = renderPages(source, pageDir, reason, isActive, 0, goal)
        if (pages.isNotEmpty()) {
            library.updateText(book, library.load(book)?.speakableText.orEmpty(), pages.map { "pages/${it.name}" }, count)
        }
        return pages
    }

    private fun renderPages(
        source: File,
        pageDir: File,
        reason: String,
        isActive: () -> Boolean,
        start: Int = 0,
        endExclusive: Int = Int.MAX_VALUE,
    ): List<File> {
        logImport("pdf render begin reason=$reason bytes=${source.length()}")
        return try {
            val pages = FlavorPdfPages.renderRange(source, pageDir, start, endExclusive, isActive)
            logImport("pdf render end reason=$reason pages=${pages.size} ${PdfRenderTrace.last}")
            pages
        } catch (error: Throwable) {
            logImport("pdf render threw reason=$reason ${PdfRenderTrace.last}", error)
            throw error
        }
    }

    private fun logImport(message: String, error: Throwable? = null) {
        val file = File(context.filesDir, "crash.log")
        if (error != null) CrashLog.record(file, Thread.currentThread(), error)
        CrashLog.note(file, message)
    }

    private fun failureText(error: Throwable): String = when (error) {
        is OutOfMemoryError -> "That file is too large to import."
        else -> error.message?.takeIf { it.isNotBlank() } ?: "Couldn't import that file."
    }

    private fun syncFile(file: File) {
        runCatching { RandomAccessFile(file, "r").use { it.fd.sync() } }
    }

    private suspend fun enrich(
        book: Book,
        document: ImportedDocument,
        source: File,
        recognize: suspend (File, Int) -> String,
    ): String? {
        val problems = mutableListOf<String>()
        if (document.needsPlatformPdf) {
            val loaded = library.load(book)
            val total = loaded?.pageCount ?: FlavorPdfPages.pageCount(source)
            val plan = probePdf(source, total)
            val ocrIndexes = plan.sources.indices.filter { index ->
                plan.sources[index] == PdfTextLayerGate.PageSource.OCR
            }
            val recognized = coroutineScope {
                val gate = Semaphore(2)
                ocrIndexes.map { index ->
                    this.async(Dispatchers.IO) {
                        gate.acquire()
                        try {
                            val image = renderPdfPage(book, index)
                            val text = if (image == null) {
                                null
                            } else try {
                                recognize(image, index)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                null
                            }
                            index to text
                        } finally {
                            gate.release()
                        }
                    }
                }.awaitAll()
            }
            val ocr = linkedMapOf<Int, String>()
            for ((index, text) in recognized) {
                if (text.isNullOrBlank()) problems += "Couldn't read the text on page ${index + 1}."
                else ocr[index] = text
            }
            val spoken = PdfTextPlanBuilder.speakable(plan, ocr).ifBlank { document.speakableText }
            val current = library.load(book)
            val paths = current?.pages?.map { "pages/${it.name}" }
            if (spoken.isNotBlank()) {
                library.updateText(book, spoken, paths, current?.pageCount ?: total)
            }
            return problems.distinct().joinToString("\n").ifBlank { null }
        }
        if (document.needsImageOcr) {
            val pages = library.load(book)?.pages.orEmpty()
            val recognized = coroutineScope {
                val gate = Semaphore(2)
                pages.mapIndexed { index, page ->
                    this.async(Dispatchers.IO) {
                        gate.acquire()
                        try {
                            val text = try {
                                recognize(page, index)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                null
                            }
                            index to text
                        } finally {
                            gate.release()
                        }
                    }
                }.awaitAll()
            }
            val parts = mutableListOf<String>()
            for ((index, text) in recognized.sortedBy { it.first }) {
                if (text.isNullOrBlank()) problems += "Couldn't read the text on page ${index + 1}."
                else parts += text
            }
            if (parts.isNotEmpty()) library.updateText(book, parts.joinToString("\n\n"), null)
            return problems.distinct().joinToString("\n").ifBlank { null }
        }
        return null
    }

    private suspend fun probePdf(file: File, renderedCount: Int): PdfTextPlan {
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return try {
            val probe = PdfTextProbeFactory.open(fd, true)
            try {
                PdfTextPlanBuilder.build(probe)
            } finally {
                runCatching { probe.close() }
            }
        } catch (cancelled: CancellationException) {
            runCatching { fd.close() }
            throw cancelled
        } catch (_: Exception) {
            runCatching { fd.close() }
            PdfTextPlan(
                DocumentTextVerdict.SCANNED_NO_TEXT,
                PdfTextLayerGate.ocrAll(renderedCount),
                emptyMap(),
            )
        }
    }

    private suspend fun recognize(router: OcrPageRouter, image: File, pageIndex: Int): String {
        val routed = router.recognize(
            OcrImage.FileImage(image),
            OcrRequest(),
            PageColumnClassifier.of(1),
            pageIndex,
        )
        return OcrTextMapBuilder.build(listOf(routed.page), SpeechPolicy.readAloud()).text
    }

    private fun displayName(uri: Uri): String? {
        val cursor = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?: return null
        cursor.use {
            if (!it.moveToFirst()) return null
            val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            return if (index >= 0) it.getString(index) else null
        }
    }
}
