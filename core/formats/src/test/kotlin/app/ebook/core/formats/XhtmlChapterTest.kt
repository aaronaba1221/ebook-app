// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class XhtmlChapterTest {
    @TempDir
    lateinit var temp: Path

    @Test fun realXhtmlChapterDropsThePrologAndKeepsTheStylesheet() {
        val root = temp.toFile()
        File(root, "style.css").writeText("p{color:#123456;font-family:serif;}")
        val html = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" xml:lang="en">
            <head>
              <title>Effective Python</title>
              <link rel="stylesheet" type="text/css" href="style.css"/>
            </head>
            <body>
              <p>Write clear sentences.</p>
              <a>Bare anchor</a>
              <span>Plain span</span>
            </body>
            </html>
        """.trimIndent()
        val prepared = ChapterPrep.prepare(html, root, root)
        assertFalse(prepared.plain.contains("xml", ignoreCase = true), prepared.plain)
        assertFalse(prepared.plain.contains("DOCTYPE", ignoreCase = true), prepared.plain)
        assertFalse(prepared.plain.contains("Effective Python"))
        assertTrue(prepared.plain.contains("Write clear sentences."))
        assertTrue(prepared.plain.contains("Bare anchor"))
        assertTrue(prepared.plain.contains("Plain span"))
        assertFalse(prepared.linkedHtml.contains("<?xml"))
        assertFalse(prepared.linkedHtml.contains("DOCTYPE"))
        assertTrue(prepared.linkedHtml.contains("color:#123456"), prepared.linkedHtml)
        assertTrue(prepared.linkedHtml.contains("font-family:serif"))
    }
}
