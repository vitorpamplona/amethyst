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

/** The filter flags as typed, through `amy filter`, and where a plain argument is taken for a relay. */
class FilterArgsTest {
    private fun filter(vararg argv: String): JsonNode {
        val r = amy("--json", "filter", *argv)
        assertEquals(0, r.exit, r.stderr)
        return JsonNode.parse(r.stdout)
    }

    private fun refused(vararg argv: String): String {
        val r = amy(*argv)
        assertEquals(2, r.exit, "amy ${argv.joinToString(" ")}: ${r.stdout}${r.stderr}")
        return r.stderr
    }

    private fun JsonNode.values(key: String) = this[key].map { it.asText() }

    @Test
    fun listsRepeatOrTakeCommas() {
        assertEquals(listOf("1", "7", "6"), filter("--kind", "1", "--kind", "7,6").values("kinds"))
        assertEquals(listOf("1", "7"), filter("-k", "1", "-k", "7").values("kinds"))
    }

    @Test
    fun aTagValueKeepsItsCommas() {
        assertEquals(listOf("a,b"), filter("--tag", "t=a,b").values("#t"))
        assertEquals(listOf("a", "b"), filter("--tag", "t=a", "--tag", "t=b").values("#t"))
    }

    @Test
    fun onlyTheLongTagFlagSplitsAListOfTags() {
        val split = filter("--tag", "x=1,t=2")
        assertEquals(listOf("1"), split.values("#x"))
        assertEquals(listOf("2"), split.values("#t"))
        assertEquals(listOf("1,t=2"), filter("-t", "x=1,t=2").values("#x"))
    }

    @Test
    fun aTagWithoutAValueIsRefused() {
        assertContains(refused("filter", "--tag", "foo"), "NAME=VALUE")
        assertContains(refused("filter", "--tag", "=x"), "NAME=VALUE")
    }

    @Test
    fun shortHWithAValueIsTheTag() {
        assertEquals(listOf("room"), filter("-h", "room", "-l", "3").values("#h"))
        assertContains(amy("filter", "-h").stdout, "amy filter")
    }

    @Test
    fun aRelayArgumentIsNotPartOfTheFilter() = assertEquals(listOf("kinds"), filter("-k", "1", "wss://relay.example").fieldNames().asSequence().toList())

    @Test
    fun aStrayWordIsNeverARelay() {
        for (verb in listOf("filter", "fetch", "subscribe", "count", "sync")) {
            assertContains(refused(verb, "--kind", "1", "world"), "world")
        }
        // Here a relay would mean publishing.
        assertContains(refused("event", "--kind", "1", "--content", "hello", "relay.example"), "relay.example")
    }
}
