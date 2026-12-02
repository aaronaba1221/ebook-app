// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SherpaSpeedTest {
    @Test fun oneKeepsTheModelLengthScale() {
        assertEquals(1f, SherpaSpeed.engineSpeed(1f, 1.08f))
    }

    @Test fun otherRatesDivideByTheLengthScale() {
        val speed = SherpaSpeed.engineSpeed(1.08f, 1.08f)
        assertEquals(1.001f, speed)
        assertEquals(1.5f / 1.08f, SherpaSpeed.engineSpeed(1.5f, 1.08f))
    }
}
