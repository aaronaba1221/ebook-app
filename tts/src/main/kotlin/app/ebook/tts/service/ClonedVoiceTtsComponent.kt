// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Wrapper around [PackageManager.setComponentEnabledSetting] so [ClonedVoiceTtsService]
 * can be shown or hidden in the system TTS engine list.
 *
 * As of 2026-11-30 the user decided other apps may use the cloned voice, and the
 * service is declared `android:enabled="true"` so it appears in engine discovery.
 * Turning the voice off or deleting it in Settings does **not** disable this
 * component; [ClonedVoiceTtsService] reports the voice as unavailable instead.
 * This helper remains for an explicit hide/show if that is ever needed.
 *
 * A disabled service is excluded from TextToSpeech engine discovery:
 *
 * - Official [service](https://developer.android.com/guide/topics/manifest/service-element#enabled)
 *   `android:enabled` docs (checked 2026-11-29): if the attribute is `"false"`, "the service is
 *   disabled and can't be instantiated."
 * - Official [PackageManager.MATCH_DISABLED_COMPONENTS](https://developer.android.com/reference/android/content/pm/PackageManager#MATCH_DISABLED_COMPONENTS)
 *   (API 24): "PackageInfo flag: include disabled components in the returned info." Without this
 *   flag, disabled components are not included in PackageManager query results.
 * - Official [PackageManager.queryIntentServices](https://developer.android.com/reference/android/content/pm/PackageManager#queryIntentServices(android.content.Intent,%20int)):
 *   "Retrieve all services that can match the given intent."
 * - AOSP [TtsEngines](https://cs.android.com/android/platform/frameworks/base/+/master:core/java/android/speech/tts/TtsEngines.java)
 *   (frameworks/base, retrieved 2026-11-29 from aosp-mirror `master`) is what Settings and
 *   [android.speech.tts.TextToSpeech] use to list engines. [TtsEngines.getEngines] and
 *   [TtsEngines.getEngineInfo] call `queryIntentServices(new Intent(Engine.INTENT_ACTION_TTS_SERVICE),
 *   PackageManager.MATCH_DEFAULT_ONLY)` — they never pass `MATCH_DISABLED_COMPONENTS`. A service
 *   declared `android:enabled="false"`, or later set to
 *   [PackageManager.COMPONENT_ENABLED_STATE_DISABLED] through this helper, is therefore omitted
 *   from the system TTS engine list.
 *
 * [PackageManager.setComponentEnabledSetting](https://developer.android.com/reference/android/content/pm/PackageManager#setComponentEnabledSetting(android.content.ComponentName,%20int,%20int))
 * overrides the manifest default until it is set back to
 * [PackageManager.COMPONENT_ENABLED_STATE_DEFAULT].
 */
object ClonedVoiceTtsComponent {

    /** Fully-qualified service class name used as the [ComponentName] class. */
    val SERVICE_CLASS_NAME: String = ClonedVoiceTtsService::class.java.name

    fun componentName(packageName: String): ComponentName =
        ComponentName(packageName, SERVICE_CLASS_NAME)

    fun componentName(context: Context): ComponentName =
        componentName(context.packageName)

    /**
     * [PackageManager.COMPONENT_ENABLED_STATE_ENABLED] or
     * [PackageManager.COMPONENT_ENABLED_STATE_DISABLED] for [enabled].
     */
    fun enabledState(enabled: Boolean): Int =
        if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }

    /**
     * Enable or disable [ClonedVoiceTtsService] in [packageManager] for [packageName].
     * Uses [PackageManager.DONT_KILL_APP] by default. Does not start or bind the service.
     */
    fun setEnabled(
        packageManager: PackageManager,
        packageName: String,
        enabled: Boolean,
        flags: Int = PackageManager.DONT_KILL_APP,
    ) {
        packageManager.setComponentEnabledSetting(
            componentName(packageName),
            enabledState(enabled),
            flags,
        )
    }

    fun setEnabled(
        context: Context,
        enabled: Boolean,
        flags: Int = PackageManager.DONT_KILL_APP,
    ) {
        setEnabled(context.packageManager, context.packageName, enabled, flags)
    }
}
