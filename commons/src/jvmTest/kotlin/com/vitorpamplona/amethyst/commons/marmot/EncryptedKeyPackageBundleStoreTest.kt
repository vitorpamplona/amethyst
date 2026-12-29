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
package com.vitorpamplona.amethyst.commons.marmot

import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

class EncryptedKeyPackageBundleStoreTest {
    @Test
    fun aFileThatDoesNotOpenIsKeptAside() =
        runBlocking {
            val root = Files.createTempDirectory("keypackages").toFile()
            val state = File(root, "marmot_keypackages/state")
            state.parentFile.mkdirs()
            val damaged = ByteArray(64) { it.toByte() }
            state.writeBytes(damaged)

            val store = EncryptedKeyPackageBundleStore(root.toOkioPath())
            assertNull(store.load())
            store.save(byteArrayOf(1))
            store.save(byteArrayOf(2))

            assertContentEquals(damaged, File(state.parentFile, "state.unreadable-1").readBytes())
            assertContentEquals(byteArrayOf(2), EncryptedKeyPackageBundleStore(root.toOkioPath()).load())
            assertContentEquals(listOf("state", "state.unreadable-1"), state.parentFile.list()?.sorted())
        }
}
