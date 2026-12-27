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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GroupHostKindsTest {
    private val buzz = RelayUrlNormalizer.normalizeOrNull("ws://buzz.example.com:7890")!!
    private val geode = RelayUrlNormalizer.normalizeOrNull("wss://geode.example.com")!!

    @AfterTest
    fun clear() = BuzzRelayDialect.clearForTesting()

    @Test
    fun aBuzzHostRefusesRepostsOnly() {
        BuzzRelayDialect.mark(buzz)
        assertTrue(GroupHostKinds.refuses(buzz, 6))
        assertTrue(GroupHostKinds.refuses(buzz, 16))
        listOf(1, 5, 7, 9, 11, 1111).forEach { assertFalse(GroupHostKinds.refuses(buzz, it), "Buzz takes kind $it") }
    }

    @Test
    fun anUnknownHostTakesEverything() {
        BuzzRelayDialect.mark(buzz)
        assertFalse(GroupHostKinds.refuses(geode, 16))
        assertFalse(GroupHostKinds.anyRefuses(setOf(geode), 16))
        assertTrue(GroupHostKinds.anyRefuses(setOf(buzz), 16))
        assertTrue(GroupHostKinds.anyRefuses(setOf(buzz, geode), 16), "a stray copy on geode doesn't make a Buzz channel take reposts")
        assertFalse(GroupHostKinds.anyRefuses(emptySet(), 16), "no host is not a refusal: that is GroupHostUnknown")
    }

    @Test
    fun aRepostOfATextNoteIsKind6AndOfAnythingElseKind16() {
        assertEquals(6, GroupHostKinds.repostKindFor(1))
        assertEquals(16, GroupHostKinds.repostKindFor(9))
        assertEquals(16, GroupHostKinds.repostKindFor(40002))
    }
}
