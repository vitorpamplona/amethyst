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
package com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis

import com.vitorpamplona.amethyst.commons.util.storedZip
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The web's zip reader, on archives java.util.zip wrote, against the JVM's reader. */
class KotlinEmojiArchiveTest {
    private val jvmDir: File = Files.createTempDirectory("emoji-archive-jvm").toFile()
    private val commonDir: File = Files.createTempDirectory("emoji-archive-common").toFile()

    @AfterTest
    fun cleanUp() {
        assertTrue(jvmDir.deleteRecursively())
        assertTrue(commonDir.deleteRecursively())
    }

    private suspend fun read(zip: ByteArray) = extractEmojiArchive(zip, FileSystem.SYSTEM, commonDir.toOkioPath())

    private suspend fun assertRefused(zip: ByteArray) {
        assertFailsWith<IllegalArgumentException> { read(zip) }
        assertEquals(0, commonDir.listFiles()!!.size, "left files behind")
    }

    private suspend fun assertSameAsJvm(zip: ByteArray): ExtractedEmojiArchive {
        val expected = extractEmojiArchive(ByteArrayInputStream(zip), jvmDir)
        val actual = read(zip)
        assertEquals(expected.files.map { it.fileName }, actual.files.map { it.fileName })
        assertEquals(expected.tooLarge, actual.tooLarge)
        assertEquals(expected.truncated, actual.truncated)
        expected.files.zip(actual.files).forEach { (a, b) -> assertContentEquals(a.path.toFile().readBytes(), b.path.toFile().readBytes(), a.fileName) }
        assertEquals(expected.files.size, commonDir.listFiles()!!.size)
        return actual
    }

    private fun zip(build: ZipOutputStream.() -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use(build)
        return out.toByteArray()
    }

    private fun ZipOutputStream.add(
        name: String,
        bytes: ByteArray?,
        stored: Boolean = false,
    ) {
        val entry = ZipEntry(name)
        if (stored && bytes != null) {
            entry.method = ZipEntry.STORED
            entry.size = bytes.size.toLong()
            entry.crc = CRC32().apply { update(bytes) }.value
        }
        putNextEntry(entry)
        bytes?.let { write(it) }
        closeEntry()
    }

    /** Where [bytes] first has the four bytes of the little-endian [signature]. */
    private fun indexOf(
        bytes: ByteArray,
        signature: Int,
    ) = (0..bytes.size - 4).first { at -> (0..3).all { bytes[at + it] == (signature ushr (8 * it)).toByte() } }

    @Test
    fun readsWhatTheJvmReads() =
        runTest {
            val text = "a line that compresses well\n".repeat(5_000).encodeToByteArray()
            val archive =
                zip {
                    setComment("made by a test")
                    add("pack/", null)
                    add("pack/random.png", Random(1).nextBytes(200_000))
                    add("pack/text.svg", text)
                    add("pack/stored.gif", Random(2).nextBytes(70_000), stored = true)
                    add("pack/empty.webp", ByteArray(0))
                    add("pack/readme.txt", text)
                    add("__MACOSX/pack/._random.png", byteArrayOf(4))
                    add("pack/.hidden.png", byteArrayOf(5))
                    add("..\\..\\windows.PNG", byteArrayOf(6))
                    add("../../etc/up.png", byteArrayOf(7))
                    add("party \uD83E\uDD9C.jpeg", byteArrayOf(8, 9))
                    add("other/random.png", byteArrayOf(10))
                }
            val result = assertSameAsJvm(archive)
            assertEquals(8, result.files.size)
            assertTrue(result.files.all { it.path.parent == commonDir.toOkioPath() })
        }

    @Test
    fun readsEveryCompressionLevel() =
        runTest {
            val random = Random(3)
            val mixed = ByteArray(300_000) { if (it % 7 < 4) (it / 512).toByte() else random.nextInt().toByte() }
            for (level in Deflater.NO_COMPRESSION..Deflater.BEST_COMPRESSION) {
                val result =
                    read(
                        zip {
                            setLevel(level)
                            add("e.png", mixed)
                        },
                    )
                assertContentEquals(
                    mixed,
                    result.files
                        .single()
                        .path
                        .toFile()
                        .readBytes(),
                    "level $level",
                )
            }
        }

    @Test
    fun readsAnEmptyArchiveAndOneWeWrote() =
        runTest {
            assertTrue(assertSameAsJvm(storedZip(emptyList())).files.isEmpty())
            assertSameAsJvm(storedZip(listOf("a.png" to byteArrayOf(1), "b.txt" to byteArrayOf(2), "c.gif" to byteArrayOf(3))))
        }

    @Test
    fun setsOversizedImagesAside() =
        runTest {
            val limit = EmojiArchiveLimits.MAX_ENTRY_BYTES.toInt()
            val result =
                assertSameAsJvm(
                    zip {
                        setLevel(Deflater.BEST_SPEED)
                        add("big.png", ByteArray(limit + 1))
                        add("bigstored.png", ByteArray(limit + 1), stored = true)
                        add("justfits.png", ByteArray(limit))
                    },
                )
            assertEquals(listOf("big.png", "bigstored.png"), result.tooLarge)
        }

    @Test
    fun stopsAtTheImageLimit() =
        runTest {
            val images = EmojiArchiveLimits.MAX_IMAGES
            assertTrue(assertSameAsJvm(zip { repeat(images + 3) { add("e$it.png", byteArrayOf(1)) } }).truncated)
        }

    @Test
    fun refusesAZipBombOfImages() =
        runTest {
            val each = ByteArray((EmojiArchiveLimits.MAX_ENTRY_BYTES + 1).toInt())
            val count = (EmojiArchiveLimits.MAX_INFLATED_BYTES / each.size + 2).toInt()
            assertRefused(
                zip {
                    setLevel(Deflater.BEST_SPEED)
                    add("first.png", byteArrayOf(1))
                    repeat(count) { add("big$it.png", each) }
                },
            )
        }

    @Test
    fun refusesOverlappingEntries() =
        runTest {
            // Two directory entries whose data is the same bytes: the second's offset is set to the first's.
            val archive = zip { repeat(2) { add("$it.png", Random(4).nextBytes(10_000), stored = true) } }
            val first = indexOf(archive, 0x02014b50)
            val second = first + 46 + "0.png".length
            repeat(4) { archive[second + 42 + it] = 0 }
            // Both would still fit in the archive's size: make a third of the data disappear first.
            val directory = archive.copyOfRange(first, archive.size)
            val oneEntry = archive.copyOfRange(0, 30 + "0.png".length + 10_000)
            val overlapping = oneEntry + directory
            val end = overlapping.size - 22
            repeat(4) { overlapping[end + 16 + it] = (oneEntry.size ushr (8 * it)).toByte() }
            assertRefused(overlapping)
        }

    @Test
    fun refusesDamagedArchives() =
        runTest {
            val good =
                zip {
                    add("a.png", byteArrayOf(1, 2, 3))
                    add("b.png", Random(5).nextBytes(4096))
                }
            assertEquals(2, read(good).files.size)
            commonDir.listFiles()!!.forEach { assertTrue(it.delete()) }

            assertRefused(ByteArray(0))
            assertRefused("not a zip at all, only some text".encodeToByteArray())
            assertRefused(good.copyOf(good.size / 2))
            // A changed byte of b.png's data, which only its checksum gives away.
            assertRefused(good.copyOf().also { it[1_000] = (it[1_000] + 1).toByte() })
            // The first bytes gone: every offset points at the wrong place.
            assertRefused(good.copyOfRange(10, good.size))
        }

    @Test
    fun neverFailsWithAnythingElse() =
        runTest {
            val good =
                zip {
                    add("a.png", "abcabcabcabc".repeat(20).encodeToByteArray())
                    add("b.gif", Random(6).nextBytes(60), stored = true)
                }
            val random = Random(7)
            repeat(3_000) {
                val broken = good.copyOf()
                repeat(1 + random.nextInt(3)) { broken[random.nextInt(broken.size)] = random.nextInt().toByte() }
                try {
                    read(broken).files.forEach { assertTrue(it.path.toFile().delete()) }
                } catch (_: IllegalArgumentException) {
                    // Refused, as it should be.
                }
            }
            assertEquals(0, commonDir.listFiles()!!.size)
        }

    @Test
    fun refusesEncryptedOtherMethodsAndZip64() =
        runTest {
            val good = zip { add("a.png", byteArrayOf(1, 2, 3)) }
            val directory = indexOf(good, 0x02014b50)
            assertRefused(good.copyOf().also { it[directory + 8] = (it[directory + 8].toInt() or 1).toByte() })
            assertRefused(good.copyOf().also { it[directory + 10] = 14 })
            assertRefused(good.copyOf().also { bytes -> repeat(4) { bytes[directory + 20 + it] = -1 } })
            assertRefused(good.copyOf().also { bytes -> repeat(4) { bytes[bytes.size - 6 + it] = -1 } })
        }
}
