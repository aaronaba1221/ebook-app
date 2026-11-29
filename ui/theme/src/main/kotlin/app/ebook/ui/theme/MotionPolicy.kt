// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import android.content.ContentResolver
import android.os.Build
import android.provider.Settings

/**
 * Motion rules from PICKER_SPEC §7: the library loop is opt-in, and must never play under
 * reduce-motion, when the animator duration scale is 0, below API 28, or when the host is not idle.
 * Theme transitions dissolve in at most [MAX_TRANSITION_MS], or a 0 ms snap under reduce-motion.
 */
object MotionPolicy {
    const val MIN_LOOP_SDK = 28
    const val MAX_TRANSITION_MS = 400

    fun animatorDurationScale(resolver: ContentResolver): Float =
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

    fun animationsEnabled(animatorDurationScale: Float): Boolean = animatorDurationScale > 0f

    fun transitionDurationMs(animatorDurationScale: Float): Int =
        if (animationsEnabled(animatorDurationScale)) MAX_TRANSITION_MS else 0

    fun shouldPlayLibraryLoop(
        animatedOptIn: Boolean,
        animatorDurationScale: Float,
        sdkInt: Int = Build.VERSION.SDK_INT,
        isIdle: Boolean,
    ): Boolean = animatedOptIn &&
        animationsEnabled(animatorDurationScale) &&
        sdkInt >= MIN_LOOP_SDK &&
        isIdle

    /** Library / onboarding art is hidden from fontScale 1.5 (Wren). */
    fun showHeaderArt(fontScale: Float, libraryIsPopulated: Boolean): Boolean =
        libraryIsPopulated && fontScale < 1.5f

    fun showOnboardingArt(fontScale: Float): Boolean = fontScale < 1.5f
}
