// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import java.io.File
import java.util.zip.ZipFile

enum class ReadMode { REFLOW, PAGES }

/** User-visible import failures the app shows when the core importer is not the one rejecting the file. */
object ImportMessages {
    const val PDF_NO_PAGES = "Couldn't open the pages in that PDF."
}

data class ImportedDocument(
    val format: BookFormat,
    val title: String,
    val authors: List<String>,
    val fixedLayout: Boolean,
    val mode: ReadMode,
    val speakableText: String,
    val epubBytes: ByteArray?,
    /** When set, the library copies this file instead of holding [epubBytes] in memory. */
    val epubSource: File? = null,
    val needsPlatformPdf: Boolean = false,
    val needsImageOcr: Boolean = false,
    /** Fixed-layout page count when the pages are read from the original file on demand. */
    val pageCount: Int = 0,
)

data class PdfOutline(val pageCount: Int, val widthPt: Int, val heightPt: Int)

sealed class ImportResult {
    data class Ok(val document: ImportedDocument) : ImportResult()
    data class Rejected(val message: String, val drm: Boolean) : ImportResult()
}

internal object Messages {
    const val adept = "This EPUB is protected with Adobe ADEPT DRM. This app does not remove DRM."
    const val lcp = "This EPUB is protected with Readium LCP. This app does not remove DRM."
    const val epubEncryption = "This EPUB is encrypted. This app does not remove DRM."
    const val kindleDrm = "This Kindle book is protected with Kindle DRM. This app does not remove DRM."
    const val huff = "This Kindle book is DRM-free but uses HUFF/CDIC compression, and the Kindle reader is not loaded. Nothing was decrypted."
    const val pdfEncrypted = "This PDF is encrypted. This app does not remove passwords or DRM."
    const val pdfNoPages = ImportMessages.PDF_NO_PAGES
    const val officeEncrypted = "This document is encrypted. This app does not remove passwords or DRM."
    const val rarPassword = "This CBR archive is password-protected. This app does not bypass archive passwords."
    const val djvuUnavailable = "This is a DjVu file, and the DjVu reader is not loaded."
    const val topaz = "This Topaz book is not supported. This app does not remove Kindle DRM and does not open Topaz."
    const val kfx = "This KFX book is not supported. This app does not remove Kindle DRM and does not open KFX."
    const val unknown = "That file is not a supported ebook."
}

/**
 * What the system document picker is asked to show.
 * [type] is star-slash-star and [mimeTypes] includes star-slash-star plus application/octet-stream
 * so a provider that does not know application/x-mobipocket-ebook still lists the file.
 */
object ImportPickerSpec {
    const val ACTION = "android.intent.action.OPEN_DOCUMENT"
    const val CATEGORY_OPENABLE = "android.intent.category.OPENABLE"
    const val EXTENSION_EXTRA = "android.provider.extra.FILTER_EXTENSIONS"

    val extensions: List<String> = listOf(
        "epub", "pdf", "cbz", "cbr", "mobi", "azw", "azw3", "kf8", "prc",
        "fb2", "txt", "text", "html", "htm", "xhtml", "md", "markdown",
        "rtf", "docx", "djvu", "djv", "jpg", "jpeg", "png", "webp", "xps",
    )

    val mimeTypes: List<String> = buildList {
        add("*/*")
        add("application/octet-stream")
        BookFormat.entries.forEach { addAll(it.mimeTypes) }
        add("application/x-fictionbook+xml")
        add("application/zip")
    }.distinct()

    data class Fields(
        val action: String,
        val categories: List<String>,
        val type: String,
        val mimeTypes: List<String>,
        val allowMultiple: Boolean,
        val extensionExtraKey: String,
        val extensions: List<String>,
    )

    fun fields(allowMultiple: Boolean): Fields = Fields(
        action = ACTION,
        categories = listOf(CATEGORY_OPENABLE),
        type = "*/*",
        mimeTypes = mimeTypes,
        allowMultiple = allowMultiple,
        extensionExtraKey = EXTENSION_EXTRA,
        extensions = extensions,
    )
}

/** Persist succeeded or failed. A failed persist still keeps the local copy. */
object SafImportPolicy {
    fun releaseGrant(persisted: Boolean, addedToLibrary: Boolean): Boolean = persisted && !addedToLibrary

    fun keepLocalCopy(persistError: Throwable?): Boolean = persistError == null || persistError is SecurityException

    /** A grant already held from an earlier import is reused. Take is only for a new URI. */
    fun shouldTakePersistable(alreadyHeld: Boolean): Boolean = !alreadyHeld

    /** A user delete releases a persisted content URI. It never deletes the provider's file. */
    fun releaseStoredGrant(sourceUri: String): Boolean = sourceUri.startsWith("content:")
}

object EbookImporter {
    fun read(file: File, displayName: String? = null): ImportResult = try {
        readOrThrow(file, displayName)
    } catch (_: OutOfMemoryError) {
        ImportResult.Rejected("That file is too large to import.", drm = false)
    } catch (error: Exception) {
        ImportResult.Rejected(error.message ?: Messages.unknown, drm = false)
    }

    private fun readOrThrow(file: File, displayName: String?): ImportResult {
        val head = file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            val n = input.read(buf)
            if (n <= 0) ByteArray(0) else buf.copyOf(n)
        }
        if (head.isEmpty()) return ImportResult.Rejected(Messages.unknown, drm = false)
        val name = displayName ?: file.name
        return when (sniff(head, name, file)) {
            Kind.EPUB -> readEpub(file, name)
            Kind.PDF -> readPdf(file, name)
            Kind.DOCX -> runCatching { ZipFormats.convertDocx(file, name) }.getOrElse { failed(it) }
            Kind.XPS -> runCatching { XpsConvert.convert(file, name) }.getOrElse { failed(it) }
            Kind.FB2_ZIP -> readFb2Zip(file, name)
            Kind.FB2 -> runCatching {
                ZipFormats.convertFb2(stripFb2Binaries(file.readBytes()), name.substringBeforeLast('.'))
            }.getOrElse { failed(it) }
            Kind.CBZ -> runCatching { ZipFormats.convertCbz(file, name) }.getOrElse { failed(it) }
            Kind.CBR -> runCatching { CbrConvert.convert(file, name) }.getOrElse { failed(it) }
            Kind.MOBI -> runCatching { MobiConvert.convert(file) }.getOrElse { failed(it) }
            Kind.TOPAZ -> ImportResult.Rejected(Messages.topaz, drm = false)
            Kind.KFX -> ImportResult.Rejected(Messages.kfx, drm = false)
            Kind.RTF -> readTextLike(file, name, BookFormat.RTF) { bytes -> rtfToText(bytes.toString(Charsets.UTF_8)) }
            Kind.HTML -> readHtml(file, name)
            Kind.MARKDOWN -> readMarkdown(file, name)
            Kind.TXT -> readStreamedText(file, name)
            Kind.DJVU -> readDjvu(file, name)
            Kind.IMAGE -> readImage(file, name, head)
            Kind.OLE_ENCRYPTED -> ImportResult.Rejected(Messages.officeEncrypted, drm = true)
            Kind.OLE_OTHER -> ImportResult.Rejected(
                "That looks like a legacy Word .doc file. Save it as DOCX and import that.",
                drm = false,
            )
            Kind.UNKNOWN -> ImportResult.Rejected(Messages.unknown, drm = false)
        }
    }

    private enum class Kind {
        EPUB, PDF, DOCX, XPS, FB2, FB2_ZIP, CBZ, CBR, MOBI, RTF, HTML, MARKDOWN, TXT, DJVU, IMAGE,
        TOPAZ, KFX, OLE_ENCRYPTED, OLE_OTHER, UNKNOWN,
    }

    private fun sniff(head: ByteArray, displayName: String, file: File): Kind {
        if (head.startsWith("%PDF".toByteArray())) return Kind.PDF
        if (head.startsWith("TPZ0".toByteArray())) return Kind.TOPAZ
        if (isDjvu(head)) return Kind.DJVU
        if (isRar(head)) return Kind.CBR
        if (isOle(head)) {
            val sample = sample(file, 256 * 1024)
            return if (containsUtf16(sample, "EncryptionInfo") || containsUtf16(sample, "EncryptedPackage")) {
                Kind.OLE_ENCRYPTED
            } else {
                Kind.OLE_OTHER
            }
        }
        if (isPng(head) || isJpeg(head) || isWebp(head)) return Kind.IMAGE
        if (head.size >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
            ZipSafety.check(file)
            return sniffZip(file)
        }
        if (isMobi(head, file)) return Kind.MOBI
        val text = decodeText(head)
        val trimmed = text.trimStart()
        if (trimmed.startsWith("{\\rtf")) return Kind.RTF
        if (trimmed.contains("<FictionBook") || trimmed.contains("fictionbook/2.0")) return Kind.FB2
        if (looksLikeHtml(trimmed)) return Kind.HTML
        val ext = displayName.substringAfterLast('.', "").lowercase()
        if (ext == "kfx" || ext == "azw8") return Kind.KFX
        val signals = markdownSignals(text)
        if (signals >= 2 || (signals >= 1 && ext in setOf("md", "markdown", "mdown"))) return Kind.MARKDOWN
        if (textLooksPlain(text)) return Kind.TXT
        return Kind.UNKNOWN
    }

    private fun sniffZip(file: File): Kind = runCatching {
        ZipFile(file).use { zip ->
            val names = zip.entries().asSequence().map { it.name.replace('\\', '/') }.toList()
            val mime = zip.getEntry("mimetype")?.let { entry ->
                zip.getInputStream(entry).use { it.readBytes() }.toString(Charsets.US_ASCII).trim()
            }
            when {
                mime == "application/epub+zip" || names.any { it.equals("META-INF/container.xml", true) } -> Kind.EPUB
                names.any { it.equals("EncryptionInfo", true) || it.equals("EncryptedPackage", true) } -> Kind.DOCX
                names.any { it.equals("word/document.xml", true) } -> Kind.DOCX
                names.any { it.endsWith(".fb2", true) } -> Kind.FB2_ZIP
                names.any { it.endsWith(".fpage", true) || it.endsWith("FixedDocumentSequence.fdseq", true) } -> Kind.XPS
                names.count { isZipImage(it) } > 0 -> Kind.CBZ
                else -> Kind.UNKNOWN
            }
        }
    }.getOrDefault(Kind.UNKNOWN)

    private fun readEpub(file: File, name: String): ImportResult = runCatching {
        val rewritten = EpubPackage.rewriteOversized(file)
        if (rewritten != null) {
            val title = rewritten.title.ifBlank { name.substringBeforeLast('.') }
            return ImportResult.Ok(
                ImportedDocument(
                    format = BookFormat.EPUB,
                    title = title,
                    authors = rewritten.authors,
                    fixedLayout = rewritten.fixedLayout,
                    mode = if (rewritten.fixedLayout && rewritten.firstText.isBlank()) ReadMode.PAGES else ReadMode.REFLOW,
                    speakableText = rewritten.firstText,
                    epubBytes = null,
                    epubSource = rewritten.epub,
                ),
            )
        }
        val parsed = EpubPackage.read(file)
        when (parsed.protectedScheme) {
            null -> {
                val chapters = parsed.chapters.flatMap { chapter ->
                    if (chapter.text.length <= ChapterSplit.MAX_CHARS && chapter.xhtml.length <= ChapterSplit.MAX_CHARS * 2) {
                        listOf(EpubChapter(chapter.title, chapter.xhtml, chapter.text))
                    } else {
                        chaptersFromHtml(chapter.title, chapter.xhtml)
                    }
                }
                val text = boundedSpeakable(chapters)
                val title = parsed.title.ifBlank { name.substringBeforeLast('.') }
                val rewritten = chapters.size != parsed.chapters.size
                ImportResult.Ok(
                    ImportedDocument(
                        format = BookFormat.EPUB,
                        title = title,
                        authors = parsed.authors,
                        fixedLayout = parsed.fixedLayout,
                        mode = if (parsed.fixedLayout && text.isBlank()) ReadMode.PAGES else ReadMode.REFLOW,
                        speakableText = text,
                        epubBytes = if (rewritten) {
                            EpubPackage.write(EpubSpec(title, parsed.authors, chapters, parsed.fixedLayout))
                        } else {
                            null
                        },
                        epubSource = if (rewritten) null else file,
                    ),
                )
            }
            "Adobe ADEPT" -> ImportResult.Rejected(Messages.adept, drm = true)
            "Readium LCP" -> ImportResult.Rejected(Messages.lcp, drm = true)
            else -> ImportResult.Rejected(Messages.epubEncryption, drm = true)
        }
    }.getOrElse { failed(it) }

    private fun readPdf(file: File, name: String): ImportResult {
        if (pdfEncrypted(file)) return ImportResult.Rejected(Messages.pdfEncrypted, drm = true)
        val title = name.substringBeforeLast('.').ifBlank { "PDF" }
        val sketch = if (file.length() <= PdfImportPlan.INLINE_TEXT_BYTES) {
            PdfSketch.read(file)
        } else {
            PdfSketch.Sketch(PdfSketch.outline(file).pageCount, "")
        }
        if (sketch.text.isNotBlank()) {
            val chapter = EpubChapter(title, xhtmlDocument(title, paragraphsToHtml(sketch.text)), sketch.text)
            return ImportResult.Ok(
                document(
                    BookFormat.PDF,
                    title,
                    emptyList(),
                    sketch.text,
                    listOf(chapter),
                    fixedLayout = true,
                    mode = ReadMode.PAGES,
                    needsPlatformPdf = true,
                ),
            )
        }
        return ImportResult.Ok(
            ImportedDocument(
                format = BookFormat.PDF,
                title = title,
                authors = emptyList(),
                fixedLayout = true,
                mode = ReadMode.PAGES,
                speakableText = "",
                epubBytes = null,
                needsPlatformPdf = true,
            ),
        )
    }

    /** Page count and the first page's point size, without rendering or inflating the file. */
    fun pdfOutline(file: File): PdfOutline {
        val outline = PdfSketch.outline(file)
        return PdfOutline(outline.pageCount, outline.widthPt, outline.heightPt)
    }

    /** Text layer, read off the import path for a large PDF. Empty when the file has no literal text. */
    fun pdfText(file: File): String = if (pdfEncrypted(file)) "" else PdfSketch.read(file).text

    /** Image names inside a CBZ, in reading order. The bytes stay in the archive until a page is shown. */
    fun comicPageNames(file: File): List<String> = ZipFormats.imageNames(file)

    /** Copies CBR or DjVu pages onto disk so the reader can open one image at a time. */
    fun stageFixedPages(source: File, format: app.ebook.core.model.BookFormat, pageDir: File): List<File> = when (format) {
        app.ebook.core.model.BookFormat.CBR -> CbrConvert.extract(source, pageDir)
        app.ebook.core.model.BookFormat.DJVU -> KindleCodecs.djvuPages?.invoke(source, pageDir).orEmpty()
        else -> emptyList()
    }

    fun copyCbrPage(source: File, index: Int, dest: File): Boolean = CbrConvert.copyPage(source, index, dest)

    internal fun pdfEncrypted(file: File): Boolean {
        val head = sample(file, 8 * 1024).toString(Charsets.ISO_8859_1)
        if (encryptName(head)) return true
        val tailLen = minOf(file.length(), 64 * 1024L).toInt()
        if (tailLen <= 0) return false
        val tail = ByteArray(tailLen)
        file.inputStream().use { input ->
            val skip = file.length() - tailLen
            var left = skip
            while (left > 0) {
                val n = input.skip(left)
                if (n <= 0) break
                left -= n
            }
            input.read(tail)
        }
        val window = tail.toString(Charsets.ISO_8859_1)
        val start = window.lastIndexOf("startxref")
        val region = if (start >= 0) window.substring(maxOf(0, start - 8192), start) else window
        return encryptName(region)
    }

    private fun encryptName(window: String): Boolean = Regex("/Encrypt(?![A-Za-z0-9])").containsMatchIn(window)

    private fun readFb2Zip(file: File, name: String): ImportResult = runCatching {
        ZipSafety.check(file)
        ZipFile(file).use { zip ->
            val entry = zip.entries().asSequence().first { it.name.endsWith(".fb2", true) }
            val raw = zip.getInputStream(entry).use { it.readBytes() }
            ZipFormats.convertFb2(stripFb2Binaries(raw), name.substringBeforeLast('.'))
        }
    }.getOrElse { failed(it) }

    private fun readDjvu(file: File, name: String): ImportResult {
        val counter = KindleCodecs.djvuPageCount
            ?: return ImportResult.Rejected(Messages.djvuUnavailable, drm = false)
        val pages = try {
            counter(file)
        } catch (error: Exception) {
            return ImportResult.Rejected(error.message ?: "Could not open that DjVu file.", drm = false)
        }
        if (pages <= 0) return ImportResult.Rejected("That DjVu file has no pages.", drm = false)
        return ImportResult.Ok(
            ImportedDocument(
                format = BookFormat.DJVU,
                title = name.substringBeforeLast('.').ifBlank { "DjVu" },
                authors = emptyList(),
                fixedLayout = true,
                mode = ReadMode.PAGES,
                speakableText = "",
                epubBytes = null,
                needsImageOcr = true,
                pageCount = pages,
            ),
        )
    }

    private fun readStreamedText(file: File, name: String): ImportResult {
        val title = name.substringBeforeLast('.').ifBlank { "TXT" }
        if (file.length() > LargeBook.STREAM_BYTES) return readLargePlain(file, title)
        val sections = ChapterSplit.readPlain(file, title)
        val chapters = sections.map { section ->
            EpubChapter(section.title, xhtmlDocument(section.title, paragraphsToHtml(section.text)), section.text)
        }
        val text = boundedSpeakable(chapters)
        return ImportResult.Ok(document(BookFormat.TXT, chapters.firstOrNull()?.title ?: title, emptyList(), text, chapters))
    }

    private fun readLargePlain(file: File, title: String): ImportResult {
        val dir = java.nio.file.Files.createTempDirectory("ebook-txt").toFile()
        val written = ChapterSplit.writePlain(file, dir, title)
        val epub = File(dir, "book.epub")
        EpubPackage.writeSectionDir(epub, title, emptyList(), written.dir, written.count)
        return ImportResult.Ok(
            ImportedDocument(
                format = BookFormat.TXT,
                title = title,
                authors = emptyList(),
                fixedLayout = false,
                mode = ReadMode.REFLOW,
                speakableText = written.firstText,
                epubBytes = null,
                epubSource = epub,
            ),
        )
    }

    private fun readHtml(file: File, name: String): ImportResult {
        val fallback = name.substringBeforeLast('.').ifBlank { "HTML" }
        if (file.length() > LargeBook.STREAM_BYTES) return readLargeHtml(file, fallback)
        val slices = ChapterSplit.readHtml(file, fallback)
        val titled = slices.firstOrNull()?.title?.takeIf { it.isNotBlank() } ?: fallback
        val chapters = slices.flatMap { chaptersFromHtml(it.title, it.html) }
        val text = boundedSpeakable(chapters)
        return ImportResult.Ok(document(BookFormat.HTML, titled, emptyList(), text, chapters))
    }

    private fun readLargeHtml(file: File, title: String): ImportResult {
        val dir = java.nio.file.Files.createTempDirectory("ebook-html").toFile()
        val written = ChapterSplit.writePlain(file, dir, title)
        val epub = File(dir, "book.epub")
        EpubPackage.writeSectionDir(epub, title, emptyList(), written.dir, written.count)
        return ImportResult.Ok(
            ImportedDocument(
                format = BookFormat.HTML,
                title = title,
                authors = emptyList(),
                fixedLayout = false,
                mode = ReadMode.REFLOW,
                speakableText = written.firstText,
                epubBytes = null,
                epubSource = epub,
            ),
        )
    }

    private fun readMarkdown(file: File, name: String): ImportResult {
        val markdown = decodeText(file.readBytes())
        val title = Regex("(?m)^#{1,6}\\s+(.+)$").find(markdown)?.groupValues?.get(1)?.trim()
            ?: name.substringBeforeLast('.')
        val (html, _) = markdownToHtml(markdown)
        val chapters = chaptersFromHtml(title, html)
        val text = chapters.joinToString("\n\n") { it.text }.trim()
        return ImportResult.Ok(document(BookFormat.MARKDOWN, title, emptyList(), text, chapters))
    }

    private fun readTextLike(file: File, name: String, format: BookFormat, extract: (ByteArray) -> String): ImportResult {
        val text = extract(file.readBytes()).trim()
        val title = name.substringBeforeLast('.').ifBlank { format.name }
        val chapters = chaptersFromPlain(title, text)
        return ImportResult.Ok(document(format, title, emptyList(), text, chapters))
    }

    private fun readImage(file: File, name: String, head: ByteArray): ImportResult {
        val bytes = file.readBytes()
        val ext = when {
            isPng(head) -> "png"
            isWebp(head) -> "webp"
            else -> "jpg"
        }
        val href = "images/page-1.$ext"
        val title = name.substringBeforeLast('.').ifBlank { "Scanned page" }
        val chapter = EpubChapter(
            title,
            xhtmlDocument(title, """<p><img src="$href" alt="${xmlEscape(title)}"/></p>"""),
            "",
            listOf(EpubBinary(href, mediaTypeFor(ext), bytes)),
        )
        return ImportResult.Ok(
            document(
                BookFormat.SCANNED_IMAGES,
                title,
                emptyList(),
                "",
                listOf(chapter),
                fixedLayout = true,
                mode = ReadMode.PAGES,
                needsImageOcr = true,
            ),
        )
    }

    private fun mediaTypeFor(ext: String) = when (ext) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> "image/jpeg"
    }

    private fun failed(error: Throwable) =
        ImportResult.Rejected(error.message ?: Messages.unknown, drm = false)

    private fun sample(file: File, max: Int): ByteArray = file.inputStream().use { input ->
        val buf = ByteArray(max)
        val n = input.read(buf)
        if (n <= 0) ByteArray(0) else buf.copyOf(n)
    }

    private fun isZipImage(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("jpg", "jpeg", "png", "gif", "webp")
    }

    private fun isMobi(head: ByteArray, file: File): Boolean {
        if (head.size < 68 && file.length() >= 68) {
            val more = sample(file, 80)
            return palmIds(more)
        }
        return palmIds(head)
    }

    private fun palmIds(bytes: ByteArray): Boolean {
        if (bytes.size < 68) return false
        val type = String(bytes, 60, 4, Charsets.US_ASCII)
        val creator = String(bytes, 64, 4, Charsets.US_ASCII)
        return (type == "BOOK" && creator == "MOBI") || (type == "TEXt" && creator == "REAd")
    }

    private fun isDjvu(head: ByteArray): Boolean {
        if (head.size < 16) return false
        if (!head.startsWith("AT&TFORM".toByteArray())) return false
        val kind = String(head, 12, 4, Charsets.US_ASCII)
        return kind in setOf("DJVU", "DJVM", "DJVI", "THUM")
    }

    private fun isRar(head: ByteArray): Boolean {
        val rar4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
        val rar5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
        return head.startsWith(rar4) || head.startsWith(rar5)
    }

    private fun isOle(head: ByteArray): Boolean {
        val magic = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
        return head.startsWith(magic)
    }

    private fun containsUtf16(bytes: ByteArray, word: String): Boolean {
        val encoded = word.flatMap { listOf(it.code.toByte(), 0) }.toByteArray()
        if (encoded.isEmpty() || bytes.size < encoded.size) return false
        outer@ for (i in 0..bytes.size - encoded.size) {
            for (j in encoded.indices) if (bytes[i + j] != encoded[j]) continue@outer
            return true
        }
        return false
    }

    private fun isPng(head: ByteArray) = head.size >= 8 &&
        head[0] == 0x89.toByte() && head[1] == 0x50.toByte() && head[2] == 0x4E.toByte() && head[3] == 0x47.toByte()

    private fun isJpeg(head: ByteArray) = head.size >= 3 &&
        head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte()

    private fun isWebp(head: ByteArray): Boolean {
        if (head.size < 12) return false
        return String(head, 0, 4, Charsets.US_ASCII) == "RIFF" && String(head, 8, 4, Charsets.US_ASCII) == "WEBP"
    }

    private fun looksLikeHtml(text: String): Boolean {
        val t = text.trimStart().lowercase()
        return t.startsWith("<!doctype html") || t.startsWith("<html") || t.startsWith("<head") || t.startsWith("<body")
    }

    private fun textLooksPlain(text: String): Boolean {
        if (text.isBlank()) return false
        val sample = text.take(4000)
        val printable = sample.count { it == '\n' || it == '\r' || it == '\t' || it.code in 32..126 || it.code > 160 }
        return printable.toFloat() / sample.length > 0.9f
    }

    internal fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return bytes.copyOfRange(3, bytes.size).toString(Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        return TextCharsets.decode(bytes)
    }

    private fun boundedSpeakable(chapters: List<EpubChapter>): String {
        var total = 0
        for (chapter in chapters) {
            total += chapter.text.length
            if (total > LargeBook.STREAM_BYTES) {
                return chapters.firstOrNull()?.text?.take(ChapterSplit.MAX_CHARS).orEmpty()
            }
        }
        return chapters.joinToString("\n\n") { it.text }.trim()
    }

    private fun stripFb2Binaries(bytes: ByteArray): ByteArray {
        val text = bytes.toString(Charsets.ISO_8859_1)
        if (!text.contains("<binary", ignoreCase = true)) return bytes
        val stripped = Regex("(?is)<binary\\b[^>]*>.*?</binary>").replace(text, "")
        return stripped.toByteArray(Charsets.ISO_8859_1)
    }
}

internal object LargeBook {
    const val STREAM_BYTES = 2L * 1024L * 1024L
}

/**
 * Walks RAR headers only far enough to see a password flag.
 * File bytes are not decompressed and no password is tried.
 *
 * RAR 5 header type 4 and file extra record type 0x01 are the published encryption markers
 * (RARLAB technote, RAR 5.0). RAR 4 file-header flag 0x0004 is the published password bit.
 */
internal object RarProbe {
    enum class Status { PASSWORD, CLEAR, NOT_RAR }

    fun scan(bytes: ByteArray): Status {
        val rar5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
        val rar4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
        return when {
            bytes.startsWith(rar5) -> scan5(bytes, rar5.size)
            bytes.startsWith(rar4) -> scan4(bytes, rar4.size)
            else -> Status.NOT_RAR
        }
    }

    private fun scan5(bytes: ByteArray, start: Int): Status {
        var p = start
        var guard = 0
        while (p + 5 < bytes.size && guard++ < 10_000) {
            p += 4
            val (headerSize, afterSize) = vint(bytes, p)
            if (headerSize < 0 || afterSize > bytes.size) return Status.CLEAR
            val headerStart = afterSize
            val headerEnd = headerStart + headerSize.toInt()
            if (headerEnd > bytes.size || headerEnd < headerStart) return Status.CLEAR
            var q = headerStart
            val (type, q1) = vint(bytes, q)
            val (flags, q2) = vint(bytes, q1)
            var q3 = q2
            var extraSize = 0L
            var dataSize = 0L
            if (flags and 0x1L != 0L) {
                val (extra, next) = vint(bytes, q3)
                extraSize = extra
                q3 = next
            }
            if (flags and 0x2L != 0L) {
                val (data, next) = vint(bytes, q3)
                dataSize = data
                q3 = next
            }
            if (type == 4L) return Status.PASSWORD
            if (type == 2L && extraSize > 0 && extraSize <= headerSize) {
                val extraStart = headerEnd - extraSize.toInt()
                if (extraStart >= headerStart && extraHasType(bytes, extraStart, headerEnd, 1L)) return Status.PASSWORD
            }
            val next = headerEnd + dataSize.toInt()
            if (next <= p) return Status.CLEAR
            p = next
            if (type == 5L) return Status.CLEAR
        }
        return Status.CLEAR
    }

    private fun extraHasType(bytes: ByteArray, start: Int, end: Int, wanted: Long): Boolean {
        var p = start
        while (p < end) {
            val (size, after) = vint(bytes, p)
            if (size < 0 || after > end) return false
            val (type, typeAt) = vint(bytes, after)
            if (type == wanted) return true
            val next = after + size.toInt()
            if (next <= p || next > end) return false
            p = next
            if (typeAt > end) return false
        }
        return false
    }

    private fun scan4(bytes: ByteArray, start: Int): Status {
        var p = start
        var guard = 0
        while (p + 7 <= bytes.size && guard++ < 10_000) {
            val type = bytes[p + 2].toInt() and 0xFF
            val flags = (bytes[p + 3].toInt() and 0xFF) or ((bytes[p + 4].toInt() and 0xFF) shl 8)
            val size = (bytes[p + 5].toInt() and 0xFF) or ((bytes[p + 6].toInt() and 0xFF) shl 8)
            if (size < 7) return Status.CLEAR
            if (type == 0x74 && flags and 0x0004 != 0) return Status.PASSWORD
            var data = 0
            if (type == 0x74 && p + 11 <= bytes.size) {
                data = (bytes[p + 7].toInt() and 0xFF) or
                    ((bytes[p + 8].toInt() and 0xFF) shl 8) or
                    ((bytes[p + 9].toInt() and 0xFF) shl 16) or
                    ((bytes[p + 10].toInt() and 0xFF) shl 24)
            }
            val next = p + size + data.coerceAtLeast(0)
            if (next <= p || next > bytes.size) return Status.CLEAR
            p = next
        }
        return Status.CLEAR
    }

    private fun vint(bytes: ByteArray, start: Int): Pair<Long, Int> {
        var value = 0L
        var shift = 0
        var p = start
        while (p < bytes.size && shift <= 63) {
            val b = bytes[p].toInt() and 0xFF
            value = value or ((b and 0x7F).toLong() shl shift)
            p++
            if (b and 0x80 == 0) return value to p
            shift += 7
        }
        return -1L to p
    }
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
    if (size < prefix.size) return false
    for (i in prefix.indices) if (this[i] != prefix[i]) return false
    return true
}
