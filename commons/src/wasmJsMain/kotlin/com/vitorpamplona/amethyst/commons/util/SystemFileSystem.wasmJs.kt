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

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

private const val TEMP_DIRECTORY = "/tmp"

internal val inMemoryFileSystem: InMemoryFileSystem =
    InMemoryFileSystem(checkAccess = PersistentFiles::requireOpen).apply {
        createDirectory(TEMP_DIRECTORY.toPath())
        createDirectory(PersistentFiles.cacheDirectory)
    }

/**
 * A browser has no file system: files live in this page's memory. [PersistentFiles] loads them from
 * IndexedDB and writes them back there, except those under [platformTempDirectory] and
 * [PersistentFiles.cacheDirectory], which are gone when the page closes.
 */
actual val platformFileSystem: FileSystem get() = inMemoryFileSystem

actual val platformTempDirectory: Path get() = TEMP_DIRECTORY.toPath()

/** Whether the file or directory at [path], which is absolute, outlives the page. */
internal fun isPersisted(path: Path): Boolean {
    val top = path.segments.firstOrNull() ?: return false
    return top != TEMP_DIRECTORY.drop(1) && top != PersistentFiles.cacheDirectory.name
}
