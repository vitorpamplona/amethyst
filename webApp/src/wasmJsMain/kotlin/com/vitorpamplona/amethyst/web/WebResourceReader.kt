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
package com.vitorpamplona.amethyst.web

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.ResourceReader

/**
 * Keeps each language's file in memory once read, for the plurals (other strings come from
 * [readStringsAhead]). The library's own reader ([files]) goes back to the browser's cache for every
 * one and copies the whole file (800 KB) each time, one after the other.
 */
@OptIn(ExperimentalResourceApi::class)
internal class WebResourceReader(
    private val files: ResourceReader,
) : ResourceReader {
    private val strings = HashMap<String, ByteArray>()
    private val loading = Mutex()

    override suspend fun read(path: String): ByteArray = files.read(path)

    /** Only strings are read in parts: every one of a language is a part of one file. */
    override suspend fun readPart(
        path: String,
        offset: Long,
        size: Long,
    ): ByteArray {
        val language = strings[path] ?: loading.withLock { strings.getOrPut(path) { files.read(path) } }
        return language.copyOfRange(offset.toInt(), (offset + size).toInt())
    }

    override fun getUri(path: String): String = files.getUri(path)
}
