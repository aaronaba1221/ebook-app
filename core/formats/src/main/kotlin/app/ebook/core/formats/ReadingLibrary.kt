// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.Book
import app.ebook.core.model.BookFormat
import app.ebook.core.model.ReadingLocator
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class LoadedChapter(val title: String, val html: String, val baseDir: File)

data class LoadedReading(
    val title: String,
    val authors: List<String>,
    val format: BookFormat,
    val mode: ReadMode,
    val fixedLayout: Boolean,
    val speakableText: String,
    val chapters: List<LoadedChapter>,
    val pages: List<File>,
    val contentRoot: File,
    val pageCount: Int = pages.size,
    val pageWidthPt: Int = 0,
    val pageHeightPt: Int = 0,
)

/** App-private shelf. [Book.sourceUri] stays the SAF URI; the reading copy lives under [root]. */
class ReadingLibrary(private val root: File) {
    private val indexFile: File get() = File(root, "library.json")

    fun books(): List<Book> {
        val key = rootKey()
        val modified = stampModified()
        val length = stampLength()
        synchronized(lockFor(key)) {
            snapshots[key]?.let { cached ->
                if (cached.modified == modified && cached.length == length) return cached.books
            }
        }
        val parsed = readIndexFile()
        val modifiedAfter = stampModified()
        val lengthAfter = stampLength()
        if (modifiedAfter == modified && lengthAfter == length) {
            synchronized(lockFor(key)) {
                val current = snapshots[key]
                if (current == null || (current.modified == modified && current.length == length)) {
                    snapshots[key] = IndexSnapshot(modified, length, parsed)
                }
            }
        }
        return synchronized(lockFor(key)) {
            snapshots[key]?.takeIf { it.modified == stampModified() && it.length == stampLength() }?.books
                ?: parsed
        }
    }

    /** Always parses library.json. The shelf benchmark uses this as the uncached path. */
    internal fun readIndexFile(): List<Book> {
        if (!indexFile.isFile) return emptyList()
        val parsed = try {
            MiniJson.parse(indexFile.readText())
        } catch (_: Exception) {
            return emptyList()
        }
        val entries = parsed as? List<*> ?: return emptyList()
        return entries.mapNotNull { item ->
            runCatching {
                val map = item as? Map<*, *> ?: return@runCatching null
                val format = BookFormat.valueOf(map["format"].jsonString())
                Book(
                    id = map["id"].jsonString(),
                    title = map["title"].jsonString(),
                    authors = map["authors"].jsonList().map { it.jsonString() },
                    format = format,
                    sourceUri = map["sourceUri"].jsonString(),
                    addedAtEpochMs = (map["addedAtEpochMs"] as? Long) ?: (map["addedAtEpochMs"] as? Int)?.toLong() ?: 0L,
                    readingCopyPath = map["readingCopyPath"].jsonString().ifBlank { null },
                    importing = map["importing"] == true,
                    lastLocator = map["lastLocator"].jsonString().ifBlank { null }?.let(::ReadingLocator),
                )
            }.getOrNull()
        }
    }

    /** Rewrites [Book.lastLocator] for one shelf row. The value is locator JSON. */
    fun rememberPlace(bookId: String, locatorJson: String) {
        val current = books()
        if (current.none { it.id == bookId }) return
        save(current.map { book ->
            if (book.id == bookId) book.copy(lastLocator = ReadingLocator(locatorJson)) else book
        })
    }

    /** A non-DRM Readium failure. The next open uses the previous reader and does not try again. */
    fun markReadiumFailed(book: Book) {
        val dir = book.readingCopyPath?.let(::File) ?: return
        dir.mkdirs()
        File(dir, ".readium-failed").writeText("1")
    }

    fun readiumFailed(book: Book): Boolean {
        val dir = book.readingCopyPath ?: return false
        return File(dir, ".readium-failed").isFile
    }

    fun clearReadiumFailed(book: Book) {
        val dir = book.readingCopyPath ?: return
        File(dir, ".readium-failed").delete()
    }

    fun remove(book: Book) {
        deleteReadingCopy(book.readingCopyPath)
        save(books().filterNot { it.id == book.id })
    }

    /** Deletes [path] only when it is a child of this library's books directory. */
    fun deleteReadingCopy(path: String?) {
        if (path.isNullOrBlank()) return
        val booksRoot = File(root, "books").canonicalFile
        val target = runCatching { File(path).canonicalFile }.getOrNull() ?: return
        val prefix = booksRoot.path + File.separator
        if (!target.path.startsWith(prefix)) return
        runCatching { target.deleteRecursively() }
    }

    fun add(sourceUri: String, document: ImportedDocument, id: String, addedAtEpochMs: Long, importing: Boolean = false): Book {
        val dir = File(root, "books/$id")
        dir.mkdirs()
        writeDocument(dir, document)
        val book = Book(
            id = id,
            title = document.title,
            authors = document.authors,
            format = document.format,
            sourceUri = sourceUri,
            addedAtEpochMs = addedAtEpochMs,
            readingCopyPath = dir.absolutePath,
            importing = importing,
        )
        if (importing) File(dir, ".importing").writeText("1")
        save(books().filterNot { it.sourceUri == sourceUri && sourceUri.isNotBlank() } + book)
        return book
    }

    /** Rewrites an existing shelf row once the real document is parsed. The id and path stay. */
    fun replace(book: Book, document: ImportedDocument): Book {
        val dir = book.readingCopyPath?.let(::File) ?: return book
        if (dir.exists()) dir.deleteRecursively()
        dir.mkdirs()
        writeDocument(dir, document)
        if (book.importing) File(dir, ".importing").writeText("1")
        val updated = book.copy(
            title = document.title,
            authors = document.authors,
            format = document.format,
        )
        save(books().map { if (it.id == updated.id) updated else it })
        return updated
    }

    /** The row can be opened. Called after OCR, or immediately when the book needs none. */
    fun markReady(book: Book): Book {
        val updated = book.copy(importing = false)
        book.readingCopyPath?.let { File(it, ".importing").delete() }
        save(books().map { if (it.id == updated.id) updated else it })
        return updated
    }

    /** Drops rows left behind when import was killed before OCR finished. */
    fun removeUnfinished() {
        val doomed = books().filter { book ->
            if (book.importing) return@filter true
            val dir = book.readingCopyPath?.let(::File) ?: return@filter false
            File(dir, ".importing").isFile
        }
        doomed.forEach { remove(it) }
    }

    fun updateText(
        book: Book,
        speakable: String,
        pageRelativePaths: List<String>? = null,
        pageCount: Int? = null,
        pageWidthPt: Int? = null,
        pageHeightPt: Int? = null,
    ) {
        val dir = book.readingCopyPath?.let(::File) ?: return
        File(dir, "speakable.txt").writeText(speakable)
        if (pageRelativePaths != null || pageCount != null || pageWidthPt != null || pageHeightPt != null) {
            val meta = readMeta(dir).toMutableMap()
            if (pageRelativePaths != null) {
                meta["mode"] = ReadMode.PAGES.name
                meta["pages"] = pageRelativePaths
            }
            if (pageCount != null) meta["pageCount"] = pageCount
            if (pageWidthPt != null) meta["pageWidthPt"] = pageWidthPt
            if (pageHeightPt != null) meta["pageHeightPt"] = pageHeightPt
            writeAtomic(File(dir, "meta.json"), MiniJson.encode(meta))
        }
        bumpContent()
    }

    /**
     * Older imports saved a fixed-layout PDF with an empty page list and no importing
     * marker, so [removeUnfinished] left them on the shelf. [render] reads source.bin.
     * A book with `.pdf-render-failed` is skipped until [retryFixedPdf].
     * Returns how many books gained pages.
     */
    fun repairEmptyFixedPages(render: (source: File, pageDir: File) -> List<File>): Int =
        books().count { book ->
            val hadPages = load(book)?.pages?.isNotEmpty() == true
            repairFixedPdf(book, render = render) && !hadPages
        }

    /** Deletes the failure marker and tries once. */
    fun retryFixedPdf(book: Book, render: (source: File, pageDir: File) -> List<File>): Boolean {
        val dir = book.readingCopyPath?.let(::File) ?: return false
        File(dir, ".pdf-render-failed").delete()
        return repairFixedPdf(book, force = true, render = render)
    }

    fun repairFixedPdf(
        book: Book,
        force: Boolean = false,
        render: (source: File, pageDir: File) -> List<File>,
    ): Boolean {
        if (book.importing || book.format != BookFormat.PDF) return false
        val dir = book.readingCopyPath?.let(::File) ?: return false
        if (File(dir, ".importing").isFile) return false
        val marker = File(dir, ".pdf-render-failed")
        if (force) marker.delete() else if (marker.isFile) return false
        val loaded = load(book) ?: return false
        if (loaded.pageCount > 0 || loaded.pages.isNotEmpty()) return true
        if (!loaded.fixedLayout) return false
        val source = File(dir, "source.bin")
        if (!source.isFile || source.length() <= 0L) return false
        val rendered = try {
            render(source, File(dir, "pages"))
        } catch (error: Throwable) {
            marker.writeText(error.javaClass.name + ": " + (error.message ?: ""))
            return false
        }
        if (rendered.isEmpty()) {
            val counted = load(book)?.pageCount ?: 0
            if (counted > 0) {
                marker.delete()
                return true
            }
            marker.writeText("no pages")
            return false
        }
        updateText(book, loaded.speakableText, rendered.map { "pages/${it.name}" })
        marker.delete()
        return true
    }

    fun load(book: Book): LoadedReading? {
        val current = migrate(book)
        val dir = current.readingCopyPath?.let(::File) ?: return null
        if (!dir.isDirectory) return null
        val meta = readMeta(dir)
        val mode = runCatching { ReadMode.valueOf(meta["mode"].jsonString()) }.getOrDefault(ReadMode.REFLOW)
        val speakable = File(dir, "speakable.txt").takeIf { it.isFile }?.readText().orEmpty()
        val publication = File(dir, "publication")
        val contentRoot = if (publication.isDirectory) publication else dir
        val chapters = meta["chapters"].jsonList().mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val relative = map["html"].jsonString()
            val file = File(dir, relative)
            if (!file.isFile) return@mapNotNull null
            LoadedChapter(map["title"].jsonString().ifBlank { current.title }, file.readText(), file.parentFile ?: dir)
        }
        val pages = meta["pages"].jsonList().map { File(dir, it.jsonString()) }.filter { it.isFile }
        val declared = (meta["pageCount"] as? Long)?.toInt() ?: (meta["pageCount"] as? Int)
        val pageCount = (declared ?: pages.size).coerceAtLeast(pages.size)
        return LoadedReading(
            title = meta["title"].jsonString().ifBlank { current.title },
            authors = meta["authors"].jsonList().map { it.jsonString() },
            format = book.format,
            mode = mode,
            fixedLayout = meta["fixedLayout"].jsonBool(),
            speakableText = speakable,
            chapters = chapters,
            pages = pages,
            contentRoot = contentRoot,
            pageCount = pageCount,
            pageWidthPt = (meta["pageWidthPt"] as? Long)?.toInt() ?: (meta["pageWidthPt"] as? Int) ?: 0,
            pageHeightPt = (meta["pageHeightPt"] as? Long)?.toInt() ?: (meta["pageHeightPt"] as? Int) ?: 0,
        )
    }

    private fun writeDocument(dir: File, document: ImportedDocument) {
        File(dir, "speakable.txt").writeText(document.speakableText)
        val chapterMeta = mutableListOf<Map<String, String>>()
        val pageMeta = mutableListOf<String>()
        val epubFile = File(dir, "book.epub")
        val epubBytes = document.epubBytes
        val epubSource = document.epubSource
        if (epubBytes != null) {
            epubFile.writeBytes(epubBytes)
        } else if (epubSource != null && epubSource.isFile) {
            epubSource.inputStream().use { input -> epubFile.outputStream().use { input.copyTo(it) } }
        }
        if (epubFile.isFile && (epubBytes != null || epubSource != null)) {
            val publication = File(dir, "publication")
            unzipSafely(epubFile, publication)
            val parsed = runCatching { EpubPackage.read(epubFile) }.getOrNull()
            parsed?.chapters?.forEach { chapter ->
                val html = File(publication, chapter.href)
                if (html.isFile) {
                    chapterMeta += mapOf("title" to chapter.title, "html" to "publication/${chapter.href}")
                }
            }
            if (document.mode == ReadMode.PAGES) {
                parsed?.chapters?.forEach { chapter ->
                    val htmlFile = File(publication, chapter.href)
                    Regex("src=\"([^\"]+)\"").findAll(chapter.xhtml).forEach { match ->
                        val image = File(htmlFile.parentFile, match.groupValues[1])
                        if (image.isFile && isImageName(image.name)) {
                            pageMeta += image.relativeTo(dir).invariantPath()
                        }
                    }
                }
                if (pageMeta.isEmpty()) {
                    publication.walkTopDown().filter { it.isFile && isImageName(it.name) }
                        .sortedWith { a, b -> naturalCompare(a.path, b.path) }
                        .forEach { pageMeta += it.relativeTo(dir).invariantPath() }
                }
            }
        }
        val meta = mapOf(
            "title" to document.title,
            "authors" to document.authors,
            "format" to document.format.name,
            "mode" to document.mode.name,
            "fixedLayout" to document.fixedLayout,
            "needsPlatformPdf" to document.needsPlatformPdf,
            "needsImageOcr" to document.needsImageOcr,
            "chapters" to chapterMeta,
            "pages" to pageMeta,
            "pageCount" to (if (document.pageCount > 0) document.pageCount else pageMeta.size),
        )
        writeAtomic(File(dir, "meta.json"), MiniJson.encode(meta))
    }

    /**
     * Older imports kept the temp-file title and HTML `<br>` that Readium rejects.
     * The locator, id, and copied book stay. The repair runs once per reading copy.
     */
    private fun migrate(book: Book): Book {
        val dir = book.readingCopyPath?.let(::File) ?: return book
        if (!dir.isDirectory) return book
        val marker = File(dir, LibraryMigration.MARKER)
        if (marker.isFile) return book
        LibraryMigration.repairZip(File(dir, "book.epub"))
        LibraryMigration.repairTree(File(dir, "publication"))
        if (book.format == app.ebook.core.model.BookFormat.XPS) {
            val source = File(dir, "source.bin")
            if (source.isFile) {
                val parsed = runCatching {
                    XpsConvert.convert(source, LibraryMigration.titleFromSource(book.sourceUri))
                }.getOrNull()
                if (parsed is ImportResult.Ok) writeDocument(dir, parsed.document)
            }
        }
        val htmlFile = File(dir, "publication").walkTopDown()
            .firstOrNull { it.isFile && it.extension.equals("xhtml", true) }
        val html = htmlFile?.let { runCatching { it.readText() }.getOrNull() }.orEmpty()
        val epubTitle = runCatching { EpubPackage.read(File(dir, "book.epub")).title }.getOrNull()
        val meta = readMeta(dir).toMutableMap()
        val chosen = LibraryMigration.chooseTitle(
            book.title,
            listOf(
                epubTitle,
                LibraryMigration.htmlTitle(html),
                LibraryMigration.headingTitle(html),
                LibraryMigration.titleFromSource(book.sourceUri),
                meta["title"]?.let { it as? String ?: it.toString() },
            ),
        )
        val updated = if (chosen == book.title) {
            book
        } else {
            if (meta.isNotEmpty()) {
                meta["title"] = chosen
                writeAtomic(File(dir, "meta.json"), MiniJson.encode(meta))
            }
            // Keep the shelf row's locator. The caller may be holding an older Book.
            save(books().map { if (it.id == book.id) it.copy(title = chosen) else it })
            book.copy(title = chosen, lastLocator = books().find { it.id == book.id }?.lastLocator)
        }
        marker.writeText("1")
        return updated
    }

    private fun readMeta(dir: File): Map<String, Any?> {
        val file = File(dir, "meta.json")
        if (!file.isFile) return emptyMap()
        return MiniJson.parse(file.readText()).jsonMap()
    }

    private fun save(books: List<Book>) {
        root.mkdirs()
        val payload = books.map { book ->
            mapOf(
                "id" to book.id,
                "title" to book.title,
                "authors" to book.authors,
                "format" to book.format.name,
                "sourceUri" to book.sourceUri,
                "addedAtEpochMs" to book.addedAtEpochMs,
                "readingCopyPath" to book.readingCopyPath.orEmpty(),
                "importing" to book.importing,
                "lastLocator" to book.lastLocator?.json.orEmpty(),
            )
        }
        writeAtomic(indexFile, MiniJson.encode(payload))
        val key = rootKey()
        synchronized(lockFor(key)) {
            snapshots[key] = IndexSnapshot(stampModified(), stampLength(), books)
        }
    }

    private fun rootKey(): String = runCatching { root.canonicalFile.path }.getOrDefault(root.absolutePath)

    private fun stampModified(): Long = if (indexFile.isFile) indexFile.lastModified() else 0L

    private fun stampLength(): Long = if (indexFile.isFile) indexFile.length() else 0L

    companion object {
        private data class IndexSnapshot(val modified: Long, val length: Long, val books: List<Book>)

        private val snapshots = ConcurrentHashMap<String, IndexSnapshot>()
        private val locks = ConcurrentHashMap<String, Any>()

        private fun lockFor(key: String): Any = locks.getOrPut(key) { Any() }

        private val generation = AtomicInteger(0)
        private val listeners = CopyOnWriteArrayList<() -> Unit>()

        fun contentGeneration(): Int = generation.get()

        /** Fires after page metadata is written, including from the import thread. */
        fun addContentListener(listener: () -> Unit): () -> Unit {
            listeners += listener
            return { listeners -= listener }
        }

        internal fun bumpContent() {
            generation.incrementAndGet()
            listeners.forEach { runCatching { it() } }
        }
    }

    private fun writeAtomic(file: File, text: String) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        java.io.FileOutputStream(temp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!temp.renameTo(file)) {
            java.io.FileOutputStream(file).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            temp.delete()
        }
    }

    private fun File.invariantPath(): String = path.replace('\\', '/')

    private fun isImageName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("png", "jpg", "jpeg", "gif", "webp")
    }
}

object HtmlInliner {
    private val linkTag = Regex("(?is)<link\\b[^>]*>")
    private val srcAttr = Regex("(?i)(\\bsrc\\s*=\\s*)([\"'])([^\"']+)\\2")
    private val styleClose = Regex("(?i)</style")
    private val attrPattern = { name: String -> Regex("(?i)\\b$name\\s*=\\s*([\"'])([^\"']+)\\1") }
    private val cache = object : LinkedHashMap<String, String>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 6
    }

    fun clearMemory() = synchronized(cache) { cache.clear() }

    fun inline(
        html: String,
        baseDir: File,
        sandbox: File,
        transparentPage: Boolean = false,
        textColorHex: String? = null,
    ): String {
        val key = html.length.toString() + ":" + html.hashCode() + ":" + baseDir.path + ":" + sandbox.path + ":" + transparentPage + ":" + textColorHex
        if (html.length > 200_000) return inlineUncached(html, baseDir, sandbox, transparentPage, textColorHex)
        synchronized(cache) { cache[key] }?.let { return it }
        val built = inlineUncached(html, baseDir, sandbox, transparentPage, textColorHex)
        synchronized(cache) { cache[key] = built }
        return built
    }

    internal fun inlineUncached(
        html: String,
        baseDir: File,
        sandbox: File,
        transparentPage: Boolean = false,
        textColorHex: String? = null,
    ): String {
        val withCss = linkTag.replace(html) { match ->
            val tag = match.value
            val href = attr(tag, "href") ?: return@replace tag
            if (href.contains("://")) return@replace tag
            val file = resolve(baseDir, sandbox, href) ?: return@replace ""
            if (!file.isFile) return@replace ""
            "<style>${file.readText().replace(styleClose, "")}</style>"
        }
        val inlined = srcAttr.replace(withCss) { match ->
            val src = match.groupValues[3]
            if (src.contains("://") || src.startsWith("data:")) return@replace match.value
            val file = resolve(baseDir, sandbox, src) ?: return@replace "${match.groupValues[1]}${match.groupValues[2]}${match.groupValues[2]}"
            if (!file.isFile) return@replace match.value
            val b64 = java.util.Base64.getEncoder().encodeToString(file.readBytes())
            val type = when (file.extension.lowercase()) {
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "svg" -> "image/svg+xml"
                else -> "image/jpeg"
            }
            "${match.groupValues[1]}${match.groupValues[2]}data:$type;base64,$b64${match.groupValues[2]}"
        }
        if (!transparentPage && textColorHex == null) return inlined
        val color = textColorHex?.let { "color:$it !important;" }.orEmpty()
        val backdrop = if (transparentPage) {
            "background:transparent !important;background-color:transparent !important;"
        } else {
            ""
        }
        return inlined + "<style id=\"ebook-page\">html,body{$backdrop$color}</style>"
    }

    private fun attr(tag: String, name: String): String? =
        attrPattern(name).find(tag)?.groupValues?.get(2)

    private fun resolve(baseDir: File, sandbox: File, relative: String): File? {
        val cleaned = relative.substringBefore('?').substringBefore('#')
        if (cleaned.startsWith('/') || cleaned.contains('\\')) return null
        val file = File(baseDir, cleaned).canonicalFile
        val root = sandbox.canonicalFile
        val ok = file == root || file.path.startsWith(root.path + File.separator)
        return if (ok) file else null
    }
}
