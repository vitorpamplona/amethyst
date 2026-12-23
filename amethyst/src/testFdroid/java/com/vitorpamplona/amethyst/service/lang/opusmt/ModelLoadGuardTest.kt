/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.service.lang.opusmt

import com.vitorpamplona.amethyst.service.lang.TranslationModelUnavailableException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ModelLoadGuardTest {
    private class Native(
        val name: String,
        val closed: MutableList<String>,
    ) : AutoCloseable {
        override fun close() {
            closed.add(name)
        }
    }

    @Test
    fun `a failed load closes what was already opened, newest first`() {
        val closed = mutableListOf<String>()
        assertThrows(IOException::class.java) {
            OpenedResources.build { opened ->
                opened.add(Native("options", closed))
                opened.add(Native("encoder", closed))
                throw IOException("truncated decoder")
            }
        }
        assertEquals(listOf("encoder", "options"), closed)
    }

    @Test
    fun `a successful load closes nothing`() {
        val closed = mutableListOf<String>()
        val built =
            OpenedResources.build { opened ->
                opened.add(Native("options", closed))
                opened.add(Native("encoder", closed))
            }
        assertEquals("encoder", built.name)
        assertTrue(closed.isEmpty())
    }

    @Test
    fun `a close that throws is kept as suppressed`() {
        val error =
            assertThrows(IllegalStateException::class.java) {
                OpenedResources.build { opened ->
                    opened.add(AutoCloseable { throw IOException("close failed") })
                    throw IllegalStateException("load failed")
                }
            }
        assertEquals("close failed", error.suppressed.single().message)
    }

    @Test
    fun `a model that fails to load is deleted once and not retried`() {
        val deleted = mutableListOf<String>()
        val guard = ModelLoadGuard(delete = { deleted.add(it) }, cooldownMs = 1000, clock = { 0L })
        var attempts = 0
        val open = {
            attempts++
            throw IOException("decoder truncated")
        }

        assertThrows(IOException::class.java) { guard.load("opus-mt-es-en", open) }
        repeat(30) {
            assertThrows(TranslationModelUnavailableException::class.java) { guard.load("opus-mt-es-en", open) }
        }
        assertEquals(1, attempts)
        assertEquals(listOf("opus-mt-es-en"), deleted)
        assertTrue(guard.isSuspended("opus-mt-es-en"))
        assertFalse(guard.isSuspended("opus-mt-fr-en"))
    }

    @Test
    fun `the model is tried again after the cooldown`() {
        var now = 0L
        val guard = ModelLoadGuard(delete = {}, cooldownMs = 1000, clock = { now })
        assertThrows(IOException::class.java) { guard.load<Unit>("m") { throw IOException("bad") } }
        now = 999
        assertTrue(guard.isSuspended("m"))
        now = 1000
        assertEquals("loaded", guard.load("m") { "loaded" })
    }

    @Test
    fun `a runtime that can't load keeps the files`() {
        val deleted = mutableListOf<String>()
        val guard = ModelLoadGuard(delete = { deleted.add(it) }, clock = { 0L })
        assertThrows(UnsatisfiedLinkError::class.java) { guard.load<Unit>("m") { throw UnsatisfiedLinkError("no onnxruntime") } }
        assertTrue(deleted.isEmpty())
        assertTrue(guard.isSuspended("m"))
    }
}
