// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.zip.Deflater
import java.nio.file.Path

class PdfEmbeddedImageTest {
    @Test fun flateGrayImageSurvivesWhenThePageHasNoTextOperators() {
        val pixels = ByteArray(8 * 4) { index -> if (index % 3 == 0) 0 else -1 }
        val pdf = grayPdf(8, 4, pixels)
        val gray = PdfEmbeddedImage.largestGray(pdf)
        assertNotNull(gray)
        assertEquals(8, gray!!.width)
        assertEquals(4, gray.height)
        assertEquals(0, gray.pixels[0].toInt())
        assertTrue(gray.pixels.any { it.toInt() != 0 })
    }

    @Test fun corpusImageOnlyPdfStillHasItsGrayPicture() {
        val path = Path.of("..", "..", "emulator-corpus", "books", "alice-image-only.pdf")
        val pdf = path.toFile()
        if (!pdf.isFile) return
        val gray = PdfEmbeddedImage.largestGray(pdf.readBytes())
        assertNotNull(gray)
        assertEquals(1600, gray!!.width)
        assertEquals(400, gray.height)
        assertTrue(gray.pixels.any { (it.toInt() and 0xFF) < 40 })
    }

    private fun grayPdf(width: Int, height: Int, pixels: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(pixels)
        deflater.finish()
        val compressed = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64)
        while (!deflater.finished()) {
            val n = deflater.deflate(buffer)
            compressed.write(buffer, 0, n)
        }
        deflater.end()
        val image = compressed.toByteArray()
        val content = "q 100 0 0 40 20 400 cm /Im1 Do Q\n".encodeToByteArray()
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>".encodeToByteArray(),
            "<< /Type /Pages /Count 1 /Kids [3 0 R] >>".encodeToByteArray(),
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 5 0 R /Resources << /XObject << /Im1 4 0 R >> >> >>".encodeToByteArray(),
            "<< /Type /XObject /Subtype /Image /Width $width /Height $height /ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /FlateDecode /Length ${image.size} >>\nstream\n".encodeToByteArray() +
                image + "\nendstream".encodeToByteArray(),
            "<< /Length ${content.size} >>\nstream\n".encodeToByteArray() + content + "endstream".encodeToByteArray(),
        )
        val out = java.io.ByteArrayOutputStream()
        out.write("%PDF-1.4\n".encodeToByteArray())
        val offsets = mutableListOf<Int>()
        objects.forEachIndexed { index, body ->
            offsets += out.size()
            out.write("${index + 1} 0 obj\n".encodeToByteArray())
            out.write(body)
            if (body.last() != '\n'.code.toByte()) out.write("\n".encodeToByteArray())
            out.write("endobj\n".encodeToByteArray())
        }
        val xref = out.size()
        out.write("xref\n0 ${objects.size + 1}\n".encodeToByteArray())
        out.write("0000000000 65535 f \n".encodeToByteArray())
        offsets.forEach { offset -> out.write("%010d 00000 n \n".format(offset).encodeToByteArray()) }
        out.write("trailer << /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n".encodeToByteArray())
        return out.toByteArray()
    }
}
