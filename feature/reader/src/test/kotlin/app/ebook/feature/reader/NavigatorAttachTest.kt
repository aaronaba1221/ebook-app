// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.model.Locator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Activity recreate leaves the navigator fragment registered against the destroyed
 * container. The new composition has a different host id, so the fragment is not
 * on screen. Reusing it is the blank page; replacing it is what shows the book again.
 */
class NavigatorAttachTest {
    @Test fun aFragmentInTheLiveContainerIsReused() {
        assertTrue(NavigatorAttach.reuse(fragmentParentId = 44, hostId = 44, attachedToHost = true))
    }

    @Test fun aFragmentFromTheDestroyedActivityIsReplaced() {
        assertFalse(NavigatorAttach.reuse(fragmentParentId = 7, hostId = 44, attachedToHost = false))
        assertFalse(NavigatorAttach.reuse(fragmentParentId = 44, hostId = 44, attachedToHost = false))
        assertFalse(NavigatorAttach.reuse(fragmentParentId = -1, hostId = 44, attachedToHost = false))
    }

    @Test fun resumeStoresTheFractionSoReopenIsNotTheFirstPage() {
        val text = "x".repeat(8000)
        val parked = Locator.reflowStart().withResume(6499, 12, text)
        assertEquals(6499.0 / 8000.0, parked.progression!!, 0.0001)
        assertEquals("6499", parked.extras[Locator.CHAR_OFFSET])
    }

    @Test fun aSavedWordIsNotTheStartOfTheBook() {
        val parked = Locator.reflowStart().withResume(6499, 12, "x".repeat(8000))
        assertTrue(ResumePlace.awayFromStart(parked.charOffset(), parked.progression))
        val start = Locator.reflowStart()
        assertFalse(ResumePlace.awayFromStart(start.charOffset(), start.progression))
    }

    @Test fun aSpineHrefMatchesOnTheFileName() {
        assertTrue(ResourceRef.same("/OEBPS/chapter1.xhtml", "chapter1.xhtml"))
        assertFalse(ResourceRef.same("/OEBPS/contents.xhtml", "/OEBPS/chapter1.xhtml"))
        assertEquals("chapter1.xhtml", ResourceRef.key("/OEBPS/chapter1.xhtml#frag"))
        assertTrue(ResourceRef.same("OEBPS/text/chapter1.xhtml", "/text/chapter1.xhtml"))
        assertTrue(ResourceRef.same("text/chapter%20i.xhtml", "text/chapter i.xhtml"))
        assertTrue(ResourceRef.isSynthetic("spine/0.xhtml"))
        assertEquals(2, ResourceRef.spineIndex("spine/2.xhtml"))
        val spineOrder = listOf("text/ch1.xhtml", "text/ch2.xhtml", "text/ch3.xhtml")
        assertEquals("text/ch3.xhtml", ResourceRef.resolvedOpening("spine/2.xhtml", spineOrder))
        assertEquals("OEBPS/chapter.xhtml", ResourceRef.resolvedOpening("OEBPS/chapter.xhtml", spineOrder))
        assertEquals("h-1.xhtml", ResourceRef.current("h-1.xhtml", "spine/0.xhtml", "h-0.xhtml"))
        assertEquals("h-1.xhtml", SpineOrder.next(listOf("h-0.xhtml", "h-1.xhtml"), "h-0.xhtml"))
        assertEquals(null, SpineOrder.next(listOf("h-0.xhtml", "h-1.xhtml"), "spine/0.xhtml"))
        val order = listOf("h-0.xhtml", "h-1.xhtml", "h-2.xhtml")
        assertFalse(ChapterStay.allows("h-2.xhtml", "h-1.xhtml", order, userChose = false))
        assertTrue(ChapterStay.allows("h-2.xhtml", "h-1.xhtml", order, userChose = true))
        assertTrue(ChapterStay.allows("h-1.xhtml", "h-2.xhtml", order, userChose = false))
        assertFalse(ChapterEdge.shouldReset(userArrow = false, fromIndex = 0, toIndex = 2))
        assertFalse(ChapterEdge.shouldReset(userArrow = true, fromIndex = -1, toIndex = 2))
        assertTrue(ChapterEdge.shouldReset(userArrow = true, fromIndex = 1, toIndex = 2))
        assertTrue(ChapterEdge.toStart(1, 2))
        assertFalse(ChapterEdge.toStart(2, 1))
        val kept = app.ebook.core.model.Locator.reflow(href = "h-3.xhtml", progression = 0.4)
            .withResume(4400, 12, "x".repeat(8000))
        val moved = app.ebook.core.model.Locator.reflow(href = "h-3.xhtml", progression = 0.42)
        assertEquals(4400, moved.carrySpokenPlace(kept).charOffset())
        assertEquals(0.42, moved.carrySpokenPlace(kept).progression)
        val start = app.ebook.core.model.Locator.reflow(href = "h-3.xhtml", progression = 0.0)
        assertEquals(0.55, PlaceHold.hold(start, kept, userMoved = false).progression)
        assertEquals(0.0, PlaceHold.hold(start, kept, userMoved = true).progression)
        assertEquals(0.4, PlaceHold.progression(3200, 8000, existing = null))
        assertEquals(0.4, PlaceHold.progression(3200, 8000, existing = 0.95))
        val saved = app.ebook.core.model.Locator.reflow(href = "h-2.xhtml", progression = 0.66)
            .withResume(5980, 40, "x".repeat(9100))
        val drifted = app.ebook.core.model.Locator.reflow(href = "h-2.xhtml", progression = 0.40)
            .withResume(3678, 20, "x".repeat(9100))
        assertEquals(5980, PlaceHold.hold(drifted, saved, userMoved = false).charOffset())
        assertEquals(3678, PlaceHold.hold(drifted, saved, userMoved = true).charOffset())
        assertNull(PagedRelayout.locator(saved.copy(position = 12)).position)
    }

    @Test fun goingBackForwardTwiceThenBackStillRequestsThePreviousEnd() {
        assertTrue(ChapterEdge.shouldReset(userArrow = true, fromIndex = 2, toIndex = 1))
        assertFalse(ChapterEdge.toStart(2, 1))
        assertTrue(ChapterEdge.forceEnd(crossedBackward = true, progression = 0.0))
        assertTrue(ChapterEdge.toStart(1, 2))
        assertFalse(ChapterEdge.forceEnd(crossedBackward = false, progression = 0.0))
        assertTrue(ChapterEdge.toStart(2, 3))
        assertFalse(ChapterEdge.forceEnd(crossedBackward = false, progression = 0.0))
        // The cached previous chapter opens at the top and may emit no load event.
        assertTrue(ChapterEdge.forceEnd(crossedBackward = true, progression = 0.0))
        assertTrue(ChapterEdge.forceEnd(crossedBackward = true, progression = null))
        assertFalse(ChapterEdge.forceEnd(crossedBackward = true, progression = 0.98))
    }
}
