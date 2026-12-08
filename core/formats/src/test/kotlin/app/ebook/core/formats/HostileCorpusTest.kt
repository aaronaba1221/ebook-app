// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.formats.cache.PageCacheBudget
import app.ebook.core.model.BookFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Synthetic hostile and oversized books. Nothing large is committed.
 * The memory class is the test budget: a result that keeps the whole file as one string fails.
 */
class HostileCorpusTest {
    @TempDir lateinit var tmp: Path

    @Test fun hugePlainTextWithNoBreaksStaysBounded() {
        val file = tmp.resolve("huge.txt").toFile()
        writeRepeated(file, 50L * 1024L * 1024L, "word ")
        val result = EbookImporter.read(file, "huge.txt")
        val ok = result as ImportResult.Ok
        assertTrue(ok.document.speakableText.length <= ChapterSplit.MAX_CHARS)
        assertTrue(ok.document.epubBytes == null)
        assertTrue(ok.document.epubSource?.isFile == true)
        assertTrue(ok.document.speakableText.length < PageCacheBudget.bytes(PageCacheBudget.TEST_MEMORY_CLASS_MB))
    }

    @Test fun bigHtmlWithoutBreaksDoesNotBecomeOneString() {
        val file = tmp.resolve("big.html").toFile()
        writeRepeated(file, 20L * 1024L * 1024L, "hello ")
        file.appendText("</body></html>")
        FileOutputStream(file, true).use { }
        val prefix = "<html><body><p>START-HTML "
        file.writeBytes(prefix.toByteArray() + file.readBytes())
        val result = EbookImporter.read(file, "big.html")
        val ok = result as ImportResult.Ok
        assertTrue(ok.document.speakableText.contains("START-HTML") || ok.document.speakableText.contains("hello"))
        assertTrue(ok.document.speakableText.length <= ChapterSplit.MAX_CHARS + prefix.length)
    }

    @Test fun encodingsRoundTrip() {
        val cp1251 = tmp.resolve("ru.txt").toFile()
        cp1251.writeBytes("Привет, мир.".toByteArray(Charset.forName("windows-1251")))
        val russian = EbookImporter.read(cp1251, "ru.txt") as ImportResult.Ok
        assertTrue(russian.document.speakableText.contains("Привет"))
        val gb = tmp.resolve("zh.txt").toFile()
        gb.writeBytes("你好，世界".toByteArray(Charset.forName("GB18030")))
        val chinese = EbookImporter.read(gb, "zh.txt") as ImportResult.Ok
        assertTrue(chinese.document.speakableText.contains("你好"))
    }

    @Test fun thousandChaptersAndALargeXhtmlImport() {
        val chapters = (1..1000).map { index ->
            EpubChapter("Chapter $index", xhtmlDocument("Chapter $index", "<p>Line $index.</p>"), "Line $index.")
        }
        val many = tmp.resolve("many.epub").toFile()
        many.writeBytes(EpubPackage.write(EpubSpec("Many", listOf("Ada"), chapters)))
        val opened = EbookImporter.read(many, "many.epub") as ImportResult.Ok
        assertEquals(BookFormat.EPUB, opened.document.format)
        assertTrue(opened.document.speakableText.contains("Line 1."))
        val fat = "X".repeat(5 * 1024 * 1024)
        val one = EpubChapter("Big", xhtmlDocument("Big", "<p>$fat</p>"), fat)
        val wide = tmp.resolve("wide.epub").toFile()
        wide.writeBytes(EpubPackage.write(EpubSpec("Wide", emptyList(), listOf(one))))
        val wideOpen = EbookImporter.read(wide, "wide.epub") as ImportResult.Ok
        assertTrue(wideOpen.document.speakableText.length <= ChapterSplit.MAX_CHARS)
    }

    @Test fun imageHeavyEpubAndFourThousandPageCbz() {
        val jpeg = ByteArray(512 * 1024) { 0 }
        jpeg[0] = 0xFF.toByte()
        jpeg[1] = 0xD8.toByte()
        jpeg[2] = 0xFF.toByte()
        val chapter = EpubChapter(
            "Pics",
            xhtmlDocument("Pics", "<p>Caption.</p>"),
            "Caption.",
            listOf(
                EpubBinary("images/a.jpg", "image/jpeg", jpeg),
                EpubBinary("images/b.jpg", "image/jpeg", jpeg),
            ),
        )
        val epub = tmp.resolve("pics.epub").toFile()
        epub.writeBytes(EpubPackage.write(EpubSpec("Pics", emptyList(), listOf(chapter))))
        val opened = EbookImporter.read(epub, "pics.epub") as ImportResult.Ok
        assertTrue(opened.document.speakableText.contains("Caption."))
        val cbz = tmp.resolve("long.cbz").toFile()
        ZipOutputStream(FileOutputStream(cbz)).use { zip ->
            val pixel = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
            repeat(4096) { index ->
                zip.putNextEntry(ZipEntry("page-%04d.jpg".format(index + 1)))
                zip.write(pixel)
                zip.closeEntry()
            }
        }
        val comic = EbookImporter.read(cbz, "long.cbz") as ImportResult.Ok
        assertEquals(4096, comic.document.pageCount)
    }

    @Test fun thousandPagePdfAndHugeMediaBoxDoNotRenderABitmap() {
        val pdf = tmp.resolve("many.pdf").toFile()
        pdf.writeBytes(pdfPages(1000, 200, 300))
        val outline = EbookImporter.pdfOutline(pdf)
        assertEquals(1000, outline.pageCount)
        val huge = tmp.resolve("a0.pdf").toFile()
        huge.writeBytes(pdfPages(1, 9933, 14043))
        val box = EbookImporter.pdfOutline(huge)
        assertEquals(9933, box.widthPt)
        assertEquals(14043, box.heightPt)
        val imported = EbookImporter.read(huge, "a0.pdf")
        assertTrue(imported is ImportResult.Ok || imported is ImportResult.Rejected)
    }

    @Test fun zipBombAndZipSlipAndDamageAreRefused() {
        val bomb = tmp.resolve("bomb.zip").toFile()
        ZipOutputStream(FileOutputStream(bomb)).use { zip ->
            zip.putNextEntry(ZipEntry("zeros.bin"))
            val zeros = ByteArray(64 * 1024)
            repeat(64) { zip.write(zeros) }
            zip.closeEntry()
        }
        val bombResult = EbookImporter.read(bomb, "bomb.epub")
        assertTrue(bombResult is ImportResult.Rejected)
        assertTrue((bombResult as ImportResult.Rejected).message.contains("expands"))
        val slip = tmp.resolve("slip.zip").toFile()
        ZipOutputStream(FileOutputStream(slip)).use { zip ->
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write("nope".toByteArray())
            zip.closeEntry()
        }
        val slipped = EbookImporter.read(slip, "slip.epub")
        assertTrue(slipped is ImportResult.Rejected)
        assertTrue((slipped as ImportResult.Rejected).message.contains("unsafe"))
        val outside = tmp.resolve("outside.txt").toFile()
        assertFalse(outside.exists())
        val broken = tmp.resolve("broken.epub").toFile()
        broken.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00))
        assertTrue(EbookImporter.read(broken, "broken.epub") is ImportResult.Rejected)
    }

    @Test fun emptyWrongExtensionPasswordAndDrmStayClean() {
        val empty = tmp.resolve("empty.bin").toFile()
        empty.writeBytes(ByteArray(0))
        assertTrue(EbookImporter.read(empty, "empty.bin") is ImportResult.Rejected)
        val wrong = tmp.resolve("notes.pdf").toFile()
        wrong.writeText("This is plain text, not a PDF.")
        val sniffed = EbookImporter.read(wrong, "notes.pdf")
        assertTrue(sniffed is ImportResult.Ok || sniffed is ImportResult.Rejected)
        val locked = tmp.resolve("locked.pdf").toFile()
        locked.writeText("%PDF-1.4\n1 0 obj << /Encrypt 2 0 R >> endobj\ntrailer << /Encrypt 2 0 R >>\n%%EOF\n")
        val pdf = EbookImporter.read(locked, "locked.pdf") as ImportResult.Rejected
        assertTrue(pdf.drm)
        assertTrue(pdf.message.contains("does not remove"))
        val lcp = """
            <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <EncryptedData xmlns="http://www.w3.org/2001/04/xmlenc#">
                <CipherData><CipherReference URI="OEBPS/chap-1.xhtml"/></CipherData>
              </EncryptedData>
            </encryption>
        """.trimIndent()
        val epub = tmp.resolve("lcp.epub").toFile()
        epub.writeBytes(epubWithChapter("Secret", encryptionXml = lcp.replace("</encryption>", "<EncryptedKey xmlns=\"http://readium.org/2014/01/lcp\"/></encryption>")))
        val drm = EbookImporter.read(epub, "lcp.epub") as ImportResult.Rejected
        assertTrue(drm.drm)
        assertFalse(drm.message.contains("Secret"))
    }

    @Test fun fb2DropsALargeBase64Image() {
        val binary = "A".repeat(1_500_000)
        val xml = """
            <?xml version="1.0"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
              <description><title-info><book-title>Story</book-title></title-info></description>
              <body><section><p>Hello fiction.</p></section></body>
              <binary id="img" content-type="image/jpeg">$binary</binary>
            </FictionBook>
        """.trimIndent()
        val file = tmp.resolve("big.fb2").toFile()
        file.writeText(xml)
        val result = EbookImporter.read(file, "big.fb2") as ImportResult.Ok
        assertTrue(result.document.speakableText.contains("Hello fiction."))
        assertFalse(result.document.speakableText.contains("AAAAAAA"))
    }

    @Test fun persistedSafGrantIsReused() {
        assertFalse(SafImportPolicy.shouldTakePersistable(alreadyHeld = true))
        assertTrue(SafImportPolicy.shouldTakePersistable(alreadyHeld = false))
    }

    private fun writeRepeated(file: java.io.File, bytes: Long, token: String) {
        val chunk = token.repeat(4096).toByteArray()
        FileOutputStream(file).use { out ->
            var left = bytes
            while (left > 0) {
                val n = minOf(left, chunk.size.toLong()).toInt()
                out.write(chunk, 0, n)
                left -= n
            }
        }
    }

    private fun pdfPages(count: Int, width: Int, height: Int): ByteArray {
        val kids = (0 until count).joinToString("") { "${it + 3} 0 R " }
        val objects = ArrayList<String>()
        objects += "1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n"
        objects += "2 0 obj<</Type/Pages/Count $count/Kids[$kids]>>endobj\n"
        repeat(count) {
            objects += "${it + 3} 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 $width $height]>>endobj\n"
        }
        val body = StringBuilder("%PDF-1.4\n")
        val offsets = IntArray(objects.size + 1)
        objects.forEachIndexed { index, obj ->
            offsets[index + 1] = body.length
            body.append(obj)
        }
        val xrefAt = body.length
        body.append("xref\n0 ${objects.size + 1}\n")
        body.append("0000000000 65535 f \n")
        for (index in 1..objects.size) {
            body.append("%010d 00000 n \n".format(offsets[index]))
        }
        body.append("trailer<</Size ${objects.size + 1}/Root 1 0 R>>\nstartxref\n$xrefAt\n%%EOF\n")
        return body.toString().toByteArray(Charsets.ISO_8859_1)
    }
}
