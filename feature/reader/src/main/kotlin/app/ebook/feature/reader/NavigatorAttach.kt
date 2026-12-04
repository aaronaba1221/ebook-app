// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/**
 * Whether a navigator fragment restored after a configuration change is actually
 * showing in the view on screen. A fragment whose container was destroyed with
 * the old activity is blank, and leaving it in the fragment manager makes every
 * later book reuse that dead view until the process restarts.
 */
internal object NavigatorAttach {
    fun reuse(fragmentParentId: Int, hostId: Int, attachedToHost: Boolean): Boolean =
        fragmentParentId == hostId && attachedToHost && hostId != 0
}

/** A saved place that is not the opening of the resource. */
internal object ResumePlace {
    fun awayFromStart(charOffset: Int, progression: Double?): Boolean =
        charOffset > 1 || (progression ?: 0.0) > 0.02
}

/** Spine hrefs differ by directory prefix. The file name is the chapter. */
internal object ResourceRef {
    fun key(href: String): String =
        href.substringBefore('#').substringBefore('?').substringAfterLast('/').lowercase()

    fun same(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a.substringBefore('#') == b.substringBefore('#')) return true
        val left = key(a)
        return left.isNotEmpty() && left == key(b)
    }
}
