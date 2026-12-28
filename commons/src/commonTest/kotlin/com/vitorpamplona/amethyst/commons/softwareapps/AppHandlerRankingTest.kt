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
package com.vitorpamplona.amethyst.commons.softwareapps

import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppHandlerRankingTest {
    private val friend = "a".repeat(64)
    private val stranger = "b".repeat(64)

    private fun app(
        dTag: String,
        author: String,
        at: Long,
        name: String?,
    ) = AppDefinitionEvent(dTag.padStart(64, '0'), author, at, arrayOf(arrayOf("d", dTag)), if (name == null) "{}" else "{\"name\":\"$name\"}", "")

    @Test
    fun recommendedThenFollowedThenNewest() {
        val old = app("1", stranger, 1, "Old")
        val new = app("2", stranger, 9, "New")
        val followed = app("3", friend, 2, "Friend")
        val mine = app("4", stranger, 0, null)
        val unnamed = app("5", friend, 9, null)
        val ranked = listOf(old, new, followed, mine, unnamed).rankAppHandlers(setOf(mine.address()), setOf(friend)) { it }
        assertEquals(listOf(mine, followed, new, old), ranked)
    }

    @Test
    fun aNameMatchesInAnyCase() {
        assertTrue(app("1", friend, 1, "Amethyst").matchesAppName(" ame"))
        assertTrue(app("1", friend, 1, null).matchesAppName(""))
        assertFalse(app("1", friend, 1, null).matchesAppName("ame"))
    }
}
