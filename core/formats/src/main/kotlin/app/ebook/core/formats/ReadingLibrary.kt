// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.Book
import app.ebook.core.model.BookFormat
import java.io.File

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
)

/** App-private shelf. [Book.sourceUri] stays the SAF URI; the reading copy lives under [root]. */
class ReadingLibrary(private val root: File) {
    private val indexFile: File get() = File(root, "library.json")

    fun books(): List<Book> {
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
                )
            }.getOrNull()
        }
    }

    fun remove(book: Book) {
        book.readingCopyPath?.let { path -> runCatching { File(path).deleteRecursively() } }
        save(books().filterNot { it.id == book.id })
    }

    fun add(sourceUri: String, document: ImportedDocument, id: String, addedAtEpochMs: Long): Book {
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
        )
        save(books().filterNot { it.sourceUri == sourceUri && sourceUri.isNotBlank() } + book)
        return book
    }

    fun updateText(book: Book, speakable: String, pageRelativePaths: List<String>? = null) {
        val dir = book.readingCopyPath?.let(::File) ?: return
        File(dir, "speakable.txt").writeText(speakable)
        if (pageRelativePaths != null) {
            val meta = readMeta(dir).toMutableMap()
            meta["mode"] = ReadMode.PAGES.name
            meta["pages"] = pageRelativePaths
            writeAtomic(File(dir, "meta.json"), MiniJson.encode(meta))
        }
    }

    fun load(book: Book): LoadedReading? {
        val dir = book.readingCopyPath?.let(::File) ?: return null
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
            LoadedChapter(map["title"].jsonString().ifBlank { book.title }, file.readText(), file.parentFile ?: dir)
        }
        val pages = meta["pages"].jsonList().map { File(dir, it.jsonString()) }.filter { it.isFile }
        return LoadedReading(
            title = meta["title"].jsonString().ifBlank { book.title },
            authors = meta["authors"].jsonList().map { it.jsonString() },
            format = book.format,
            mode = mode,
            fixedLayout = meta["fixedLayout"].jsonBool(),
            speakableText = speakable,
            chapters = chapters,
            pages = pages,
            contentRoot = contentRoot,
        )
    }

    private fun writeDocument(dir: File, document: ImportedDocument) {
        File(dir, "speakable.txt").writeText(document.speakableText)
        val chapterMeta = mutableListOf<Map<String, String>>()
        val pageMeta = mutableListOf<String>()
        val epub = document.epubBytes
        if (epub != null) {
            val epubFile = File(dir, "book.epub")
            epubFile.writeBytes(epub)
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
        )
        writeAtomic(File(dir, "meta.json"), MiniJson.encode(meta))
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
            )
        }
        writeAtomic(indexFile, MiniJson.encode(payload))
    }

    private fun writeAtomic(file: File, text: String) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.writeText(text)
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
    fun inline(html: String, baseDir: File, sandbox: File): String {
        val withCss = Regex("(?is)<link\\b[^>]*>").replace(html) { match ->
            val tag = match.value
            val href = attr(tag, "href") ?: return@replace tag
            if (href.contains("://")) return@replace tag
            val file = resolve(baseDir, sandbox, href) ?: return@replace ""
            if (!file.isFile) return@replace ""
            "<style>${file.readText().replace(Regex("(?i)</style"), "")}</style>"
        }
        return Regex("(?i)(\\bsrc\\s*=\\s*)([\"'])([^\"']+)\\2").replace(withCss) { match ->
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
    }

    private fun attr(tag: String, name: String): String? =
        Regex("(?i)\\b$name\\s*=\\s*([\"'])([^\"']+)\\1").find(tag)?.groupValues?.get(2)

    private fun resolve(baseDir: File, sandbox: File, relative: String): File? {
        val cleaned = relative.substringBefore('?').substringBefore('#')
        if (cleaned.startsWith('/') || cleaned.contains('\\')) return null
        val file = File(baseDir, cleaned).canonicalFile
        val root = sandbox.canonicalFile
        val ok = file == root || file.path.startsWith(root.path + File.separator)
        return if (ok) file else null
    }
}
