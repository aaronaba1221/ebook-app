// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ThermalInferencePolicyTest {
    @Test fun coolDefaultIsTwoThreadsAndPrefetch() {
        val policy = ThermalInferencePolicy()
        val snap = policy.snapshot()
        assertEquals(ThermalInferencePolicy.COOL_THREADS, snap.numThreads)
        assertEquals(2, snap.numThreads)
        assertTrue(snap.prefetchEnabled)
        assertFalse(snap.throttled)
    }

    @Test fun oneModerateSampleDoesNotDropThreads() {
        val policy = ThermalInferencePolicy()
        assertFalse(policy.onStatus(ThermalInferencePolicy.STATUS_MODERATE))
        val snap = policy.snapshot()
        assertEquals(2, snap.numThreads)
        assertTrue(snap.prefetchEnabled)
        assertEquals(ThermalInferencePolicy.STATUS_MODERATE, snap.thermalStatus)
    }

    @Test fun secondHotSampleDropsToOneThreadAndSkipsPrefetch() {
        val policy = ThermalInferencePolicy()
        policy.onStatus(ThermalInferencePolicy.STATUS_MODERATE)
        assertTrue(policy.onStatus(ThermalInferencePolicy.STATUS_SEVERE))
        val snap = policy.snapshot()
        assertEquals(1, snap.numThreads)
        assertEquals(ThermalInferencePolicy.HOT_THREADS, snap.numThreads)
        assertFalse(snap.prefetchEnabled)
        assertTrue(snap.throttled)
    }

    @Test fun oneLightSampleDoesNotRestore() {
        val policy = hotPolicy()
        assertFalse(policy.onStatus(ThermalInferencePolicy.STATUS_LIGHT))
        assertEquals(1, policy.snapshot().numThreads)
        assertFalse(policy.snapshot().prefetchEnabled)
    }

    @Test fun secondLightOrNoneRestoresThreadsAndPrefetch() {
        val light = hotPolicy()
        light.onStatus(ThermalInferencePolicy.STATUS_LIGHT)
        assertTrue(light.onStatus(ThermalInferencePolicy.STATUS_LIGHT))
        assertEquals(2, light.snapshot().numThreads)
        assertTrue(light.snapshot().prefetchEnabled)

        val none = hotPolicy()
        none.onStatus(ThermalInferencePolicy.STATUS_NONE)
        assertTrue(none.onStatus(ThermalInferencePolicy.STATUS_NONE))
        assertEquals(2, none.snapshot().numThreads)
        assertTrue(none.snapshot().prefetchEnabled)
        assertFalse(none.snapshot().throttled)
    }

    @Test fun alternatingLightAndModerateDoesNotFlap() {
        val policy = ThermalInferencePolicy()
        repeat(6) { i ->
            val status = if (i % 2 == 0) {
                ThermalInferencePolicy.STATUS_MODERATE
            } else {
                ThermalInferencePolicy.STATUS_LIGHT
            }
            assertFalse(policy.onStatus(status), "sample $i status $status")
            assertEquals(2, policy.snapshot().numThreads)
            assertTrue(policy.snapshot().prefetchEnabled)
        }
    }

    @Test fun initialModerateAppliesImmediately() {
        val policy = ThermalInferencePolicy()
        policy.applyInitial(ThermalInferencePolicy.STATUS_MODERATE)
        assertEquals(1, policy.snapshot().numThreads)
        assertFalse(policy.snapshot().prefetchEnabled)
        // The same status again is not a new regime, so it must not look like a fresh edge.
        assertFalse(policy.onStatus(ThermalInferencePolicy.STATUS_MODERATE))
        assertEquals(1, policy.snapshot().numThreads)
    }

    private fun hotPolicy(): ThermalInferencePolicy {
        val policy = ThermalInferencePolicy()
        policy.onStatus(ThermalInferencePolicy.STATUS_MODERATE)
        check(policy.onStatus(ThermalInferencePolicy.STATUS_MODERATE))
        return policy
    }
}
