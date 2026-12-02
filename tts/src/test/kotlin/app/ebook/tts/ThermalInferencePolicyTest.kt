// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

class ThermalInferencePolicyTest {
    @Test fun coolDefaultIsTwoThreadsAndPrefetch() {
        val policy = ThermalInferencePolicy()
        val snap = policy.snapshot()
        assertEquals(2, snap.numThreads)
        assertEquals(ThermalInferencePolicy.COOL_THREADS, snap.numThreads)
        assertTrue(snap.prefetchEnabled)
        assertFalse(snap.throttled)
    }

    @Test fun oneModerateListenerEventDropsImmediately() {
        val policy = ThermalInferencePolicy()
        assertTrue(policy.onListenerStatus(ThermalInferencePolicy.STATUS_MODERATE))
        val snap = policy.snapshot()
        assertEquals(ThermalInferencePolicy.COOL_THREADS, snap.numThreads)
        assertFalse(snap.prefetchEnabled)
        assertTrue(snap.throttled)
        assertEquals(ThermalInferencePolicy.STATUS_MODERATE, snap.thermalStatus)
        // Sitting at MODERATE does not deliver another listener event, and a hotter
        // event must not look like a second confirmation was required.
        assertFalse(policy.onListenerStatus(ThermalInferencePolicy.STATUS_SEVERE))
        assertEquals(ThermalInferencePolicy.COOL_THREADS, policy.snapshot().numThreads)
    }

    @Test fun listenerLightOrNoneDoesNotRestoreWithoutAClauseReread() {
        val light = hotPolicy()
        assertFalse(light.onListenerStatus(ThermalInferencePolicy.STATUS_LIGHT))
        assertFalse(light.onListenerStatus(ThermalInferencePolicy.STATUS_LIGHT))
        assertEquals(ThermalInferencePolicy.COOL_THREADS, light.snapshot().numThreads)
        assertFalse(light.snapshot().prefetchEnabled)

        val none = hotPolicy()
        assertFalse(none.onListenerStatus(ThermalInferencePolicy.STATUS_NONE))
        assertFalse(none.onListenerStatus(ThermalInferencePolicy.STATUS_NONE))
        assertEquals(ThermalInferencePolicy.COOL_THREADS, none.snapshot().numThreads)
        assertFalse(none.snapshot().prefetchEnabled)
        assertTrue(none.snapshot().throttled)
    }

    @Test fun clauseRereadOfLightOrNoneRestoresThreadsAndPrefetch() {
        val light = hotPolicy()
        val lightNow = AtomicInteger(ThermalInferencePolicy.STATUS_LIGHT)
        light.currentStatus = { lightNow.get() }
        assertFalse(light.onListenerStatus(ThermalInferencePolicy.STATUS_LIGHT))
        assertEquals(ThermalInferencePolicy.COOL_THREADS, light.snapshot().numThreads)
        assertTrue(light.sampleAtClause())
        assertEquals(2, light.snapshot().numThreads)
        assertTrue(light.snapshot().prefetchEnabled)

        val none = hotPolicy()
        val noneNow = AtomicInteger(ThermalInferencePolicy.STATUS_NONE)
        none.currentStatus = { noneNow.get() }
        assertFalse(none.onListenerStatus(ThermalInferencePolicy.STATUS_NONE))
        assertTrue(none.sampleAtClause())
        assertEquals(2, none.snapshot().numThreads)
        assertTrue(none.snapshot().prefetchEnabled)
        assertFalse(none.snapshot().throttled)
    }

    @Test fun clauseRereadThatIsHotAgainDoesNotRestore() {
        val policy = hotPolicy()
        val live = AtomicInteger(ThermalInferencePolicy.STATUS_MODERATE)
        policy.currentStatus = { live.get() }
        assertFalse(policy.onListenerStatus(ThermalInferencePolicy.STATUS_LIGHT))
        assertFalse(policy.sampleAtClause())
        assertEquals(ThermalInferencePolicy.COOL_THREADS, policy.snapshot().numThreads)
        assertFalse(policy.snapshot().prefetchEnabled)
        // The hot re-read cancelled the pending restore. A cool re-read with no new
        // listener event is a single sample, not a confirmation.
        live.set(ThermalInferencePolicy.STATUS_LIGHT)
        assertFalse(policy.sampleAtClause())
        assertEquals(ThermalInferencePolicy.COOL_THREADS, policy.snapshot().numThreads)
    }

    @Test fun lightModerateListenerFlappingDoesNotRebuild() {
        val policy = hotPolicy()
        repeat(4) {
            assertFalse(policy.onListenerStatus(ThermalInferencePolicy.STATUS_LIGHT))
            assertFalse(policy.onListenerStatus(ThermalInferencePolicy.STATUS_MODERATE))
        }
        assertEquals(ThermalInferencePolicy.COOL_THREADS, policy.snapshot().numThreads)
        assertFalse(policy.snapshot().prefetchEnabled)
    }

    @Test fun initialModerateAppliesImmediately() {
        val policy = ThermalInferencePolicy()
        policy.applyInitial(ThermalInferencePolicy.STATUS_MODERATE)
        assertEquals(ThermalInferencePolicy.COOL_THREADS, policy.snapshot().numThreads)
        assertFalse(policy.snapshot().prefetchEnabled)
        assertFalse(policy.onListenerStatus(ThermalInferencePolicy.STATUS_MODERATE))
        assertEquals(ThermalInferencePolicy.COOL_THREADS, policy.snapshot().numThreads)
    }

    @Test fun apiBelow29StaysAtTwoThreadsWithPrefetchOn() {
        assertFalse(DeviceThermalMonitor.listens(28))
        assertTrue(DeviceThermalMonitor.listens(29))
        val policy = ThermalInferencePolicy()
        assertFalse(policy.sampleAtClause())
        val snap = policy.snapshot()
        assertEquals(2, snap.numThreads)
        assertTrue(snap.prefetchEnabled)
        assertFalse(snap.throttled)
    }

    private fun hotPolicy(): ThermalInferencePolicy {
        val policy = ThermalInferencePolicy()
        check(policy.onListenerStatus(ThermalInferencePolicy.STATUS_MODERATE))
        check(policy.snapshot().numThreads == ThermalInferencePolicy.COOL_THREADS)
        check(!policy.snapshot().prefetchEnabled)
        return policy
    }
}
