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
package com.vitorpamplona.amethyst.commons.model.nipB7Blossom

import com.vitorpamplona.quartz.utils.Rfc3986

/**
 * Edits to a kind 10063 server list, whose order is the upload and fallback priority, as the Media
 * Servers screen and `amy blossom servers` make them. Pure: [BlossomServerListState] signs the result.
 */
object BlossomServerListEdits {
    /** The spelling the list keeps of a typed address, or the text itself when it is no URL. */
    fun normalize(serverUrl: String): String =
        try {
            Rfc3986.normalize(serverUrl.trim())
        } catch (e: Exception) {
            serverUrl
        }

    /** [current] and, after it, whichever of [added] it does not name yet. */
    fun add(
        current: List<String>,
        added: List<String>,
    ): List<String> {
        val known = current.mapTo(HashSet(), ::key)
        return current + added.map(::normalize).filter { known.add(key(it)) }
    }

    /** [current] without [removed], however either spells it: a list another client wrote may lack the final slash. */
    fun remove(
        current: List<String>,
        removed: List<String>,
    ): List<String> {
        val gone = removed.mapTo(HashSet(), ::key)
        return current.filterNot { key(it) in gone }
    }

    /** What two spellings of one server have in common. */
    fun key(serverUrl: String): String = normalize(serverUrl).removeSuffix("/")
}
