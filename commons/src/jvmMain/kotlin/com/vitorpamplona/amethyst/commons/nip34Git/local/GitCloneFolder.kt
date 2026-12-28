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

import com.vitorpamplona.amethyst.commons.util.deleteContentsQuietly
import com.vitorpamplona.amethyst.commons.util.deleteQuietly
import com.vitorpamplona.quartz.utils.Log
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * The folder a clone goes into. Unless [keep] is called, [undo] takes back what the clone put there
 * and nothing else: not what [dir] held before, and not what a link in the repository points at. A
 * program that is stopped (Ctrl-C) undoes it on its way out.
 */
class GitCloneFolder private constructor(
    val dir: File,
    private val isNew: Boolean,
    private val git: LocalGit,
) {
    private val path = dir.toOkioPath()
    private val before = FileSystem.SYSTEM.list(path).toSet()
    private var settled = false

    private val onExit =
        Thread({
            if (!isSettled()) {
                git.stop()
                undo()
            }
        }, "git-clone-undo")

    /** The clone is complete: it stays. */
    fun keep() {
        settle()
    }

    /** Deletes what the clone made; false when some of it is still there. */
    @Synchronized
    fun undo(): Boolean {
        if (!settle()) return true
        // okio reads a backslash in a folder's name as a separator, and would be deleting in another folder.
        if (path.toFile() != dir) return false
        letReadOnlyFilesGo(dir, except = before.mapTo(HashSet()) { it.toFile() })
        val emptied = FileSystem.SYSTEM.deleteContentsQuietly(path, except = before)
        return if (isNew) FileSystem.SYSTEM.deleteQuietly(path) && emptied else emptied
    }

    @Synchronized
    private fun isSettled() = settled

    /** False when it was settled before. */
    @Synchronized
    private fun settle(): Boolean {
        if (settled) return false
        settled = true
        try {
            Runtime.getRuntime().removeShutdownHook(onExit)
        } catch (_: IllegalStateException) {
            // Exiting already: the hook finds it settled.
        }
        return true
    }

    companion object {
        /** Makes [dir] when it isn't there; [git] is what will fill it. */
        fun open(
            dir: File,
            git: LocalGit,
        ): GitCloneFolder {
            val isNew = !dir.exists()
            if (isNew && !dir.mkdirs()) throw IOException("could not create $dir")
            return GitCloneFolder(dir, isNew, git).also { Runtime.getRuntime().addShutdownHook(it.onExit) }
        }
    }
}

/**
 * Git makes the files of its object store read-only, and Windows deletes no such file: clears the
 * mark under [dir], but for what is in [except]. Links are not followed. Elsewhere there is nothing to do.
 */
internal fun letReadOnlyFilesGo(
    dir: File,
    except: Set<File> = emptySet(),
) {
    if (File.separatorChar != '\\') return
    dir.listFiles().orEmpty().filter { it !in except }.forEach {
        val path = it.toPath()
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            letReadOnlyFilesGo(it)
        } else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && !it.canWrite() && !it.setWritable(true)) {
            Log.w("GitCloneFolder") { "could not make $it writable" }
        }
    }
}
