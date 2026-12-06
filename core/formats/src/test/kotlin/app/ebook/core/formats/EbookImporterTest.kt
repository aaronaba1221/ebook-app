// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class EbookImporterTest {
    @TempDir
    lateinit var temp: Path

    @Test fun pickerAcceptsWildcardAndOctetStreamAndDoesNotHideTypes() {
        val one = ImportPickerSpec.fields(allowMultiple = false)
        val many = ImportPickerSpec.fields(allowMultiple = true)
        assertEquals("android.intent.action.OPEN_DOCUMENT", one.action)
        assertEquals("*/*", one.type)
        assertTrue(one.mimeTypes.contains("*/*"))
        assertTrue(one.mimeTypes.contains("application/octet-stream"))
        assertTrue(one.mimeTypes.contains("application/epub+zip"))
        assertTrue(one.mimeTypes.contains("application/pdf"))
        assertTrue(one.mimeTypes.contains("application/x-mobipocket-ebook"))
        assertTrue(one.mimeTypes.contains("application/x-fictionbook+xml") || one.mimeTypes.contains("application/x-fictionbook"))
        assertFalse(one.allowMultiple)
        assertTrue(many.allowMultiple)
        assertTrue(one.extensions.containsAll(listOf("epub", "mobi", "azw3", "fb2", "cbr", "djvu", "docx", "rtf", "md")))
        assertEquals(ImportPickerSpec.CATEGORY_OPENABLE, one.categories.single())
    }

    @Test fun safPolicyKeepsTheCopyWhenPersistThrowsAndReleasesRejectedGrants() {
        assertTrue(SafImportPolicy.keepLocalCopy(SecurityException("no persist")))
        assertTrue(SafImportPolicy.keepLocalCopy(null))
        assertFalse(SafImportPolicy.releaseGrant(persisted = false, addedToLibrary = false))
        assertTrue(SafImportPolicy.releaseGrant(persisted = true, addedToLibrary = false))
        assertFalse(SafImportPolicy.releaseGrant(persisted = true, addedToLibrary = true))
    }

    @Test fun extensionIsNotTrustedOverMagicBytes() {
        val pdf = file("book.epub", "%PDF-1.4\ntrailer << /Root 1 0 R >>\nstartxref\n9\n%%EOF\n".toByteArray())
        val result = EbookImporter.read(pdf, "book.epub") as ImportResult.Ok
        assertEquals(BookFormat.PDF, result.document.format)
        assertTrue(result.document.needsPlatformPdf)

        val textNamedPdf = file("notes.pdf", "Just a paragraph.\n".toByteArray())
        val text = EbookImporter.read(textNamedPdf, "notes.pdf") as ImportResult.Ok
        assertEquals(BookFormat.TXT, text.document.format)
        assertTrue(text.document.speakableText.contains("Just a paragraph"))
    }

    @Test fun epubTextIsReadableAndFixedLayoutIsRecorded() {
        val bytes = epubWithChapter("Hello from the spine.", fixedLayout = true)
        val result = EbookImporter.read(file("story.epub", bytes), "story.epub") as ImportResult.Ok
        assertEquals(BookFormat.EPUB, result.document.format)
        assertEquals("Sample", result.document.title)
        assertEquals(listOf("Ada"), result.document.authors)
        assertTrue(result.document.fixedLayout)
        assertTrue(result.document.speakableText.contains("Hello from the spine."))
        val parsed = EpubPackage.read(result.document.epubSource!!)
        assertEquals("Hello from the spine.", parsed.chapters.single().text)
    }

    @Test fun adeptAndLcpAreRefusedWithoutReturningTheBody() {
        val adept = epubWithChapter(
            "DRM_SECRET_SENTINEL",
            encryptionXml = """
                <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <EncryptedData xmlns="http://www.w3.org/2001/04/xmlenc#">
                    <EncryptionMethod Algorithm="http://www.adobe.com/adept"/>
                    <CipherData><CipherReference URI="OEBPS/chap-1.xhtml"/></CipherData>
                  </EncryptedData>
                </encryption>
            """.trimIndent(),
        )
        val refused = EbookImporter.read(file("locked.epub", adept), "locked.epub") as ImportResult.Rejected
        assertTrue(refused.drm)
        assertTrue(refused.message.contains("Adobe ADEPT"))
        assertFalse(refused.message.contains("DRM_SECRET_SENTINEL"))

        val lcp = epubWithChapter(
            "DRM_SECRET_SENTINEL",
            encryptionXml = """<encryption><EncryptedData Algorithm="http://readium.org/2014/01/lcp"/></encryption>""",
        )
        val lcpResult = EbookImporter.read(file("lcp.epub", lcp), "lcp.epub") as ImportResult.Rejected
        assertTrue(lcpResult.drm)
        assertTrue(lcpResult.message.contains("Readium LCP"))
        assertFalse(lcpResult.message.contains("DRM_SECRET_SENTINEL"))
    }

    @Test fun fontObfuscationAloneIsNotBookDrm() {
        val bytes = epubWithChapter(
            "Still readable.",
            encryptionXml = """
                <encryption>
                  <EncryptedData>
                    <EncryptionMethod Algorithm="http://www.idpf.org/2008/embedding"/>
                    <CipherData><CipherReference URI="OEBPS/fonts/book.otf"/></CipherData>
                  </EncryptedData>
                </encryption>
            """.trimIndent(),
        )
        val result = EbookImporter.read(file("fonts.epub", bytes), "fonts.epub") as ImportResult.Ok
        assertTrue(result.document.speakableText.contains("Still readable."))
    }

    @Test fun adobeFontObfuscationOnFontsOnlyOpens() {
        val bytes = epubWithChapter(
            "Readable chapter.",
            encryptionXml = """
                <encryption>
                  <EncryptedData>
                    <EncryptionMethod Algorithm="http://www.adobe.com/pdf/enc#RC"/>
                    <CipherData><CipherReference URI="OEBPS/Fonts/Garamond.otf"/></CipherData>
                  </EncryptedData>
                </encryption>
            """.trimIndent(),
        )
        val result = EbookImporter.read(file("adobe-font.epub", bytes), "adobe-font.epub") as ImportResult.Ok
        assertTrue(result.document.speakableText.contains("Readable chapter."))
    }

    @Test fun encryptedPdfIsRefusedAndAClearPdfWaitsForThePlatformProbe() {
        val locked = file(
            "secret.pdf",
            "%PDF-1.4\ntrailer << /Root 1 0 R /Encrypt 9 0 R >>\nstartxref\n20\n%%EOF\nDRM_SECRET_SENTINEL\n".toByteArray(),
        )
        val refused = EbookImporter.read(locked, "secret.pdf") as ImportResult.Rejected
        assertTrue(refused.drm)
        assertTrue(refused.message.contains("encrypted"))
        assertFalse(refused.message.contains("DRM_SECRET_SENTINEL"))

        val open = file("open.pdf", "%PDF-1.4\ntrailer << /Root 1 0 R >>\nstartxref\n9\n%%EOF\n".toByteArray())
        val ok = EbookImporter.read(open, "open.pdf") as ImportResult.Ok
        assertTrue(ok.document.needsPlatformPdf)
        assertEquals("", ok.document.speakableText)
    }

    @Test fun cbzPagesAreNaturallyOrderedAndComicInfoIsSpeakable() {
        val png = pngBytes()
        val bytes = zipBytes(
            listOf(
                "10.png" to png,
                "2.png" to png,
                "ComicInfo.xml" to "<ComicInfo><Title>Night Market</Title><Summary>A quiet dock.</Summary></ComicInfo>".toByteArray(),
            ),
        )
        val result = EbookImporter.read(file("comic.cbz", bytes), "comic.cbz") as ImportResult.Ok
        assertEquals(BookFormat.CBZ, result.document.format)
        assertEquals("Night Market", result.document.title)
        assertEquals(ReadMode.PAGES, result.document.mode)
        assertTrue(result.document.speakableText.contains("A quiet dock."))
        assertEquals(2, result.document.pageCount)
        assertEquals(listOf("2.png", "10.png"), EbookImporter.comicPageNames(file("comic.cbz", bytes)))
    }

    @Test fun passwordRarIsProtectedAndAClearRarIsNotExtracted() {
        val sig5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
        val locked = file("secret.cbr", sig5 + rar5Block(4) + "DRM_SECRET_SENTINEL".toByteArray())
        val refused = EbookImporter.read(locked, "secret.cbr") as ImportResult.Rejected
        assertTrue(refused.drm)
        assertTrue(refused.message.contains("password-protected"))
        assertFalse(refused.message.contains("DRM_SECRET_SENTINEL"))

        val clear = file("open.cbr", storedRar("page.png", pngBytes()))
        val opened = EbookImporter.read(clear, "open.cbr") as ImportResult.Ok
        assertEquals(BookFormat.CBR, opened.document.format)
        assertFalse(opened.document.speakableText.contains("password"))

        val rar4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
        val header = ByteArray(32)
        header[2] = 0x74
        header[3] = 0x04
        header[5] = 32
        val legacy = EbookImporter.read(file("old.cbr", rar4 + header + "DRM_SECRET_SENTINEL".toByteArray()), "old.cbr") as ImportResult.Rejected
        assertTrue(legacy.drm)
        assertFalse(legacy.message.contains("DRM_SECRET_SENTINEL"))
    }

    @Test fun djvuIsRecognizedAndNotDecoded() {
        val bytes = ByteArray(16)
        "AT&TFORM".toByteArray().copyInto(bytes)
        "DJVU".toByteArray().copyInto(bytes, 12)
        val result = EbookImporter.read(file("scan.djvu", bytes), "scan.djvu") as ImportResult.Rejected
        assertFalse(result.drm)
        assertTrue(result.message.contains("DjVu"))
        assertTrue(result.message.contains("not loaded"))
        val previous = KindleCodecs.djvuPageCount
        KindleCodecs.djvuPageCount = { 3 }
        try {
            val counted = EbookImporter.read(file("pages.djvu", bytes), "pages.djvu") as ImportResult.Ok
            assertEquals(3, counted.document.pageCount)
            assertEquals(ReadMode.PAGES, counted.document.mode)
            assertFalse(File(temp.toFile(), "pages").isDirectory)
        } finally {
            KindleCodecs.djvuPageCount = previous
        }
    }

    @Test fun mobiAzaw3AndDrm() {
        val plain = EbookImporter.read(
            file("hello.mobi", mobiBytes("Harbor", "<p>Hello Kindle.</p>".toByteArray())),
            "hello.bin",
        ) as ImportResult.Ok
        assertEquals(BookFormat.MOBI, plain.document.format)
        assertEquals("Harbor", plain.document.title)
        assertTrue(plain.document.speakableText.contains("Hello Kindle."))

        val compressed = "Hello Kindle.".toByteArray()
        val packed = EbookImporter.read(
            file("packed.mobi", mobiBytes("Harbor", compressed, compression = 2, textLength = compressed.size)),
            "packed.mobi",
        ) as ImportResult.Ok
        assertTrue(packed.document.speakableText.contains("Hello Kindle."))

        val azw3 = EbookImporter.read(
            file("book.azw3", mobiBytes("KF8 Title", "<p>KF8 chapter</p>".toByteArray(), mobiType = 248)),
            "notes.bin",
        ) as ImportResult.Ok
        assertEquals(BookFormat.AZW3, azw3.document.format)
        assertTrue(azw3.document.speakableText.contains("KF8 chapter"))

        val previous = KindleCodecs.huff
        try {
            KindleCodecs.huff = { NativeBook.Text("Restored", listOf("Ada"), "<p>From libmobi.</p>") }
            val kf8 = EbookImporter.read(
                file("kf8.azw3", mobiBytes("KF8 Title", "GARBLED STREAM".toByteArray(), mobiType = 248)),
                "kf8.azw3",
            ) as ImportResult.Ok
            assertTrue(kf8.document.speakableText.contains("From libmobi."))
            assertFalse(kf8.document.speakableText.contains("GARBLED"))
        } finally {
            KindleCodecs.huff = previous
        }

        val withImage = EbookImporter.read(
            file(
                "pictured.mobi",
                mobiBytes(
                    "Harbor",
                    "<p>Hello Kindle.</p><img recindex=\"00001\"/>".toByteArray(),
                    extraRecords = listOf(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())),
                ),
            ),
            "pictured.mobi",
        ) as ImportResult.Ok
        assertTrue(withImage.document.speakableText.contains("Hello Kindle."))
        val pictured = EpubPackage.read(file("pictured-out.epub", withImage.document.epubBytes!!))
        assertTrue(pictured.chapters.single().xhtml.contains("images/image-1.jpg"))
        val images = listOf(EpubBinary("images/image-1.jpg", "image/jpeg", byteArrayOf(1)))
        val long = MobiConvert.boundedKindleChapters("Long", "<p>body</p>", "word ".repeat(40_000), images)
        assertTrue(long.size > 1)
        assertTrue(long.all { it.images.single().href == "images/image-1.jpg" })
        assertTrue(long.all { it.xhtml.contains("images/image-1.jpg") })

        val locked = EbookImporter.read(
            file("locked.mobi", mobiBytes("Secret", "DRM_SECRET_SENTINEL".toByteArray(), encryption = 2)),
            "locked.azw",
        ) as ImportResult.Rejected
        assertTrue(locked.drm)
        assertTrue(locked.message.contains("Kindle DRM"))
        assertFalse(locked.message.contains("DRM_SECRET_SENTINEL"))

        val huff = EbookImporter.read(
            file("huff.azw3", mobiBytes("Open", "DRM_SECRET_SENTINEL".toByteArray(), compression = 17480)),
            "huff.azw3",
        ) as ImportResult.Rejected
        assertFalse(huff.drm)
        assertTrue(huff.message.contains("HUFF/CDIC"))
        assertFalse(huff.message.contains("DRM_SECRET_SENTINEL"))
    }

    @Test fun palmdocDecoderCopiesLiteralsAndBackreferences() {
        val compressed = byteArrayOf(
            'a'.code.toByte(),
            'b'.code.toByte(),
            'c'.code.toByte(),
            0x80.toByte(),
            0x18.toByte(),
            0xC0.toByte(),
        )
        assertEquals("abcabc @", String(MobiConvert.decompressPalmDoc(compressed), Charsets.ISO_8859_1))
    }

    @Test fun fb2DocxRtfHtmlMarkdownAndTxtBecomeEpub() {
        val fb2 = """
            <?xml version="1.0" encoding="utf-8"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
              <description><title-info>
                <author><first-name>Ada</first-name><last-name>Lovelace</last-name></author>
                <book-title>Notes</book-title>
              </title-info></description>
              <body><section><title><p>Chapter</p></title><p>Hello fiction.</p></section></body>
            </FictionBook>
        """.trimIndent()
        val fb2Result = EbookImporter.read(file("notes.fb2", fb2.toByteArray()), "notes.bin") as ImportResult.Ok
        assertEquals(BookFormat.FB2, fb2Result.document.format)
        assertEquals("Notes", fb2Result.document.title)
        assertEquals(listOf("Ada Lovelace"), fb2Result.document.authors)
        assertTrue(fb2Result.document.speakableText.contains("Hello fiction."))

        val docXml = """
            <document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body><w:p><w:r><w:t>Hello office.</w:t></w:r></w:p></w:body>
            </document>
        """.trimIndent()
        val core = """<core xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Memo</dc:title><dc:creator>Grace</dc:creator></core>"""
        val docx = zipBytes(
            listOf(
                "[Content_Types].xml" to "<Types/>".toByteArray(),
                "word/document.xml" to docXml.toByteArray(),
                "docProps/core.xml" to core.toByteArray(),
            ),
        )
        val docxResult = EbookImporter.read(file("memo.docx", docx), "memo.docx") as ImportResult.Ok
        assertEquals(BookFormat.DOCX, docxResult.document.format)
        assertEquals("Memo", docxResult.document.title)
        assertEquals(listOf("Grace"), docxResult.document.authors)
        assertTrue(docxResult.document.speakableText.contains("Hello office."))

        val encrypted = zipBytes(
            listOf(
                "EncryptionInfo" to "DRM_SECRET_SENTINEL".toByteArray(),
                "word/document.xml" to docXml.toByteArray(),
            ),
        )
        val lockedDoc = EbookImporter.read(file("locked.docx", encrypted), "locked.docx") as ImportResult.Rejected
        assertTrue(lockedDoc.drm)
        assertFalse(lockedDoc.message.contains("DRM_SECRET_SENTINEL"))

        val rtf = EbookImporter.read(
            file("note.rtf", "{\\rtf1\\ansi Hello \\u8212? world.\\par Second.}".toByteArray()),
            "note.rtf",
        ) as ImportResult.Ok
        assertEquals(BookFormat.RTF, rtf.document.format)
        assertTrue(rtf.document.speakableText.contains("Hello "))
        assertTrue(rtf.document.speakableText.contains("\u2014"))
        assertTrue(rtf.document.speakableText.contains("Second."))
        assertFalse(rtf.document.speakableText.contains("?"))

        val html = EbookImporter.read(
            file(
                "page.html",
                "<html><head><script>DRM_SECRET_SENTINEL</script></head><body><p>Hello page.</p></body></html>".toByteArray(),
            ),
            "page.html",
        ) as ImportResult.Ok
        assertEquals(BookFormat.HTML, html.document.format)
        assertTrue(html.document.speakableText.contains("Hello page."))
        assertFalse(html.document.speakableText.contains("DRM_SECRET_SENTINEL"))

        val markdown = EbookImporter.read(
            file("notes.bin", "# Notes\n\nA paragraph with **bold** and a [link](https://example.com).\n\n- one\n- two\n".toByteArray()),
            "notes.bin",
        ) as ImportResult.Ok
        assertEquals(BookFormat.MARKDOWN, markdown.document.format)
        assertTrue(markdown.document.speakableText.contains("Notes"))
        assertTrue(markdown.document.speakableText.contains("bold"))
        assertFalse(markdown.document.speakableText.contains("**"))
        assertFalse(markdown.document.speakableText.contains("example.com"))
        assertTrue(markdown.document.speakableText.contains("one"))

        val txt = EbookImporter.read(file("plain.txt", "Line one.\n\nLine two.".toByteArray()), "plain.txt") as ImportResult.Ok
        assertEquals(BookFormat.TXT, txt.document.format)
        assertTrue(txt.document.speakableText.contains("Line one."))
        assertTrue(txt.document.epubBytes!!.isNotEmpty())
    }

    @Test fun scannedImageIsAPageThatNeedsOcr() {
        val result = EbookImporter.read(file("scan.png", pngBytes()), "scan.png") as ImportResult.Ok
        assertEquals(BookFormat.SCANNED_IMAGES, result.document.format)
        assertEquals(ReadMode.PAGES, result.document.mode)
        assertTrue(result.document.needsImageOcr)
        assertEquals("", result.document.speakableText)
    }

    @Test fun libraryRoundTripKeepsTheSafUriAndTheChapter(@TempDir libraryRoot: Path) {
        val imported = EbookImporter.read(file("story.epub", epubWithChapter("Shelf text.")), "story.epub") as ImportResult.Ok
        val library = ReadingLibrary(libraryRoot.toFile())
        val book = library.add("content://books/story", imported.document, "id-1", 42L)
        assertEquals("content://books/story", book.sourceUri)
        assertEquals(listOf("id-1"), library.books().map { it.id })
        val loaded = library.load(book)!!
        assertTrue(loaded.speakableText.contains("Shelf text."))
        assertTrue(loaded.chapters.single().html.contains("Shelf text."))
        val again = library.add("content://books/story", imported.document, "id-2", 43L)
        assertEquals(listOf("id-2"), library.books().map { it.id })
        assertEquals("id-2", again.id)
    }

    @Test fun corruptLibraryIndexSkipsBadEntries(@TempDir libraryRoot: Path) {
        val root = libraryRoot.toFile()
        File(root, "library.json").writeText("{ not json")
        val library = ReadingLibrary(root)
        assertEquals(emptyList<String>(), library.books().map { it.id })
        val imported = EbookImporter.read(file("story.epub", epubWithChapter("Kept.")), "story.epub") as ImportResult.Ok
        library.add("content://books/kept", imported.document, "kept", 1L)
        val raw = File(root, "library.json").readText().trim()
        File(root, "library.json").writeText(raw.removeSuffix("]") + ", \"not-a-book\"]")
        assertEquals(listOf("kept"), library.books().map { it.id })
    }

    @Test fun htmlInlinerEmbedsLocalImagesAndRefusesToLeaveTheBook(@TempDir dir: Path) {
        val root = dir.toFile()
        val images = File(root, "images").apply { mkdirs() }
        File(images, "cover.png").writeBytes(pngBytes())
        File(root, "style.css").writeText("p { color: black; }")
        val html = """<html><head><link rel="stylesheet" href="style.css"/></head><body><img src="images/cover.png"/><img src="../secret.png"/></body></html>"""
        val inlined = HtmlInliner.inline(html, root, root)
        assertTrue(inlined.contains("data:image/png;base64,"))
        assertTrue(inlined.contains("color: black"))
        assertFalse(inlined.contains("../secret.png"))
        assertFalse(inlined.contains("&lt;"))
    }

    @Test fun htmlInlinerResolvesImagesAboveTheChapterFromThePublicationRoot(@TempDir dir: Path) {
        val root = dir.toFile()
        val chapter = File(root, "OEBPS").apply { mkdirs() }
        val images = File(root, "Images").apply { mkdirs() }
        val styles = File(root, "Styles").apply { mkdirs() }
        File(images, "cover.png").writeBytes(pngBytes())
        File(styles, "book.css").writeText("p { color: #112233; }")
        val html = """<html><head><link rel="stylesheet" href="../Styles/book.css"/></head><body><img src="../Images/cover.png"/></body></html>"""
        val inlined = HtmlInliner.inline(html, chapter, root)
        assertTrue(inlined.contains("data:image/png;base64,"))
        assertTrue(inlined.contains("#112233"))
        assertFalse(inlined.contains("&lt;"))
    }

    @Test fun emulatorCorpusImportsOnTheJvm() {
        val dir = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "emulator-corpus/books") }
            .firstOrNull { it.isDirectory }
            ?: error("emulator-corpus/books not found from ${File("").absolutePath}")
        val expect = mapOf(
            "alice-epub2.epub" to BookFormat.EPUB,
            "alice-epub3.epub" to BookFormat.EPUB,
            "alice-html.html" to BookFormat.HTML,
            "alice-txt.txt" to BookFormat.TXT,
            "alice-md.md" to BookFormat.MARKDOWN,
            "alice-rtf.rtf" to BookFormat.RTF,
            "alice-fb2.fb2" to BookFormat.FB2,
            "alice-docx.docx" to BookFormat.DOCX,
            "alice-xps.xps" to BookFormat.XPS,
            "alice-text.pdf" to BookFormat.PDF,
            "alice-scan-text.pdf" to BookFormat.PDF,
            "alice-image-only.pdf" to BookFormat.PDF,
            "alice-scan.jpg" to BookFormat.SCANNED_IMAGES,
            "alice-cbz.cbz" to BookFormat.CBZ,
            "alice-cbr.cbr" to BookFormat.CBR,
            "alice-mobi.mobi" to BookFormat.MOBI,
            "alice-azw3.azw3" to BookFormat.MOBI,
        )
        for ((name, format) in expect) {
            val result = try {
                EbookImporter.read(File(dir, name), name)
            } catch (error: Throwable) {
                throw AssertionError(name, error)
            }
            assertTrue(result is ImportResult.Ok, "$name -> $result")
            val document = (result as ImportResult.Ok).document
            assertEquals(format, document.format, name)
            if (format == BookFormat.EPUB || format == BookFormat.TXT || format == BookFormat.FB2 || format == BookFormat.MOBI) {
                assertTrue(document.speakableText.contains("Alice"), name)
            }
        }
    }

    private fun file(name: String, bytes: ByteArray): File = File(temp.toFile(), name).apply { writeBytes(bytes) }
}
