// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import android.os.Bundle
import androidx.fragment.app.FragmentFactory
import androidx.fragment.app.FragmentManager
import org.readium.r2.shared.publication.Publication

/**
 * The navigator fragment has no zero-argument constructor. FragmentManager can only
 * recreate it when [factory] is installed before [android.app.Activity.onCreate].
 * The publication has to stay open across that recreate. A process death drops the
 * holder, and the saved fragment state is removed so relaunch does not crash-loop.
 */
object ReadiumRestore {
    const val FRAGMENT_STATE = "android:support:fragments"
    const val SAVED_STATE_REGISTRY = "androidx.lifecycle.BundlableSavedStateRegistry.key"

    @Volatile var path: String? = null
    @Volatile var publication: Publication? = null
    @Volatile var factory: FragmentFactory? = null

    /** The book the navigator fragment was built for. A later book must not reuse it. */
    @Volatile var fragmentPath: String? = null
    @Volatile var lastRestoreKey: String? = null
    @Volatile private var container = android.view.View.NO_ID

    /** The same id across an activity recreate, so the navigator can find its container. */
    fun containerId(): Int {
        if (container == android.view.View.NO_ID) container = android.view.View.generateViewId()
        return container
    }

    fun hold(bookPath: String, open: Publication) {
        path = bookPath
        publication = open
    }

    fun rememberFactory(created: FragmentFactory) {
        factory = created
    }

    /** True when the activity can restore the navigator instead of stripping it. */
    fun shouldRestore(factoryReady: Boolean = factory != null): Boolean = factoryReady

    fun install(fm: FragmentManager) {
        factory?.let { fm.fragmentFactory = it }
    }

    fun dropIfUnrestorable(saved: Bundle?) {
        if (shouldRestore() || saved == null) return
        saved.remove(FRAGMENT_STATE)
        saved.getBundle(SAVED_STATE_REGISTRY)?.remove(FRAGMENT_STATE)
    }

    /** Closes the held publication. Returns false when there was nothing to close. */
    fun release(): Boolean {
        val open = publication
        path = null
        publication = null
        factory = null
        if (open == null) return false
        runCatching { open.close() }
        return true
    }
}

/**
 * A scroll-mode locator twitch is not a page turn. Arrows and paged swipes are.
 * A tap sets [suppressed] so the locator it causes does not pause playback.
 */
internal object LocatorTurns {
    fun isPageTurn(
        firstEvent: Boolean,
        suppressed: Boolean,
        userMoved: Boolean,
        arrow: Boolean,
        following: Boolean,
        scroll: Boolean,
        restoring: Boolean = false,
    ): Boolean {
        if (firstEvent || suppressed || following || restoring) return false
        if (userMoved || arrow) return true
        return !scroll
    }
}

/** How long a fixed page may sit on "Loading page…" before the draw is tried again. */
internal object PageDraw {
    const val ATTEMPT_MS = 12_000L
    const val ATTEMPTS = 2
}
