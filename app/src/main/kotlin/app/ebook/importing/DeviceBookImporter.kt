// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import app.ebook.core.formats.DjvuHiddenText
import app.ebook.core.formats.EbookImporter
import app.ebook.core.formats.PageLayout
import app.ebook.core.formats.ImportResult
import app.ebook.core.formats.ImportedDocument
import app.ebook.core.formats.LoadedReading
import app.ebook.core.formats.ReadMode
import app.ebook.core.formats.ReadingLibrary
import app.ebook.core.formats.SafImportPolicy
import app.ebook.core.model.BookFormat
import app.ebook.core.model.Book
import app.ebook.core.model.isFixedPage
import app.ebook.ocr.OcrEngine
import app.ebook.ocr.OcrImage
import app.ebook.ocr.OcrPageRouter
import app.ebook.ocr.OcrRequest
import app.ebook.ocr.PageColumnClassifier
import app.ebook.ocr.flavor.FlavorOcr
import app.ebook.ocr.pdf.DocumentTextVerdict
import app.ebook.ocr.pdf.TextLayerAssessor
import app.ebook.ocr.pdf.TextLayerVerdict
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
    private val sourceHashes = HashMap<String, String>()
    private val library = ReadingLibrary(context.filesDir)
    private val pdfBackground = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        installCodecs()
    }

    /** Includes a book that is still importing so the shelf can show page progress. */
    fun books(): List<Book> = library.books()

    /** Stores the migrated locator on the shelf row as well as in the position DataStore. */
    fun rememberPlace(bookId: String, locatorJson: String) = library.rememberPlace(bookId, locatorJson)

    fun markReadiumFailed(book: Book) = library.markReadiumFailed(book)

    fun readiumFailed(book: Book): Boolean = library.readiumFailed(book)

    fun clearReadiumFailed(book: Book) = library.clearReadiumFailed(book)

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

    /**
     * Text for one fixed page. PDF uses the embedded layer when it is real text.
     * A scan, a comic page, or an empty layer is OCR'd and remembered on disk.
     */
    suspend fun pageSpeech(book: Book, index: Int): String = pageLayout(book, index).text

    /**
     * The page text plus word and line boxes in the same coordinate space as the bitmap.
     * A second call reads the cache. Cancelling the caller drops the result; the render
     * in progress is the same single-thread gate the page bitmap already uses.
     */
    suspend fun pageLayout(book: Book, index: Int): PageLayout = withContext(Dispatchers.IO) {
        if (index < 0 || !book.format.isFixedPage()) return@withContext PageLayout.EMPTY
        val dir = book.readingCopyPath?.let(::File) ?: return@withContext PageLayout.EMPTY
        // v12: free-flavor boxes come from the content stream, not the glyph matrix.
        val textFile = File(dir, "pages/text-v12-%04d.txt".format(index + 1))
        val boxFile = File(dir, "pages/boxes-v12-%04d.txt".format(index + 1))
        if (textFile.isFile && boxFile.isFile) {
            app.ebook.core.formats.PageExtractLog.cache = "file"
            app.ebook.core.formats.PageExtractLog.source = "cache"
            val cached = PageLayout.fitFractions(PageLayout.decode(textFile.readText(), boxFile.readText()))
            // A blank file is a failed OCR, not a finished page. Reading it back
            // made Play say the page had no text before a retry could run.
            if (cached.text.isNotBlank() && (cached.words.isNotEmpty() || cached.lines.isNotEmpty())) {
                notePageGeometry(book, index, cached)
                return@withContext cached
            }
            android.util.Log.i("EbookTts", "pdf-layout reextract page=$index chars=${cached.text.length} boxes=${cached.words.size}")
        }
        val source = File(dir, "source.bin")
        val hash = if (source.isFile) sourceHash(book, source) else null
        if (hash != null) {
            val textHit = pageDisk().get(hash, "ocr-text-v12", index.toString())
            val boxHit = pageDisk().get(hash, "ocr-box-v12", index.toString())
            if (textHit != null && boxHit != null) {
                app.ebook.core.formats.PageExtractLog.cache = "disk"
                app.ebook.core.formats.PageExtractLog.source = "cache"
                val layout = PageLayout.fitFractions(PageLayout.decode(textHit.readText(), boxHit.readText()))
                if (layout.text.isNotBlank() && (layout.words.isNotEmpty() || layout.lines.isNotEmpty())) {
                    textFile.parentFile?.mkdirs()
                    textFile.writeText(layout.text)
                    boxFile.writeText(layout.encodeBoxes())
                    notePageGeometry(book, index, layout)
                    return@withContext layout
                }
                android.util.Log.i("EbookTts", "pdf-layout disk-cache empty boxes page=$index chars=${layout.text.length}")
            }
        }
        app.ebook.core.formats.PageExtractLog.cache = "fresh"
        val layout = when (book.format) {
            BookFormat.PDF -> pdfLayout(book, index)
            BookFormat.DJVU -> djvuLayout(book, index)
            BookFormat.CBZ, BookFormat.CBR, BookFormat.SCANNED_IMAGES -> ocrLayout(book, index)
            else -> PageLayout.EMPTY
        }
        if (isActive && layout.text.isNotBlank()) {
            textFile.parentFile?.mkdirs()
            textFile.writeText(layout.text)
            boxFile.writeText(layout.encodeBoxes())
            val source = File(dir, "source.bin")
            if (source.isFile) {
                val hash = sourceHash(book, source)
                runCatching {
                    pageDisk().put(hash, "ocr-text-v12", index.toString(), layout.text.toByteArray(Charsets.UTF_8))
                    pageDisk().put(hash, "ocr-box-v12", index.toString(), layout.encodeBoxes().toByteArray(Charsets.UTF_8))
                }
            }
        }
        val fitted = PageLayout.fitFractions(layout)
        notePageGeometry(book, index, fitted)
        fitted
    }

    private fun notePageGeometry(book: Book, index: Int, layout: PageLayout) {
        app.ebook.core.formats.PageExtractLog.noteLayout(layout)
        if (book.format != BookFormat.PDF) return
        val source = book.readingCopyPath?.let { File(it, "source.bin") } ?: return
        if (!source.isFile) return
        val box = runCatching { app.ebook.core.formats.PdfContentText.geometry(source.readBytes(), index) }.getOrNull()
            ?: return
        app.ebook.core.formats.PageExtractLog.media = box.first
        app.ebook.core.formats.PageExtractLog.crop = box.second
    }

    /**
     * One comic or DjVu page, or a PDF page. Image bytes are decoded for this
     * index only. An oversized bitmap is reported as a failure instead of a crash.
     */
    fun pageImage(book: Book, index: Int, targetWidthPx: Int): android.graphics.Bitmap? {
        if (index < 0) return null
        val dir = book.readingCopyPath?.let(::File) ?: return null
        val listed = library.load(book)?.pages?.getOrNull(index)
        if (listed != null && listed.isFile) return decodeImageFile(listed, targetWidthPx)
        val source = File(dir, "source.bin")
        if (!source.isFile) return pageBitmap(book, index, targetWidthPx)
        if (book.format == BookFormat.PDF) return pageBitmap(book, index, targetWidthPx)
        if (book.format == BookFormat.DJVU) return djvuBitmap(source, index)
        if (book.format != BookFormat.CBZ && book.format != BookFormat.CBR) {
            return pageBitmap(book, index, targetWidthPx)
        }
        val temp = File.createTempFile("page-", ".img", context.cacheDir)
        return try {
            val wrote = if (book.format == BookFormat.CBZ) {
                val name = EbookImporter.comicPageNames(source).getOrNull(index) ?: return null
                java.util.zip.ZipFile(source).use { zip ->
                    val entry = zip.getEntry(name) ?: return null
                    zip.getInputStream(entry).use { input -> temp.outputStream().use { input.copyTo(it) } }
                }
                true
            } else {
                EbookImporter.copyCbrPage(source, index, temp)
            }
            if (!wrote) null else decodeImageFile(temp, targetWidthPx)
        } catch (error: OutOfMemoryError) {
            PdfBitmapCache.evictAll()
            logImport("image page $index ran out of memory", error)
            null
        } catch (error: Exception) {
            logImport("image page $index failed", error)
            null
        } finally {
            temp.delete()
        }
    }

    private fun djvuBitmap(source: File, index: Int): android.graphics.Bitmap? {
        return try {
            val size = IntArray(2)
            val rgb = DjvuNative.nativeRender(source.absolutePath, index, size)
            if (rgb == null || size[0] <= 0 || size[1] <= 0) return null
            val bitmap = android.graphics.Bitmap.createBitmap(
                size[0],
                size[1],
                android.graphics.Bitmap.Config.ARGB_8888,
            )
            val pixels = IntArray(size[0] * size[1])
            var cursor = 0
            for (pixel in pixels.indices) {
                val red = rgb[cursor++].toInt() and 0xff
                val green = rgb[cursor++].toInt() and 0xff
                val blue = rgb[cursor++].toInt() and 0xff
                pixels[pixel] = android.graphics.Color.rgb(red, green, blue)
            }
            bitmap.setPixels(pixels, 0, size[0], 0, 0, size[0], size[1])
            bitmap
        } catch (error: OutOfMemoryError) {
            PdfBitmapCache.evictAll()
            logImport("djvu page $index ran out of memory", error)
            null
        } catch (error: Exception) {
            logImport("djvu page $index failed", error)
            null
        }
    }

    private fun decodeImageFile(file: File, targetWidthPx: Int): android.graphics.Bitmap? {
        return try {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            val target = targetWidthPx.coerceAtLeast(1)
            while (bounds.outWidth / sample > target * 2 && bounds.outWidth / sample > 1) sample *= 2
            val opts = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sample.coerceAtLeast(1)
                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
            }
            if (bounds.outWidth > 4096 || bounds.outHeight > 4096) {
                val decoded = decodeRegion(file, bounds.outWidth, bounds.outHeight, opts)
                if (decoded != null) return decoded
            }
            android.graphics.BitmapFactory.decodeFile(file.path, opts)
        } catch (error: OutOfMemoryError) {
            PdfBitmapCache.evictAll()
            logImport("image decode ran out of memory", error)
            null
        }
    }

    private fun decodeRegion(
        file: File,
        width: Int,
        height: Int,
        opts: android.graphics.BitmapFactory.Options,
    ): android.graphics.Bitmap? {
        val decoder = runCatching {
            android.graphics.BitmapRegionDecoder.newInstance(file.absolutePath, false)
        }.getOrNull() ?: return null
        return try {
            decoder.decodeRegion(android.graphics.Rect(0, 0, width, height), opts)
        } catch (_: OutOfMemoryError) {
            PdfBitmapCache.evictAll()
            null
        } finally {
            runCatching { decoder.recycle() }
        }
    }

    private fun stageImagePages(book: Book, document: ImportedDocument, source: File): String? {
        if (document.format != BookFormat.CBZ && document.format != BookFormat.CBR && document.format != BookFormat.DJVU) {
            return null
        }
        val dir = book.readingCopyPath?.let(::File) ?: return "The imported copy is missing."
        return try {
            when (document.format) {
                BookFormat.CBZ -> {
                    val count = EbookImporter.comicPageNames(source).size
                    if (count <= 0) return "That CBZ archive has no page images."
                    library.updateText(book, document.speakableText, emptyList(), count)
                    null
                }
                else -> {
                    if (document.pageCount <= 0) return "That file has no pages."
                    library.updateText(book, document.speakableText, emptyList(), document.pageCount)
                    null
                }
            }
        } catch (error: OutOfMemoryError) {
            "That file is too large to import."
        } catch (error: Exception) {
            error.message ?: "Couldn't import that file."
        }
    }

    private fun alreadyPersisted(uri: Uri): Boolean =
        runCatching {
            context.contentResolver.persistedUriPermissions.any { permission ->
                permission.uri == uri && permission.isReadPermission
            }
        }.getOrDefault(false)

    private fun importStore() = app.ebook.core.formats.cache.ImportReuseStore(
        java.io.File(context.filesDir, "import-cache"),
    )

    private fun pageDisk() = app.ebook.core.formats.cache.DiskContentCache(
        java.io.File(context.filesDir, "page-cache"),
        maxBytes = 96L * 1024L * 1024L,
    )

    private fun sourceHash(book: Book, source: File): String {
        sourceHashes[book.id]?.let { return it }
        val hash = app.ebook.core.formats.cache.ContentHash.sha256(source)
        sourceHashes[book.id] = hash
        return hash
    }

    private fun rememberCover(book: Book, contentHash: String) {
        if (pageDisk().get(contentHash, "cover") != null) return
        val root = book.readingCopyPath?.let(::File) ?: return
        val cover = root.walkTopDown().maxDepth(4).firstOrNull { file ->
            file.isFile && file.nameWithoutExtension.equals("cover", true) &&
                file.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp")
        } ?: return
        val bitmap = decodeImageFile(cover, 256) ?: return
        val bytes = java.io.ByteArrayOutputStream()
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, bytes)
        if (!bitmap.isRecycled) bitmap.recycle()
        pageDisk().put(contentHash, "cover", bytes = bytes.toByteArray())
    }

    fun pageBitmap(book: Book, index: Int, targetWidthPx: Int): android.graphics.Bitmap? {
        if (book.format != BookFormat.PDF || index < 0 || targetWidthPx <= 0) return null
        val key = "${book.id}:$index:$targetWidthPx"
        PdfBitmapCache.get(key)?.let { return it }
        val source = book.readingCopyPath?.let { File(it, "source.bin") } ?: return null
        if (!source.isFile) return null
        val hash = sourceHash(book, source)
        val diskName = "$index:$targetWidthPx"
        pageDisk().get(hash, "page", diskName)?.let { cached ->
            decodeImageFile(cached, targetWidthPx)?.let { bitmap ->
                PdfBitmapCache.put(key, bitmap)
                return bitmap
            }
        }
        val bitmap = try {
            FlavorPdfPages.renderBitmap(source, index, targetWidthPx)
        } catch (error: Throwable) {
            logImport("pdf page $index failed", error)
            app.ebook.testlog.TestLog.event(
                "pdf-render",
                "page=$index",
                "rendered",
                "error ${error.javaClass.simpleName} ${PdfRenderTrace.last}",
            )
            null
        }
        val ink = bitmap?.let { pdfInk(it) } ?: 0
        app.ebook.testlog.TestLog.liveRender = if (bitmap == null) "blank page=$index" else "page=$index ${bitmap.width}x${bitmap.height} ink=$ink"
        app.ebook.testlog.TestLog.event(
            "pdf-render",
            "page=$index",
            "rendered",
            if (bitmap == null || ink == 0) "blank ${PdfRenderTrace.last}" else "rendered ink=$ink",
        )
        if (bitmap == null) return null
        PdfBitmapCache.put(key, bitmap)
        runCatching {
            val bytes = java.io.ByteArrayOutputStream()
            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, bytes)
            pageDisk().put(hash, "page", diskName, bytes.toByteArray())
        }
        return bitmap
    }

    suspend fun importAll(
        uris: List<Uri>,
        onStatus: (String) -> Unit = {},
        track: (kotlinx.coroutines.Job) -> Unit = {},
    ): String? = withContext(Dispatchers.IO) {
        installCodecs()
        val messages = mutableListOf<String>()
        var engines: List<OcrEngine>? = null
        try {
            for (uri in uris) {
                val message = importOne(uri, onStatus, track) { page, index ->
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
        track: (kotlinx.coroutines.Job) -> Unit,
        recognize: suspend (File, Int) -> String,
    ): String? {
        val name = displayName(uri)
        val importStartedNs = System.nanoTime()
        val temp = File(context.cacheDir, "import-${UUID.randomUUID()}.bin")
        var placeholder: Book? = null
        var qaOutcome = "failed"
        var qaReason = "stopped"
        var copiedBytes = 0L
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return "Couldn't read that file.".also { qaReason = "unreadable" }
            val copied = input.use { stream -> copyOnce(stream, temp, contentLength(uri), onStatus) }
            if (copied != null) return copied.also { qaReason = "copy" }
            copiedBytes = temp.length()
            val persistError = if (SafImportPolicy.shouldTakePersistable(alreadyPersisted(uri))) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }.exceptionOrNull()
            } else {
                null
            }
            val persisted = persistError == null
            // SecurityException: the provider refused a durable grant. The bytes are already copied.
            if (persistError != null && !SafImportPolicy.keepLocalCopy(persistError)) {
                return "Couldn't keep permission for that file.".also { qaReason = "permission" }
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
            val sourceHash = app.ebook.core.formats.cache.ContentHash.sha256(temp)
            val reused = runCatching { importStore().find(sourceHash) }.getOrNull()
            when (val outcome = if (reused != null) {
                ImportResult.Ok(reused)
            } else {
                EbookImporter.read(temp, name)
            }) {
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
                    qaReason = outcome.message.take(160)
                    return outcome.message
                }
                is ImportResult.Ok -> {
                    if (app.ebook.BuildConfig.DEBUG) {
                        android.util.Log.i(
                            "Import",
                            "parse ${(System.nanoTime() - parseStarted) / 1_000_000}ms name=$name",
                        )
                    }
                    if (reused == null) {
                        runCatching { importStore().save(sourceHash, outcome.document) }
                    }
                    val book = library.replace(placeholderBook, outcome.document)
                    placeholder = book
                    val path = book.readingCopyPath ?: return "The imported copy is missing.".also { qaReason = "missing" }
                    val dir = File(path)
                    val source = File(dir, "source.bin")
                    return try {
                        moveIntoPlace(temp, source)
                        syncFile(source)
                        logImport("copied source bytes=${source.length()} name=$name")
                        runCatching { rememberCover(book, sourceHash) }
                        val staged = stageImagePages(book, outcome.document, source)
                        if (staged != null) {
                            library.remove(book)
                            placeholder = null
                            qaReason = "pages"
                            return staged
                        }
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
                            qaReason = "blocked"
                            return blocked
                        }
                        val ready = library.markReady(book)
                        placeholder = ready
                        if (outcome.document.needsPlatformPdf) {
                            track(pdfBackground.launch {
                                try {
                                    val extracted = outcome.document.speakableText.ifBlank { EbookImporter.pdfText(source) }
                                    if (extracted.isNotBlank() && outcome.document.speakableText.isBlank()) {
                                        library.updateText(ready, extracted, null, null)
                                    }
                                    if (extracted.isBlank()) enrich(ready, outcome.document, source, recognize)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Throwable) {
                                    logImport("pdf text pass failed id=${ready.id}", error)
                                }
                            })
                            qaOutcome = "success"
                            qaReason = ""
                            null
                        } else {
                            try {
                                val enriched = enrich(ready, outcome.document, source, recognize)
                                if (enriched == null) {
                                    qaOutcome = "success"
                                    qaReason = ""
                                } else {
                                    qaReason = enriched.take(160)
                                }
                                enriched
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Throwable) {
                                logImport("text pass failed id=${ready.id}", error)
                                qaReason = error.javaClass.simpleName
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
                        qaReason = error.javaClass.simpleName
                        failureText(error)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            qaOutcome = "cancelled"
            qaReason = ""
            placeholder?.let { library.remove(it) }
            throw cancelled
        } catch (error: Throwable) {
            logImport("import failed name=$name", error)
            qaOutcome = "failed"
            qaReason = error.javaClass.simpleName
            placeholder?.let {
                library.remove(it)
                onStatus("Importing…")
            }
            return failureText(error)
        } finally {
            app.ebook.qa.QaRuntime.importFinished(
                fileName = name ?: "book",
                bytes = copiedBytes,
                durationMs = (System.nanoTime() - importStartedNs) / 1_000_000L,
                outcome = qaOutcome,
                reason = qaReason,
            )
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
            KindleCodecs.djvuPageCount = { file ->
                try {
                    DjvuNative.nativePageCount(file.absolutePath)
                } catch (error: LinkageError) {
                    throw java.io.IOException("This is a DjVu file, and the DjVu reader is not loaded.", error)
                }
            }
        } catch (_: LinkageError) {
            KindleCodecs.huff = null
            KindleCodecs.djvuPages = null
            KindleCodecs.djvuPageCount = null
        }
    }

    /**
     * The row becomes openable when the page count is known. Pages are drawn later,
     * one at a time, at screen size. A renderer that reports zero pages fails the import.
     */
    private suspend fun publishForReading(
        book: Book,
        document: ImportedDocument,
        source: File,
        onStatus: (String) -> Unit,
        running: () -> Boolean,
    ): String? {
        if (!document.needsPlatformPdf) return null
        if (!source.isFile || source.length() <= 0L) {
            logImport("pdf source missing before open bytes=${source.length()}")
            return "The imported copy is missing."
        }
        if (!running()) return "Import cancelled."
        onStatus("Reading the page count…")
        val outline = EbookImporter.pdfOutline(source)
        var count = outline.pageCount
        if (count <= 0) {
            count = try {
                FlavorPdfPages.pageCount(source)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                logImport("pdf page count failed bytes=${source.length()} ${PdfRenderTrace.last}", error)
                return error.message ?: ImportMessages.PDF_NO_PAGES
            }
        }
        if (!PdfImportPlan.openable(count)) {
            logImport("pdf page count is 0 bytes=${source.length()} ${PdfRenderTrace.last}")
            return ImportMessages.PDF_NO_PAGES
        }
        library.updateText(
            book,
            document.speakableText,
            emptyList(),
            count,
            outline.widthPt.takeIf { it > 0 },
            outline.heightPt.takeIf { it > 0 },
        )
        logImport("pdf openable count=$count ${outline.widthPt}x${outline.heightPt} bytes=${source.length()}")
        return null
    }

    private fun openablePdfPages(
        book: Book,
        source: File,
        pageDir: File,
        reason: String,
        isActive: () -> Boolean,
    ): List<File> {
        if (!isActive()) return emptyList()
        val outline = EbookImporter.pdfOutline(source)
        if (!PdfImportPlan.openable(outline.pageCount)) return emptyList()
        library.updateText(
            book,
            library.load(book)?.speakableText.orEmpty(),
            emptyList(),
            outline.pageCount,
            outline.widthPt.takeIf { it > 0 },
            outline.heightPt.takeIf { it > 0 },
        )
        logImport("pdf catalog reason=$reason count=${outline.pageCount} bytes=${source.length()}")
        pageDir.mkdirs()
        return emptyList()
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

    private suspend fun pdfLayout(book: Book, index: Int): PageLayout {
        val source = book.readingCopyPath?.let { File(it, "source.bin") } ?: return PageLayout.EMPTY
        if (!source.isFile) return PageLayout.EMPTY
        val embedded = runCatching { FlavorPageText.embedded(source, index) }.getOrNull()
        if (embedded != null && embedded.text.isNotBlank()) {
            val sample = app.ebook.ocr.pdf.PdfPageTextMapper.sample(index, 612f, 792f, listOf(embedded.text))
            val verdict = TextLayerAssessor.assessPage(sample).verdict
            val letters = embedded.text.count { it.isLetter() }
            // A short real layer ("Alice tunnel") is under the 25-character
            // watermark cutoff, but it is still the page. OCR only replaces junk.
            val keep = verdict == TextLayerVerdict.GOOD ||
                (verdict == TextLayerVerdict.NONE && letters >= 8)
            android.util.Log.i(
                "EbookTts",
                "pdf-text decision=${if (keep) "layer" else "ocr"} page=$index chars=${embedded.text.length} verdict=$verdict",
            )
            if (keep) return embedded
        }
        val recognized = ocrLayout(book, index)
        if (recognized.text.isBlank()) {
            android.util.Log.i("EbookTts", "pdf-text decision=retry-ocr page=$index")
            return ocrLayout(book, index)
        }
        return recognized
    }

    private suspend fun djvuLayout(book: Book, index: Int): PageLayout {
        val source = book.readingCopyPath?.let { File(it, "source.bin") } ?: return PageLayout.EMPTY
        if (!source.isFile) return PageLayout.EMPTY
        val sexpr = runCatching { DjvuNative.nativePageText(source.absolutePath, index) }.getOrDefault("")
        val hidden = DjvuHiddenText.parse(sexpr)
        if (hidden.text.isNotBlank()) return hidden
        val recognized = ocrLayout(book, index)
        if (recognized.text.isNotBlank()) return recognized
        android.util.Log.i("EbookTts", "djvu-text retry-ocr page=$index")
        return ocrLayout(book, index)
    }

    private suspend fun ocrLayout(book: Book, index: Int): PageLayout {
        val image = ocrImage(book, index) ?: return PageLayout.EMPTY
        val engines = FlavorPdfOcr.engines(context)
        return try {
            val routed = FlavorOcr.router(engines).recognize(
                app.ebook.ocr.OcrImage.FileImage(image),
                app.ebook.ocr.OcrRequest(),
                app.ebook.ocr.PageColumnClassifier.of(1),
                index,
            )
            val map = OcrTextMapBuilder.build(listOf(routed.page), SpeechPolicy.readAloud())
            layoutFromOcr(map.text, map.spans)
        } catch (error: Exception) {
            logImport("page ocr $index failed", error)
            PageLayout.EMPTY
        } finally {
            image.delete()
            engines.forEach { runCatching { it.close() } }
        }
    }

    private fun ocrImage(book: Book, index: Int): File? {
        val bitmap = if (book.format == BookFormat.PDF) {
            val source = book.readingCopyPath?.let { File(it, "source.bin") } ?: return null
            if (!source.isFile) return null
            val rendered = try {
                FlavorPdfPages.renderBitmap(source, index, 1280)
            } catch (error: Throwable) {
                logImport("ocr page $index failed", error)
                null
            }
            if (rendered != null && pdfInk(rendered) > 0) {
                rendered
            } else {
                if (rendered != null && !rendered.isRecycled) rendered.recycle()
                // Two callers used to share ocr-<book>-<page>.png. One deleted it
                // while the other was still decoding, and a blank framework render
                // left OCR with no pixels at all.
                pdfEmbeddedGray(source)
            }
        } else {
            pageImage(book, index, 1280)
        } ?: return null
        val out = File.createTempFile("ocr-${book.id}-$index-", ".png", context.cacheDir)
        return try {
            java.io.FileOutputStream(out).use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 85, it) }
            out
        } catch (error: Throwable) {
            out.delete()
            logImport("ocr page $index encode failed", error)
            null
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private suspend fun copyOnce(
        input: java.io.InputStream,
        dest: File,
        total: Long,
        onStatus: (String) -> Unit,
    ): String? = kotlinx.coroutines.coroutineScope {
        val last = AtomicLong(System.currentTimeMillis())
        coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) runCatching { input.close() }
        }
        val watch = launch {
            while (isActive) {
                delay(5_000)
                if (PdfImportPlan.stalled(last.get(), System.currentTimeMillis())) {
                    logImport("copy stalled bytes=$total")
                    runCatching { input.close() }
                    onStatus("This file made no progress for 60 seconds.")
                }
            }
        }
        try {
            dest.parentFile?.mkdirs()
            java.io.FileOutputStream(dest).use { out ->
                val buffer = ByteArray(PdfImportPlan.COPY_BUFFER)
                var copied = 0L
                var shown = ""
                while (true) {
                    if (!isActive) throw CancellationException("Import cancelled.")
                    val read = try {
                        input.read(buffer)
                    } catch (error: java.io.IOException) {
                        if (!isActive) throw CancellationException("Import cancelled.")
                        if (PdfImportPlan.stalled(last.get(), System.currentTimeMillis())) {
                            throw IllegalStateException("This file made no progress for 60 seconds.")
                        }
                        throw error
                    }
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    copied += read
                    last.set(System.currentTimeMillis())
                    val label = PdfImportPlan.copyLabel(copied, total)
                    if (label != shown) {
                        shown = label
                        onStatus(label)
                    }
                }
                runCatching { out.fd.sync() }
            }
            null
        } finally {
            watch.cancel()
        }
    }

    private fun contentLength(uri: Uri): Long {
        val cursor = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null) ?: return -1L
        cursor.use {
            if (!it.moveToFirst()) return -1L
            val index = it.getColumnIndex(OpenableColumns.SIZE)
            return if (index >= 0) it.getLong(index) else -1L
        }
    }

    private fun moveIntoPlace(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (from.renameTo(to)) return
        from.copyTo(to, overwrite = true)
        from.delete()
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
                            if (!isActive) return@async index to null
                            val image = ocrImage(book, index)
                            val text = if (image == null) {
                                null
                            } else try {
                                recognize(image, index)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                android.util.Log.w(
                                    "EbookTts",
                                    "ocr-fail page=$index ${error.javaClass.simpleName} ${error.message}",
                                )
                                null
                            } finally {
                                image.delete()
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
                if (text.isNullOrBlank()) {
                    android.util.Log.w("EbookTts", "ocr-empty page=$index")
                    problems += "Couldn't read the text on page ${index + 1}."
                } else {
                    ocr[index] = text
                }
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
                            } catch (error: Exception) {
                                android.util.Log.w(
                                    "EbookTts",
                                    "ocr-fail page=$index ${error.javaClass.simpleName} ${error.message}",
                                )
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
                if (text.isNullOrBlank()) {
                    android.util.Log.w("EbookTts", "ocr-empty page=$index")
                    problems += "Couldn't read the text on page ${index + 1}."
                } else {
                    parts += text
                }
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

    /** The name the user picked, or the library title when the provider has no display name. */
    fun originalName(book: app.ebook.core.model.Book): String {
        val parsed = runCatching { Uri.parse(book.sourceUri) }.getOrNull()
        val fromSaf = parsed?.let { displayName(it) }?.takeIf { it.isNotBlank() }
        return (fromSaf ?: book.title).ifBlank { "book" }
    }

    private fun displayName(uri: Uri): String? {
        val cursor = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        val fromCursor = cursor?.use {
            if (!it.moveToFirst()) null
            else {
                val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) it.getString(index) else null
            }
        }
        if (!fromCursor.isNullOrBlank()) return fromCursor
        return uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.substringAfterLast(':')
            ?.takeIf { it.isNotBlank() && !it.startsWith("import-") }
    }
}
