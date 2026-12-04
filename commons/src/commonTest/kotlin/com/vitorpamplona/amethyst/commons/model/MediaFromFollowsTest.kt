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
package com.vitorpamplona.amethyst.commons.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MediaFromFollowsTest {
    private val me = "01".repeat(32)
    private val friend = "aa".repeat(32)
    private val stranger = "bb".repeat(32)
    private val follows = setOf(friend)

    @Test
    fun offLetsEveryonesMediaLoad() {
        assertFalse(mediaWaitsForTap(false, stranger, me, follows))
        assertFalse(mediaWaitsForTap(false, null, me, follows))
    }

    @Test
    fun onHoldsOnlyStrangersMedia() {
        assertFalse(mediaWaitsForTap(true, friend, me, follows))
        assertFalse(mediaWaitsForTap(true, me, me, follows), "the user's own posts")
        assertTrue(mediaWaitsForTap(true, stranger, me, follows))
        assertTrue(mediaWaitsForTap(true, null, me, follows), "an author not known yet")
    }

    @Test
    fun aRepostWaitsUnlessBothItsAuthorAndTheRepostedAuthorAreFollowed() {
        assertTrue(mediaWaitsForTap(true, friend, isRepost = true, repostedAuthor = stranger, me, follows), "a friend reposting a stranger")
        assertTrue(mediaWaitsForTap(true, friend, isRepost = true, repostedAuthor = null, me, follows), "a reposted author not known yet")
        assertTrue(mediaWaitsForTap(true, stranger, isRepost = true, repostedAuthor = friend, me, follows), "a stranger reposting a friend")
        assertFalse(mediaWaitsForTap(true, friend, isRepost = true, repostedAuthor = me, me, follows))
        assertFalse(mediaWaitsForTap(true, friend, isRepost = false, repostedAuthor = null, me, follows), "not a repost")
        assertFalse(mediaWaitsForTap(false, stranger, isRepost = true, repostedAuthor = stranger, me, follows), "the setting off")
    }
}
