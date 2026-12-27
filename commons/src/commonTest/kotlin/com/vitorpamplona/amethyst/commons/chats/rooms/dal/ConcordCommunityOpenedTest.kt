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
package com.vitorpamplona.amethyst.commons.chats.rooms.dal

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which Messages tab a joined Concord community sits in. After a restart of a test run's transient
 * login, every read marker was gone, and a community the user had been posting in moved from Known
 * to New Requests (interop lab, round 5, A3 and "R5 Concord").
 */
class ConcordCommunityOpenedTest {
    private val channels = listOf("general", "forum")

    @Test
    fun aCommunityNeverOpenedNorWrittenInIsANewRequest() {
        assertFalse(concordCommunityOpened(channels, lastReadOf = { 0L }, hasPostedIn = { false }))
    }

    @Test
    fun aReadMarkerMakesItKnown() {
        assertTrue(concordCommunityOpened(channels, lastReadOf = { if (it == "forum") 1_800_000_000L else 0L }, hasPostedIn = { false }))
    }

    @Test
    fun aMessageOfMyOwnMakesItKnownWithoutAnyMarker() {
        assertTrue(concordCommunityOpened(channels, lastReadOf = { 0L }, hasPostedIn = { it == "general" }))
    }

    @Test
    fun anUnfoldedCommunityHasNoChannelsAndIsNotOpened() {
        assertFalse(concordCommunityOpened(emptyList(), lastReadOf = { 1L }, hasPostedIn = { true }))
    }
}
