// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import android.os.Build
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi

/**
 * The system kills the app when a WebView renderer dies and no client returns
 * true from [WebViewClient.onRenderProcessGone]. Readium installs its own
 * client, so this wrapper forwards every callback and owns the crash.
 */
internal object WebViewRenderGuard {
    fun install(web: WebView) {
        val current = web.webViewClient
        if (current is RenderGoneWebViewClient) return
        web.webViewClient = RenderGoneWebViewClient(current)
    }
}

internal class RenderGoneWebViewClient(
    private val inner: WebViewClient,
) : WebViewClient() {
    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
        inner.onPageStarted(view, url, favicon)
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        inner.onPageFinished(view, url)
    }

    override fun onPageCommitVisible(view: WebView, url: String) {
        inner.onPageCommitVisible(view, url)
    }

    override fun onLoadResource(view: WebView?, url: String?) {
        inner.onLoadResource(view, url)
    }

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? =
        inner.shouldInterceptRequest(view, request)

    @Deprecated("Deprecated in Java")
    override fun shouldInterceptRequest(view: WebView?, url: String?): WebResourceResponse? =
        inner.shouldInterceptRequest(view, url)

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean =
        inner.shouldOverrideUrlLoading(view, request)

    @Deprecated("Deprecated in Java")
    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
        inner.shouldOverrideUrlLoading(view, url)

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        inner.onReceivedError(view, request, error)
    }

    override fun onReceivedHttpError(
        view: WebView,
        request: WebResourceRequest,
        errorResponse: WebResourceResponse,
    ) {
        inner.onReceivedHttpError(view, request, errorResponse)
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        inner.doUpdateVisitedHistory(view, url, isReload)
    }

    override fun onScaleChanged(view: WebView?, oldScale: Float, newScale: Float) {
        inner.onScaleChanged(view, oldScale, newScale)
    }

    @RequiresApi(Build.VERSION_CODES.O_MR1)
    override fun onSafeBrowsingHit(
        view: WebView,
        request: WebResourceRequest,
        threatType: Int,
        callback: SafeBrowsingResponse,
    ) {
        inner.onSafeBrowsingHit(view, request, threatType, callback)
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        android.util.Log.e(
            "EbookTts",
            "webview-render-gone didCrash=${detail.didCrash()} priority=${detail.rendererPriorityAtExit()}",
        )
        val handled = runCatching { inner.onRenderProcessGone(view, detail) }.getOrDefault(false)
        if (!handled) {
            view.post { runCatching { view.reload() } }
        }
        return true
    }
}
