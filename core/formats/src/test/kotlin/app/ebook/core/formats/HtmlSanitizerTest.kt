// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HtmlSanitizerTest {
    @Test fun closedScriptIsRemoved() {
        val cleaned = HtmlSanitizer.sanitize("<p>Hello</p><script>alert(1)</script><p>world</p>")
        assertFalse(cleaned.contains("script", ignoreCase = true))
        assertFalse(cleaned.contains("alert"))
        assertTrue(cleaned.contains("Hello"))
        assertTrue(cleaned.contains("world"))
    }

    @Test fun unclosedScriptDoesNotKeepThePayload() {
        val cleaned = HtmlSanitizer.sanitize("<p>Hello</p><script>alert(1)<p>after</p>")
        assertFalse(cleaned.contains("script", ignoreCase = true))
        assertFalse(cleaned.contains("alert"))
        assertTrue(cleaned.contains("Hello"))
    }

    @Test fun slashSeparatedHandlerIsRemoved() {
        val cleaned = HtmlSanitizer.sanitize("<img/src=x/onerror=alert(1)>")
        assertFalse(cleaned.contains("onerror", ignoreCase = true))
        assertFalse(cleaned.contains("alert"))
        assertTrue(cleaned.contains("src=\"x\""))
    }

    @Test fun quotedGreaterThanDoesNotEndTheTag() {
        val cleaned = HtmlSanitizer.sanitize("""<img alt="a>b" src="cover.png" onerror="alert(1)">""")
        assertTrue(cleaned.contains("src=\"cover.png\""))
        assertTrue(cleaned.contains("alt=\"a&gt;b\"") || cleaned.contains("alt=\"a>b\""))
        assertFalse(cleaned.contains("onerror", ignoreCase = true))
        assertFalse(cleaned.contains("alert"))
        assertTrue(cleaned.contains("cover.png"))
    }

    @Test fun javascriptUrlIsRemoved() {
        val cleaned = HtmlSanitizer.sanitize("<a href=\"javascript:alert(1)\">Go</a>")
        assertFalse(cleaned.contains("javascript:", ignoreCase = true))
        assertTrue(cleaned.contains(">Go</a>"))
    }

    @Test fun xmlPrologAndDoctypeAreNotText() {
        val cleaned = HtmlSanitizer.sanitize(
            """<?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml"><body><p>Chapter.</p></body></html>""",
        )
        assertFalse(cleaned.contains("?xml"))
        assertFalse(cleaned.contains("DOCTYPE"))
        assertFalse(cleaned.contains("<?"))
        assertTrue(cleaned.contains("<p>Chapter.</p>"))
    }

    @Test fun localStylesheetLinkIsKeptAndRemoteLinkIsDropped() {
        val kept = HtmlSanitizer.sanitize("""<link rel="stylesheet" href="style.css"/>""")
        assertTrue(kept.contains("style.css"))
        val dropped = HtmlSanitizer.sanitize("""<link rel="stylesheet" href="https://example.com/x.css"/>""")
        assertFalse(dropped.contains("example.com"))
        assertTrue(HtmlSanitizer.sanitize("<style>p{color:red}</style>").contains("color:red"))
    }

    @Test fun headWithoutCloseDoesNotSwallowTheChapter() {
        val html = "<html><head><title>Secret</title><style>p{margin:0}</style><body><p>Hello world.</p></body></html>"
        val plain = ChapterDocuments.parse(html).plain
        assertFalse(plain.contains("Secret"))
        assertFalse(plain.contains("margin"))
        assertTrue(plain.contains("Hello world."))
    }
}
