// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import android.content.ContentResolver
import android.os.Build
import android.provider.Settings

/**
 * Motion rules from PICKER_SPEC §7: the library loop is opt-in, and must never play under
 * reduce-motion, when the animator duration scale is 0, below API 28, or when the host is not idle.
 * Theme transitions dissolve in at most [DISSOLVE_MS]. Under reduce-motion (or a 0 animator
 * duration scale) they use a plain [PLAIN_CROSSFADE_MS] crossfade instead of the dissolve, and
 * the loop stays off. Android has no separate reduce-motion setting; a scale of 0 is that signal.
 * The system duration scale still applies, so a 0 scale makes even the crossfade snap in practice.
 */
object MotionPolicy {
    const val MIN_LOOP_SDK = 28
    const val DISSOLVE_MS = 400
    const val PLAIN_CROSSFADE_MS = 300

    /** Back-compat name for the dissolve cap (PICKER_SPEC §7, "dissolve ≤ 400 ms"). */
    const val MAX_TRANSITION_MS = DISSOLVE_MS

    fun animatorDurationScale(resolver: ContentResolver): Float =
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

    fun animationsEnabled(animatorDurationScale: Float): Boolean = animatorDurationScale > 0f

    /** Android has no dedicated reduce-motion flag; "Remove animations" sets the duration scale to 0. */
    fun isReduceMotion(animatorDurationScale: Float): Boolean = !animationsEnabled(animatorDurationScale)

    fun transitionDurationMs(animatorDurationScale: Float): Int =
        if (isReduceMotion(animatorDurationScale)) PLAIN_CROSSFADE_MS else DISSOLVE_MS

    fun shouldPlayLibraryLoop(
        animatedOptIn: Boolean,
        animatorDurationScale: Float,
        sdkInt: Int = Build.VERSION.SDK_INT,
        isIdle: Boolean,
    ): Boolean = animatedOptIn &&
        !isReduceMotion(animatorDurationScale) &&
        sdkInt >= MIN_LOOP_SDK &&
        isIdle

    /** Library / onboarding art is hidden from fontScale 1.5 (Wren). */
    fun showHeaderArt(fontScale: Float, libraryIsPopulated: Boolean): Boolean =
        libraryIsPopulated && fontScale < 1.5f

    fun showOnboardingArt(fontScale: Float): Boolean = fontScale < 1.5f

    /** Word highlight moves in at most 80 ms, or jumps when animations are off. */
    const val HIGHLIGHT_MOVE_MS = 80

    fun highlightMoveMs(animatorDurationScale: Float): Int =
        if (isReduceMotion(animatorDurationScale)) 0 else HIGHLIGHT_MOVE_MS

    /**
     * Reader loop uses the same switch and motion rules as the library loop,
     * and also stays still while scrolling, turning pages, or speaking.
     */
    fun shouldPlayReaderLoop(
        animatedOptIn: Boolean,
        animatorDurationScale: Float,
        isIdle: Boolean,
        speaking: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean = shouldPlayLibraryLoop(animatedOptIn, animatorDurationScale, sdkInt, isIdle) && !speaking
}
