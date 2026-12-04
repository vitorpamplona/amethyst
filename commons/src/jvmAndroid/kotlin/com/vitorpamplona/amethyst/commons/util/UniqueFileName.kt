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

import java.io.File

/**
 * A file named after [fileName] in [directory] that doesn't exist yet: `name.ext`, else
 * `name (1).ext`, `name (2).ext` and so on, so saving a download never overwrites a file the
 * user already has (two notes can share a file name). A name that is empty or a path step
 * (`.`, `..`) becomes [fallbackName].
 */
fun uniqueFileIn(
    directory: File,
    fileName: String,
    fallbackName: String = "download",
): File {
    val safe = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
    val name = if (safe.isEmpty() || safe == "." || safe == "..") fallbackName else safe
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val extension = if (dot > 0) name.substring(dot) else ""

    var candidate = File(directory, name)
    var copy = 1
    while (candidate.exists()) {
        candidate = File(directory, "$base ($copy)$extension")
        copy++
    }
    return candidate
}
