// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Decorative Library header band (PICKER_SPEC §4, §7). Hidden at fontScale ≥ 1.5 and on an
 * empty shelf. The loop plays only when the user opted in, motion is allowed, the device is
 * API 28+, and the host reports idle. No contentDescription; not a TalkBack node.
 */
@Composable
fun LibraryArtHeader(
    slug: String,
    animatedOptIn: Boolean,
    libraryIsPopulated: Boolean,
    animatorDurationScale: Float,
    isIdle: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val fontScale = LocalDensity.current.fontScale
    if (!MotionPolicy.showHeaderArt(fontScale, libraryIsPopulated)) return
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val playLoop = MotionPolicy.shouldPlayLibraryLoop(
        animatedOptIn = animatedOptIn,
        animatorDurationScale = animatorDurationScale,
        isIdle = isIdle,
    )
    val still by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, slug) {
        value = withContext(Dispatchers.IO) {
            ThemeArtCache.bitmap(appContext, slug, ArtThemes.Files.LIBRARY_BAND)?.asImageBitmap()
        }
    }
    val image = still ?: return
    val a11y = Modifier.clearAndSetSemantics { }
    val holder by ArtLoopLease.holder.collectAsState()
    val loopHere = playLoop && Build.VERSION.SDK_INT >= MotionPolicy.MIN_LOOP_SDK &&
        (holder == null || holder == ArtLoopLease.LIBRARY)
    if (loopHere) {
        val asset = ArtThemes.assetPath(slug, ArtThemes.Files.LIBRARY_LOOP)
        DisposableEffect(asset) {
            ArtLoopLease.claim(ArtLoopLease.LIBRARY)
            onDispose { ArtLoopLease.release(ArtLoopLease.LIBRARY) }
        }
        val loop by produceState<Drawable?>(null, asset) {
            value = withContext(Dispatchers.IO) { ThemeArtCache.loopDrawable(appContext, asset) }
        }
        AndroidView(
            factory = { ctx ->
                ImageView(ctx).apply {
                    importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    adjustViewBounds = true
                }
            },
            update = { view ->
                val decoded = loop
                if (decoded != null && view.tag != asset) {
                    view.tag = asset
                    view.setImageDrawable(decoded)
                }
                if (view.drawable is AnimatedImageDrawable) {
                    (view.drawable as AnimatedImageDrawable).start()
                }
            },
            modifier = modifier.fillMaxWidth().aspectRatio(270f / 162f).then(a11y),
        )
    } else {
        Image(
            bitmap = image,
            contentDescription = null,
            filterQuality = FilterQuality.None,
            contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxWidth().aspectRatio(270f / 162f).then(a11y),
        )
    }
}
