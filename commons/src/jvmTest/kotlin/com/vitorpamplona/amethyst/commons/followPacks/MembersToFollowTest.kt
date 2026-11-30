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
package com.vitorpamplona.amethyst.commons.followPacks

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MembersToFollowTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val c = "c".repeat(64)
    private val me = "d".repeat(64)

    @Test
    fun keepsPackOrderAndDropsTheFollowed() {
        assertEquals(listOf(b, c), membersToFollow(listOf(a, b, c), setOf(a), me))
    }

    @Test
    fun neverFollowsTheAccountItself() {
        assertEquals(listOf(a), membersToFollow(listOf(a, me), emptySet(), me))
    }

    @Test
    fun listsARepeatedMemberOnce() {
        assertEquals(listOf(a, b), membersToFollow(listOf(a, b, a), emptySet(), me))
    }

    @Test
    fun emptyOnceTheWholePackIsFollowed() {
        assertTrue(membersToFollow(listOf(a, me), setOf(a), me).isEmpty())
    }
}
