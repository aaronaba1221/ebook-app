// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView

/**
 * Readium builds a new web view per spine item and only the first one's click
 * script reaches [InputListener]. A touch listener on every web view does not
 * depend on that script. Returning false leaves scrolling and link taps alone.
 */
object WebViewTaps {
    private const val TAG_KEY = 0x0eb00c71

    fun attach(root: View, onTap: (WebView, Float, Float) -> Unit): List<WebView> {
        val fresh = ArrayList<WebView>()
        fun walk(view: View) {
            if (view is WebView) {
                WebViewRenderGuard.install(view)
            }
            if (view is WebView && view.getTag(TAG_KEY) != true) {
                view.setTag(TAG_KEY, true)
                fresh += view
                var downX = 0f
                var downY = 0f
                var pointers = 1
                view.setOnTouchListener { _, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downX = event.x
                            downY = event.y
                            pointers = 1
                        }
                        MotionEvent.ACTION_POINTER_DOWN -> pointers++
                        MotionEvent.ACTION_UP -> {
                            val dx = event.x - downX
                            val dy = event.y - downY
                            if (pointers == 1 && dx * dx + dy * dy < 48f * 48f) {
                                onTap(view, event.x, event.y)
                            }
                        }
                    }
                    false
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) walk(view.getChildAt(index))
            }
        }
        walk(root)
        return fresh
    }
}
