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
package com.vitorpamplona.amethyst.cli

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeLibraryTest {
    private val home: File = Files.createTempDirectory("amy-native").toFile()

    @AfterTest
    fun cleanUp() {
        home.deleteRecursively()
    }

    /** The paths against the jars amy ships: a dependency that renames or drops a build shows up here. */
    @Test
    fun knowsWhichPlatformsHaveALibrary() {
        for ((os, arch) in listOf("Linux" to "amd64", "Linux" to "aarch64", "Mac OS X" to "aarch64", "Windows 11" to "amd64")) {
            NativeLibrary.entries.forEach { assertTrue(it.isBundled(os, arch), "$it on $os/$arch") }
        }
        assertFalse(NativeLibrary.SQLITE.isBundled("Mac OS X", "x86_64"))
        assertTrue(NativeLibrary.SECP256K1.isBundled("Mac OS X", "x86_64"))
        for ((os, arch) in listOf("Windows 11" to "aarch64", "FreeBSD" to "amd64", "Linux" to "riscv64")) {
            NativeLibrary.entries.forEach { assertFalse(it.isBundled(os, arch), "$it on $os/$arch") }
        }
    }

    /** As Java reports it: the first use, then every later one. */
    private fun failures(root: Throwable): List<LinkageError> =
        listOf(
            ExceptionInInitializerError(root),
            NoClassDefFoundError("Could not initialize class fr.acinq.secp256k1.Secp256k1").apply { initCause(root) },
        )

    @Test
    fun aMissingLibraryNamesThePlatformAndABrokenOneTheReason() {
        val root = IllegalStateException("no native library").apply { stackTrace = arrayOf(StackTraceElement("fr.acinq.secp256k1.jni.NativeSecp256k1", "init", null, 1)) }
        for (failure in failures(root)) {
            assertEquals("unsupported_platform" to "secp256k1 has no build for ${NativeLibrary.platform()}", NativeLibrary.describe(failure) { false })
            val (code, detail) = NativeLibrary.describe(failure) { true }
            assertEquals("native_load_failed", code)
            assertContains(detail, "no native library")
            assertContains(detail, System.getProperty("java.io.tmpdir"))
        }
    }

    @Test
    fun aMissingClassIsNotAPlatformProblem() {
        val missing = NoClassDefFoundError("java/lang/management/ManagementFactory").apply { initCause(ClassNotFoundException("java.lang.management.ManagementFactory")) }
        val (code, detail) = NativeLibrary.describe(missing) { false }
        assertEquals("runtime", code)
        assertContains(detail, "java.lang.management.ManagementFactory")
    }

    @Test
    fun filesStandInForSqliteOnlyWhereItHasNoBuild() {
        val db = File(home, "events.db")

        fun backend(
            setting: String?,
            hasSqlite: Boolean,
        ) = StoreFactory.backend(db, setting, hasSqlite)
        assertEquals(StoreBackend.SQLITE, backend(null, true))
        assertFailsWith<BadArgs> { backend("typo", true) }
        assertFailsWith<BadArgs> { backend("typo", false) }
        assertEquals(StoreBackend.SQLITE, backend("", true))
        assertEquals(StoreBackend.MEMORY, backend("memory", true))
        assertEquals(StoreBackend.FS, backend(" FS ", true))
        assertEquals(StoreBackend.FS, backend(null, false))
        assertEquals(StoreBackend.FS, backend("fs", false))
        assertFailsWith<UnsupportedPlatform> { backend("sqlite", false) }
        assertFailsWith<UnsupportedPlatform> { backend("memory", false) }

        // Never an empty store beside one this machine can't read, unless asked for.
        db.writeText("x")
        assertFailsWith<UnsupportedPlatform> { backend(null, false) }
        assertEquals(StoreBackend.FS, backend("fs", false))
    }

    @Test
    fun aDamagedArgumentIsRefusedOnlyWhereJavaDamagedIt() {
        val damaged = arrayOf("event", "--content", "p\uFFFD\uFFFDo")
        assertContains(assertFailsWith<BadArgs> { rejectDamagedArguments(damaged, "ANSI_X3.4-1968") }.message.orEmpty(), "argument 3")
        rejectDamagedArguments(damaged, "UTF-8")
        rejectDamagedArguments(arrayOf("event", "--content", "p\u00E3o"), "ISO-8859-1")
    }
}
