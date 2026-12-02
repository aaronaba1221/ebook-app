// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Baked theme art behind the reader. Strength 0 does not decode.
 * Nearest-neighbour, cropped, full screen. Not a TalkBack node.
 * The loop is the same opt-in asset as the library header, and only one
 * [AnimatedImageDrawable] is leased at a time.
 */
@Composable
fun ReaderArtBackground(
    slug: String,
    strength: Int,
    playLoop: Boolean,
    modifier: Modifier = Modifier,
    leaseOwner: String = ArtLoopLease.READER,
) {
    if (strength <= 0) return
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val still by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, slug) {
        value = withContext(Dispatchers.IO) {
            ThemeArtCache.bitmap(appContext, slug, ArtThemes.Files.LIBRARY_STILL)?.asImageBitmap()
        }
    }
    val image = still ?: return
    val layerAlpha = ReaderBackgroundMath.artAlpha(strength)
    val a11y = Modifier.clearAndSetSemantics { }
    Box(modifier.fillMaxSize().graphicsLayer { alpha = layerAlpha }.then(a11y)) {
        Image(
            bitmap = image,
            contentDescription = null,
            filterQuality = FilterQuality.None,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (playLoop && Build.VERSION.SDK_INT >= MotionPolicy.MIN_LOOP_SDK) {
            val asset = ArtThemes.assetPath(slug, ArtThemes.Files.LIBRARY_LOOP)
            val holder by ArtLoopLease.holder.collectAsState()
            DisposableEffect(asset, leaseOwner) {
                ArtLoopLease.claim(leaseOwner)
                onDispose { ArtLoopLease.release(leaseOwner) }
            }
            if (holder == null || holder == leaseOwner) {
                val loop by produceState<Drawable?>(null, asset) {
                    value = withContext(Dispatchers.IO) { ThemeArtCache.loopDrawable(appContext, asset) }
                }
                AndroidView(
                    factory = { ctx ->
                        ImageView(ctx).apply {
                            importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
                            scaleType = ImageView.ScaleType.CENTER_CROP
                        }
                    },
                    update = { view ->
                        val decoded = loop
                        if (decoded != null && view.tag != asset) {
                            view.tag = asset
                            view.setImageDrawable(decoded)
                        }
                        val drawable = view.drawable
                        if (drawable is AnimatedImageDrawable) {
                            if (playLoop) drawable.start() else drawable.stop()
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
