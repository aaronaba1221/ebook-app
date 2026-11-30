// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.content.pm.PackageManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

/**
 * JVM tests for the component-enable helper. [ClonedVoiceTtsComponent.setEnabled] and
 * [ClonedVoiceTtsComponent.componentName] are not invoked here: the android.jar
 * [android.content.pm.PackageManager] and [android.content.ComponentName] stubs throw
 * (see https://developer.android.com/r/studio-ui/build/not-mocked). The service is
 * declared enabled in the manifest; this helper is not required to opt the engine in.
 */
class ClonedVoiceTtsComponentTest {

    @Test
    fun serviceClassNameIsTheDeclaredClonedVoiceTtsService() {
        assertEquals(
            ClonedVoiceTtsService::class.java.name,
            ClonedVoiceTtsComponent.SERVICE_CLASS_NAME,
        )
        assertEquals(
            "app.ebook.tts.service.ClonedVoiceTtsService",
            ClonedVoiceTtsComponent.SERVICE_CLASS_NAME,
        )
    }

    @Test
    fun enabledStateMapsToTheOfficialPackageManagerConstants() {
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            ClonedVoiceTtsComponent.enabledState(true),
        )
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            ClonedVoiceTtsComponent.enabledState(false),
        )
        assertNotEquals(
            ClonedVoiceTtsComponent.enabledState(true),
            ClonedVoiceTtsComponent.enabledState(false),
        )
    }
}
