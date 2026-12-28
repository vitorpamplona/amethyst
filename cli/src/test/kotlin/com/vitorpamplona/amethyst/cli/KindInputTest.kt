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
package com.vitorpamplona.amethyst.cli

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class KindInputTest {
    private fun kind(raw: String) = KindInput.parse(raw, "--kind")

    @Test
    fun aNumberAndAnExactNameAreTheKind() {
        assertEquals(1, kind("1"))
        assertEquals(65535, kind("65535"))
        assertEquals(7, kind("Reactions"))
        assertEquals(7, kind("reaction"))
        assertEquals(1, kind("notes"))
    }

    @Test
    fun anAmbiguousNameSaysWhichKindsItCouldBe() {
        val error = assertFailsWith<BadArgs> { kind("list") }
        assertContains(error.message.orEmpty(), "Use the number")
    }

    @Test
    fun whatIsNoKindIsRefused() {
        listOf("65536", "-1", "1.5", "", "nosuchkind", "1e3").forEach { raw -> assertFailsWith<BadArgs>(raw) { kind(raw) } }
    }

    /** `cur` used to be kind 37517 and `article` 30004, article sets: whoever asked got events of a kind they never meant. */
    @Test
    fun partOfANameOnlyListsWhatItCouldBe() {
        assertContains(assertFailsWith<BadArgs> { kind("cur") }.message.orEmpty(), "37517")
        assertEquals(30004, kind("article set"))
    }

    @Test
    fun aLongFormPostGoesByTheNamesItsSpecUses() {
        listOf("article", "Articles", "blog post", "long-form content", "blog").forEach { assertEquals(30023, kind(it), it) }
        assertEquals(30023, KindInput.search("article").first().first)
        assertTrue(KindInput.search("article").any { it.first == 30004 })
    }
}
