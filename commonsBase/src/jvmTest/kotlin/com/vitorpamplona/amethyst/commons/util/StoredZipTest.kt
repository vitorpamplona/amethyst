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
package com.vitorpamplona.amethyst.commons.util

import java.io.ByteArrayInputStream
import java.util.zip.CRC32
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The zip iOS shares (the relay settings export) read back by the JVM's own reader. */
class StoredZipTest {
    @Test
    fun javasReaderOpensItWithEveryEntryIntact() {
        val files =
            listOf(
                "nip65_relays.json" to "[\n  \"wss://relay.example\"\n]",
                "dm_relays.json" to "[]",
                "ünïcode name.json" to "{\"emoji\":\"😀\"}",
            )

        val zip = storedZip(files.map { it.first to it.second.encodeToByteArray() })

        val read = mutableListOf<Pair<String, String>>()
        ZipInputStream(ByteArrayInputStream(zip)).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                read += entry.name to input.readBytes().decodeToString()
            }
            assertNull(input.nextEntry)
        }
        assertEquals(files, read)
    }

    @Test
    fun anEmptyArchiveIsStillAZip() {
        ZipInputStream(ByteArrayInputStream(storedZip(emptyList()))).use { assertNull(it.nextEntry) }
    }

    @Test
    fun crcMatchesTheJvms() {
        listOf("", "a", "The quick brown fox jumps over the lazy dog", "x".repeat(10_000)).forEach { text ->
            val bytes = text.encodeToByteArray()
            val jvm = CRC32().apply { update(bytes) }.value.toInt()
            assertEquals(jvm, crc32(bytes), "CRC of a ${bytes.size}-byte input")
        }
    }
}
