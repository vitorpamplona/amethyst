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
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a killed run leaves of its account folder, which may hold secrets, goes with the next run. */
class OneOffFolderTest {
    private val temp = Files.createTempDirectory("one-off-folders").toFile()

    @AfterTest
    fun teardown() {
        temp.deleteRecursively()
    }

    private fun folder(
        name: String,
        lockAgeMs: Long?,
    ): File {
        val folder = File(temp, name)
        assertTrue(File(folder, "app").mkdirs())
        File(folder, "app/secret.key").writeText("secret")
        if (lockAgeMs != null) File(folder, "in-use").apply { writeText("") }.setLastModified(System.currentTimeMillis() - lockAgeMs)
        return folder
    }

    @Test
    fun onlyWhatADeadRunLeftIsDeleted() {
        val dead = folder("amy-1", HOUR)
        val starting = folder("amy-2", 0)
        val someoneElses = folder("amy-3", lockAgeMs = null)
        val otherName = folder("amy-serve4", HOUR)
        val target = folder("elsewhere", HOUR)
        val link = File(temp, "amy-5").toPath()
        Files.createSymbolicLink(link, target.toPath())
        Files.createSymbolicLink(File(dead, "link").toPath(), target.toPath())

        OneOffFolder.sweep(temp)

        assertFalse(dead.exists())
        assertTrue(starting.exists() && someoneElses.exists() && otherName.exists() && Files.isSymbolicLink(link))
        assertTrue(File(target, "app/secret.key").exists(), "a link is not followed")
        assertEquals(5, temp.list().orEmpty().size, "the sweep leaves nothing of its own: ${temp.list()?.toList()}")
    }

    @Test
    fun aFolderAnotherProcessHoldsStays() {
        val held = folder("amy-1", HOUR)
        val lock = File(held, "in-use")
        val code = "import fcntl,sys,time; f=open(sys.argv[1],'r+'); fcntl.lockf(f,fcntl.LOCK_EX); print('held',flush=True); time.sleep(60)"
        val holder =
            try {
                ProcessBuilder("python3", "-c", code, lock.path).start()
            } catch (e: IOException) {
                return // No Python here: the rule is covered wherever there is one, CI included.
            }
        try {
            assertEquals("held", holder.inputStream.bufferedReader().readLine())
            assertTrue(lock.setLastModified(System.currentTimeMillis() - HOUR))
            OneOffFolder.sweep(temp)
            assertTrue(held.exists())
        } finally {
            holder.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
        }
        OneOffFolder.sweep(temp)
        assertFalse(held.exists(), "its lock went with the process")
    }

    @Test
    fun aRunKeepsItsOwnFolderUntilItCloses() {
        val own = OneOffFolder()
        assertTrue(File(own.dir, "in-use").setLastModified(System.currentTimeMillis() - HOUR))
        OneOffFolder.sweep()
        assertTrue(own.dir.exists())
        own.close()
        assertFalse(own.dir.exists())
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
