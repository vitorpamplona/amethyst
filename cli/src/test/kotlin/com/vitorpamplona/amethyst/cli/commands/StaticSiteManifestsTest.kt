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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which files `unpublish --delete-blobs` must leave: any that something else of the account's still names. */
class StaticSiteManifestsTest {
    private val hashes = ('0'..'9').map { "$it".repeat(64) }

    private fun manifest(
        kind: Int,
        d: String?,
        createdAt: Long,
        vararg tags: Array<String>,
    ): Event = EventFactory.create("$createdAt".padStart(64, '0'), "a".repeat(64), createdAt, kind, listOfNotNull(d?.let { arrayOf("d", it) }).toTypedArray() + tags, "", "")

    private fun path(hash: String) = arrayOf("path", "/$hash", hash)

    @Test
    fun snapshotsAndTheOtherProtocolKeepTheirFiles() {
        val blog = manifest(35128, "blog", 10, path(hashes[0]), path(hashes[1]))
        val others =
            listOf(
                manifest(35128, "blog", 5, path(hashes[2])),
                manifest(5128, null, 6, path(hashes[3])),
                manifest(15128, null, 7, path(hashes[4])),
                manifest(35129, "blog", 8, arrayOf("x", hashes[5]), arrayOf("icon", hashes[6], "image/png")),
                manifest(5129, null, 9, arrayOf("x", hashes[7])),
            )
        assertEquals(setOf(3, 4, 5, 6, 7).map { hashes[it] }.toSet(), StaticSiteManifests.filesInUse(others + blog, blog))
    }

    @Test
    fun onlyTheNewestVersionOfAnotherSiteCounts() {
        val blog = manifest(35128, "blog", 10, path(hashes[0]))
        val shop = listOf(manifest(35128, "shop", 1, path(hashes[0])), manifest(35128, "shop", 2, path(hashes[1])))
        assertEquals(setOf(hashes[1]), StaticSiteManifests.filesInUse(shop + blog, blog))
    }
}
