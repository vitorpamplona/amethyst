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
package com.vitorpamplona.amethyst.commons.nip34Git.pr

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock

/**
 * The files of a change the user marked viewed while going through it, by the item and the commit
 * they read: a new version of the change starts over, as on a forge. Kept in memory for the
 * session, so leaving the changes screen and coming back keeps the place.
 */
object GitViewedFiles {
    private const val MAX = 16

    // In insertion order, a read moving its key to the end: the first key is the least recently used.
    private val viewed = LinkedHashMap<String, Set<String>>(MAX)
    private val lock = KmpLock()

    private fun key(
        itemId: String,
        commit: String?,
    ) = "$itemId@${commit.orEmpty()}"

    /** The paths marked viewed in [itemId] read at [commit]. */
    fun get(
        itemId: String,
        commit: String?,
    ): Set<String> =
        lock.withLock {
            val key = key(itemId, commit)
            viewed.remove(key)?.also { viewed[key] = it }.orEmpty()
        }

    fun put(
        itemId: String,
        commit: String?,
        paths: Set<String>,
    ) = lock.withLock {
        val key = key(itemId, commit)
        viewed.remove(key)
        viewed[key] = paths
        while (viewed.size > MAX) viewed.remove(viewed.keys.first())
    }
}
