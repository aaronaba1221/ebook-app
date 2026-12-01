// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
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
) {
    if (strength <= 0) return
    val context = LocalContext.current
    val repo = remember(context) { ThemeRepository(context) }
    val still = remember(slug) { repo.art(slug, ArtThemes.Files.LIBRARY_STILL)?.asImageBitmap() } ?: return
    val layerAlpha = ReaderBackgroundMath.artAlpha(strength)
    val a11y = Modifier.clearAndSetSemantics { }
    Box(modifier.fillMaxSize().graphicsLayer { alpha = layerAlpha }.then(a11y)) {
        Image(
            bitmap = still,
            contentDescription = null,
            filterQuality = FilterQuality.None,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (playLoop && Build.VERSION.SDK_INT >= MotionPolicy.MIN_LOOP_SDK) {
            val asset = ArtThemes.assetPath(slug, ArtThemes.Files.LIBRARY_LOOP)
            val holder by ArtLoopLease.holder.collectAsState()
            DisposableEffect(asset) {
                ArtLoopLease.claim(ArtLoopLease.READER)
                onDispose { ArtLoopLease.release(ArtLoopLease.READER) }
            }
            if (holder == null || holder == ArtLoopLease.READER) {
                AndroidView(
                    factory = { ctx ->
                        ImageView(ctx).apply {
                            importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
                            scaleType = ImageView.ScaleType.CENTER_CROP
                        }
                    },
                    update = { view ->
                        if (view.tag != asset) {
                            view.tag = asset
                            val drawable = runCatching {
                                ImageDecoder.decodeDrawable(ImageDecoder.createSource(view.context.assets, asset))
                            }.getOrNull()
                            view.setImageDrawable(drawable)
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
