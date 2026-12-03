// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class MalformedImportTest {
    @TempDir lateinit var tmp: Path

    @Test fun emptyFileIsRejected() {
        val file = tmp.resolve("empty.epub").toFile()
        file.writeBytes(ByteArray(0))
        val result = EbookImporter.read(file, "empty.epub")
        assertTrue(result is ImportResult.Rejected)
    }

    @Test fun corruptZipDoesNotThrow() {
        val file = tmp.resolve("broken.epub").toFile()
        file.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00))
        val result = EbookImporter.read(file, "broken.epub")
        assertTrue(result is ImportResult.Rejected)
    }

    @Test fun truncatedPdfDoesNotThrow() {
        val file = tmp.resolve("short.pdf").toFile()
        file.writeBytes("%PDF-1.4\n".toByteArray())
        val result = EbookImporter.read(file, "short.pdf")
        assertTrue(result is ImportResult.Ok || result is ImportResult.Rejected)
    }

    @Test fun fakeCbzDoesNotThrow() {
        val file = tmp.resolve("nope.cbz").toFile()
        file.writeBytes("not a comic".toByteArray())
        val result = EbookImporter.read(file, "nope.cbz")
        assertTrue(result is ImportResult.Rejected || result is ImportResult.Ok)
    }

    @Test fun shortDjvuIsRejectedWhenTheReaderIsMissing() {
        val file = tmp.resolve("x.djvu").toFile()
        file.writeBytes("AT&TFORM\u0000\u0000\u0000\u0000DJVU".toByteArray(Charsets.US_ASCII))
        val previous = KindleCodecs.djvuPages
        KindleCodecs.djvuPages = null
        try {
            val result = EbookImporter.read(file, "x.djvu")
            assertTrue(result is ImportResult.Rejected)
        } finally {
            KindleCodecs.djvuPages = previous
        }
    }
}
