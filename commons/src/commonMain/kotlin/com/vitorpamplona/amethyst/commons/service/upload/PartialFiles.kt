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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import okio.IOException
import okio.Path

/**
 * The files and directories that are still being written and mean nothing until they are whole. Whoever
 * writes one deletes it in a `finally`, which never runs when the process is told to stop: a program
 * that ends on Ctrl-C calls [deleteAll] of [shared] from its shutdown hook.
 */
class PartialFiles {
    /** Null once [deleteAll] ran: the process is ending, and nothing new may be started. */
    private val open = MutableStateFlow<Set<Path>?>(emptySet())

    /** Call before [path] is created. Throws when the process is already ending. */
    fun track(path: Path) {
        if (open.getAndUpdate { it?.plus(path) } == null) throw IOException("stopping: $path is not started")
    }

    /** [path] is finished or gone. */
    fun forget(path: Path) {
        val _ = open.getAndUpdate { it?.minus(path) }
    }

    /** Deletes what is unfinished, and refuses anything new. */
    fun deleteAll() {
        // A directory can get one more file from a thread that has not noticed yet.
        open.getAndUpdate { null }?.forEach { path -> repeat(DELETE_ATTEMPTS) { if (platformFileSystem.exists(path)) platformFileSystem.deleteRecursivelyQuietly(path) } }
    }

    companion object {
        private const val DELETE_ATTEMPTS = 5

        /** The ones of this process. */
        val shared = PartialFiles()
    }
}
