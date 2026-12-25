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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The offline half of the `amy muteset` contract: argument errors exit 2 before any account or
 * relay is touched. The edit rules are tested in commons (`MuteSetActionsTest`); the relay half
 * lives in `apps/cli/tests/muteset/`.
 */
class MuteSetVerbsTest {
    @Test
    fun missingOrMalformedArgumentsExit2() {
        for (argv in listOf(
            arrayOf("muteset"),
            arrayOf("muteset", "frobnicate"),
            arrayOf("muteset", "show"),
            arrayOf("muteset", "create"),
            arrayOf("muteset", "create", "--title", "T", "--d", " "),
            arrayOf("muteset", "edit", "spam"),
            arrayOf("muteset", "add", "spam"),
            arrayOf("muteset", "add", "spam", " , "),
            arrayOf("muteset", "remove", "spam"),
            arrayOf("muteset", "delete"),
            arrayOf("muteset", "subscribe"),
            arrayOf("muteset", "subscribe", "spam", "--relay", "wss://a.example,wss://b.example"),
            arrayOf("muteset", "unsubscribe"),
            arrayOf("muteset", "list", "--timeout", "soon"),
            arrayOf("muteset", "subscriptions", "--limt", "5"),
            // A stray word is refused, not dropped: `add spam free btc` would add only `free`.
            arrayOf("muteset", "add", "spam", "free", "btc"),
            arrayOf("muteset", "show", "spam", "extra"),
            arrayOf("muteset", "subscriptions", "extra"),
            arrayOf("muteset", "create", "--title", "T", "--subscribe=yes"),
        )) {
            val r = amy(*argv)
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), r.stderr)
        }
    }

    @Test
    fun aRepeatedFlagIsRefusedNotNarrowed() {
        for (argv in listOf(
            arrayOf("muteset", "create", "--title", "A", "--title", "B"),
            arrayOf("muteset", "create", "--title", "A", "--words", "airdrop", "--words=giveaway"),
            arrayOf("muteset", "edit", "spam", "--description", "a", "--description", "b"),
            arrayOf("muteset", "subscribe", "spam", "--relay", "wss://a.example", "--relay", "wss://b.example"),
            arrayOf("muteset", "list", "--timeout", "1", "--timeout", "2"),
        )) {
            val r = amy(*argv)
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
            assertTrue(r.stderr.contains("more than once"), r.stderr)
        }
    }

    @Test
    fun aRepeatedFlagUnderJsonIsOneErrorObject() {
        val r = amy("--json", "muteset", "add", "spam", "airdrop", "--timeout", "1", "--timeout", "2")
        assertEquals(2, r.exit)
        assertTrue(r.stdout.isBlank(), r.stdout)
        val error =
            JsonNode.parse(
                r.stderr
                    .trim()
                    .lines()
                    .single { it.startsWith("{") },
            )
        assertEquals("bad_args", error["error"].asText())
    }

    @Test
    fun helpListsEveryVerb() {
        val r = amy("muteset", "--help")
        assertEquals(0, r.exit)
        for (verb in listOf("list", "show", "create", "edit", "add", "remove", "delete", "subscriptions", "subscribe", "unsubscribe")) {
            assertTrue(r.stderr.contains("muteset $verb"), "help should mention muteset $verb")
        }
    }
}
