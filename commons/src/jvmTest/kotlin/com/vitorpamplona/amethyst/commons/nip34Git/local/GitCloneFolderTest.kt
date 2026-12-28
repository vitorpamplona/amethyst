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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import org.junit.Assume.assumeTrue
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GitCloneFolderTest {
    // One folder down, so that a link to `..` stays inside.
    private val scratch: File = Files.createTempDirectory("amethyst-clone-folder").toFile()
    private val box = File(scratch, "box").apply { mkdirs() }
    private val victim = File(box, "victim/notes").apply { parentFile.mkdirs() }.apply { writeText("mine") }

    @AfterTest
    fun cleanUp() {
        listOf("dst/sibling", "dst/parent").forEach { Files.deleteIfExists(File(box, it).toPath()) }
        assertTrue(scratch.deleteRecursively())
    }

    private fun fill(dir: File) {
        File(dir, ".git/objects").mkdirs()
        File(dir, ".git/HEAD").writeText("ref: refs/heads/main")
        Files.createSymbolicLink(File(dir, "sibling").toPath(), File("../victim").toPath())
        Files.createSymbolicLink(File(dir, "parent").toPath(), File("..").toPath())
    }

    @Test
    fun undoingDeletesTheLinksAndNotWhatTheyPointAt() {
        val folder = GitCloneFolder.open(File(box, "dst"), LocalGit())
        fill(folder.dir)
        assertTrue(folder.undo())
        assertFalse(folder.dir.exists())
        assertEquals("mine", victim.readText())
    }

    @Test
    fun whatWasThereBeforeStays() {
        val dir = File(box, "dst").apply { mkdirs() }
        File(dir, "before").writeText("mine")
        val folder = GitCloneFolder.open(dir, LocalGit())
        fill(dir)
        assertTrue(folder.undo())
        assertEquals(listOf("before"), dir.list()?.toList())
        assertEquals("mine", victim.readText())
    }

    /** As git leaves the files of its object store, which Windows then refuses to delete. */
    @Test
    fun undoingDeletesReadOnlyFiles() {
        val folder = GitCloneFolder.open(File(box, "dst"), LocalGit())
        fill(folder.dir)
        assertTrue(File(folder.dir, ".git/objects/pack").apply { writeText("1") }.setReadOnly())
        assertTrue(folder.undo())
        assertFalse(folder.dir.exists())
    }

    @Test
    fun aCloneThatIsKeptIsNotUndone() {
        val folder = GitCloneFolder.open(File(box, "dst"), LocalGit())
        File(folder.dir, "a").writeText("1")
        folder.keep()
        assertTrue(folder.undo())
        assertTrue(File(folder.dir, "a").exists())
    }

    @Test
    fun aStoppedGitWritesNoMore() {
        assumeTrue("Windows can't run the shell script that stands in for git", File.separatorChar == '/')
        val program =
            File(scratch, "slow-git").apply {
                writeText("#!/bin/sh\n[ \"$1\" = --version ] && { echo git version 2.40.0; exit; }\nsleep 30 &\nwait\necho late > late\n")
                assertTrue(setExecutable(true))
            }
        val git = LocalGit(program.path)
        var output: GitOutput? = null
        val running = thread { output = git.run(box, "fetch") }
        // Until the fetch is there to be stopped; it never will be when it could not start. Not just any run
        // of the program: stopping the `--version` check that comes first fails the run before the fetch.
        while (running.isAlive &&
            ProcessHandle.current().descendants().noneMatch {
                val commandLine = it.info().commandLine().orElse("")
                commandLine.contains(program.path) && commandLine.endsWith(" fetch")
            }
        ) {
            Thread.sleep(10)
        }
        git.stop()
        running.join(5_000)
        assertFalse(running.isAlive)
        assertFalse(output?.ok ?: true)
        assertFalse(File(box, "late").exists())
        assertFailsWith<IOException> { git.run(box, "status") }
    }
}
