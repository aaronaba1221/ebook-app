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

/**
 * The navigator's first locator is the chapter start. It must not replace a
 * saved progression, and a character offset has to become a progression when
 * the saved one was dropped.
 */
internal object PlaceHold {
    fun progression(charOffset: Int, textLength: Int, existing: Double?): Double? {
        // The character offset is the place. A leftover progression near 1 opens the last page.
        if (textLength > 1 && charOffset > 1) {
            return (charOffset.toDouble() / textLength).coerceIn(0.0, 1.0)
        }
        return existing
    }

    fun hold(incoming: app.ebook.core.model.Locator, previous: app.ebook.core.model.Locator, userMoved: Boolean): app.ebook.core.model.Locator {
        val merged = incoming.carrySpokenPlace(previous)
        if (userMoved || !ResourceRef.same(incoming.href, previous.href)) return merged
        // A restored page index can report a progression a couple of pages back.
        // Keep the saved character offset until the reader moves on purpose.
        if (previous.charOffset() > merged.charOffset() + 400) {
            return merged.copy(
                progression = previous.progression ?: merged.progression,
                extras = merged.extras + mapOf(
                    app.ebook.core.model.Locator.CHAR_OFFSET to previous.charOffset().toString(),
                    app.ebook.core.model.Locator.SENTENCE_INDEX to previous.sentenceIndex().toString(),
                    app.ebook.core.model.Locator.IN_PAGE_OFFSET to previous.inPageOffset().toString(),
                ),
            )
        }
        val incomingStart = (incoming.progression ?: 0.0) < 0.02
        val kept = previous.charOffset() > 1 || (previous.progression ?: 0.0) > 0.02
        if (incomingStart && kept) {
            return merged.copy(progression = previous.progression ?: merged.progression)
        }
        return merged
    }
}

/** Spine hrefs differ by directory prefix, encoding, and a leading slash. */
internal object ResourceRef {
    fun normalize(href: String): String {
        val cut = href.substringBefore('#').substringBefore('?').trim().trimStart('/')
        val decoded = runCatching { java.net.URLDecoder.decode(cut, Charsets.UTF_8.name()) }.getOrDefault(cut)
        return decoded.replace('\\', '/').lowercase()
    }

    fun key(href: String): String = normalize(href).substringAfterLast('/')

    fun same(a: String, b: String): Boolean {
        val left = normalize(a)
        val right = normalize(b)
        if (left.isEmpty() || right.isEmpty()) return false
        if (left == right || left.endsWith("/$right") || right.endsWith("/$left")) return true
        val file = key(a)
        return file.isNotEmpty() && file.contains('.') && file == key(b)
    }

    /** `spine/0.xhtml` is this app's placeholder, not a file in the EPUB. */
    fun isSynthetic(href: String): Boolean =
        normalize(href).matches(Regex("(spine|page)/\\d+\\.(xhtml|html)"))

    /** Index encoded in `spine/N.xhtml` or `page/N.xhtml`. */
    fun spineIndex(href: String): Int? =
        Regex("""(?:spine|page)/(\d+)\.(?:xhtml|html)""").find(normalize(href))
            ?.groupValues?.get(1)?.toIntOrNull()

    /**
     * FB2 and XPS saves sometimes keep the placeholder href. Reopening that
     * href misses the real resource and lands at the start. The reading-order
     * item at the same index is the file to open, with the saved offset kept.
     */
    fun resolvedOpening(href: String, order: List<String>): String {
        if (!isSynthetic(href) || order.isEmpty()) return href
        val index = spineIndex(href) ?: return order.first()
        return order.getOrNull(index) ?: order.last()
    }

    /**
     * The resource actually on screen. A visible element beats the locator the
     * navigator echoed back, and a synthetic spine href never replaces a real one.
     */
    fun current(visible: String?, reported: String?, held: String?): String {
        if (!visible.isNullOrBlank() && !isSynthetic(visible)) return normalize(visible)
        if (!reported.isNullOrBlank() && !isSynthetic(reported)) return normalize(reported)
        if (!held.isNullOrBlank() && !isSynthetic(held)) return normalize(held)
        return ""
    }
}

/**
 * An automatic locator must not walk backward to an earlier spine item.
 * A tap or an arrow may.
 */
internal object ChapterStay {
    fun allows(current: String, next: String, order: List<String>, userChose: Boolean): Boolean {
        if (next.isBlank() || current.isBlank() || ResourceRef.same(current, next)) return true
        if (userChose) return true
        val held = order.indexOfFirst { ResourceRef.same(it, current) }
        val target = order.indexOfFirst { ResourceRef.same(it, next) }
        if (held >= 0 && target >= 0 && target < held) return false
        return true
    }
}

/**
 * Scroll the new resource to its start or end only after the reader actually
 * crosses a chapter. A recreate restores the same locator and must not scroll.
 */
internal object ChapterEdge {
    fun shouldReset(userArrow: Boolean, fromIndex: Int, toIndex: Int): Boolean =
        userArrow && fromIndex >= 0 && toIndex >= 0 && fromIndex != toIndex

    fun toStart(fromIndex: Int, toIndex: Int): Boolean = toIndex > fromIndex

    /**
     * A backward crossing has to scroll the previous resource to its end even
     * when that resource was already loaded and opened at progression 0.
     * A cached document often emits no load event, so the arrow asks the view
     * itself instead of waiting for one.
     */
    fun forceEnd(crossedBackward: Boolean, progression: Double?): Boolean =
        crossedBackward && (progression == null || progression < 0.5)
}

/**
 * Paged columns are sized to the view. After a rotation the old page index
 * points at a different place, and a go() before the view has a width paints
 * nothing. Re-apply the saved locator, with the page index cleared, once the
 * view has been laid out.
 */
internal object PagedRelayout {
    fun locator(saved: app.ebook.core.model.Locator): app.ebook.core.model.Locator =
        saved.copy(position = null)

    fun reflowScript(): String = """
        (function() {
          var view = document.defaultView || window;
          view.dispatchEvent(new Event('resize'));
          return view.innerWidth || 0;
        })()
    """.trimIndent()

    /** The rotated WebView can stay transparent until something wakes it. */
    fun revealScript(): String = """
        (function() {
          var root = document.documentElement;
          if (root) root.style.visibility = "visible";
          if (document.body) document.body.style.visibility = "visible";
          var view = document.defaultView || window;
          view.dispatchEvent(new Event("resize"));
          return (document.body && document.body.innerText) ? document.body.innerText.length : 0;
        })()
    """.trimIndent()
}

/**
 * The locator the navigator opens with.
 * A href that names a real resource is the page that was on screen, and it is kept.
 * `spine/N.xhtml` is this app's placeholder. Readium can only open a resource that
 * exists, so that placeholder is rewritten to the publication's first resource.
 */
internal object OpeningLocator {
    fun opening(saved: app.ebook.core.model.Locator, firstReadingOrderHref: String?): app.ebook.core.model.Locator {
        val first = firstReadingOrderHref
        if (first.isNullOrBlank() || !ResourceRef.isSynthetic(saved.href)) return saved
        return saved.copy(href = first)
    }
}

/** Which reading-order item comes after the one on screen. An unknown href is not item 0. */
internal object SpineOrder {
    fun next(hrefs: List<String>, current: String): String? {
        if (current.isBlank() || ResourceRef.isSynthetic(current)) return null
        val index = hrefs.indexOfFirst { ResourceRef.same(it, current) }
        if (index < 0) return null
        return hrefs.getOrNull(index + 1)
    }
}
