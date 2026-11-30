// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.tts.engines.OwnerVoiceEngine
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class SherpaJniTest {

    @Test fun skipsLoadOn32BitAbis() {
        val loads = AtomicInteger(0)
        val jni = SherpaJni(arrayOf("armeabi-v7a", "armeabi")) { loads.incrementAndGet() }
        val status = jni.status()
        assertInstanceOf(SherpaJni.Status.Unavailable::class.java, status)
        assertTrue((status as SherpaJni.Status.Unavailable).reason.contains("armeabi-v7a"))
        assertFalse(jni.isAvailable())
        assertEquals(0, loads.get())
        jni.status()
        assertEquals(0, loads.get())
    }

    @Test fun treatsEmptyAbiListAsUnavailable() {
        val loads = AtomicInteger(0)
        val jni = SherpaJni(emptyArray()) { loads.incrementAndGet() }
        assertFalse(jni.isAvailable())
        assertEquals(0, loads.get())
    }

    @Test fun loadsOnceWhenAShippedAbiIsPresent() {
        val loads = AtomicInteger(0)
        val jni = SherpaJni(arrayOf("arm64-v8a", "armeabi-v7a")) { loads.incrementAndGet() }
        assertTrue(jni.isAvailable())
        assertEquals(SherpaJni.Status.Ready, jni.status())
        jni.status()
        assertEquals(1, loads.get())
    }

    @Test fun acceptsX86_64() {
        val jni = SherpaJni(arrayOf("x86_64")) { }
        assertTrue(jni.isAvailable())
    }

    @Test fun cachesUnsatisfiedLinkErrorAsUnavailable() {
        val loads = AtomicInteger(0)
        val jni = SherpaJni(arrayOf("arm64-v8a")) {
            loads.incrementAndGet()
            throw UnsatisfiedLinkError("dlopen failed library not found")
        }
        val status = jni.status()
        assertInstanceOf(SherpaJni.Status.Unavailable::class.java, status)
        assertTrue((status as SherpaJni.Status.Unavailable).reason.contains("library not found"))
        assertFalse(jni.isAvailable())
        assertEquals(1, loads.get())
        jni.status()
        assertEquals(1, loads.get())
    }

    @Test fun ownerVoiceIsUnavailableOn32BitWithoutLoading() = runTest {
        val loads = AtomicInteger(0)
        val jni = SherpaJni(arrayOf("armeabi-v7a")) { loads.incrementAndGet() }
        val engine = OwnerVoiceEngine(modelDir = File("/tmp/not-a-workspace-model"), sherpaJni = jni)
        assertFalse(engine.isAvailable())
        assertEquals(0, loads.get())
        val ex = assertThrows<EngineUnavailableException> {
            engine.speak(SpeechRequest("u", "hello")).toList()
        }
        assertTrue(ex.message!!.contains("ABI"))
        assertEquals(0, loads.get())
    }

    @Test fun ownerVoiceStaysUnavailableWhenJniLoadsButModelIsUnwired() = runTest {
        val jni = SherpaJni(arrayOf("arm64-v8a")) { }
        val engine = OwnerVoiceEngine(modelDir = File("models"), sherpaJni = jni)
        assertFalse(engine.isAvailable())
        val ex = assertThrows<EngineUnavailableException> {
            engine.speak(SpeechRequest("u", "hello")).toList()
        }
        assertTrue(ex.message!!.contains("not wired yet"))
    }
}
