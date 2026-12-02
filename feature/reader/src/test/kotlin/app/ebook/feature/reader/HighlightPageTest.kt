// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HighlightPageTest {
    @Test fun eachLoadGetsItsOwnNonceAndStillAllowsInlinedImages() {
        val image = """<img src="data:image/png;base64,aaaa" alt="cover"/>"""
        val first = ReadAloudMarks.page(image, "p{}")
        val second = ReadAloudMarks.page(image, "p{}")
        assertTrue(first.contains("img-src data: blob:"))
        assertTrue(first.contains(image))
        val nonce = Regex("""script-src 'nonce-([^']+)'""").find(first)!!.groupValues[1]
        assertTrue(first.contains("""<script nonce="$nonce">"""))
        assertNotEquals("ebook-highlight", nonce)
        assertNotEquals(nonce, Regex("""script-src 'nonce-([^']+)'""").find(second)!!.groupValues[1])
        assertFalse(first.contains("script-src 'nonce-ebook-highlight'"))
    }
}
