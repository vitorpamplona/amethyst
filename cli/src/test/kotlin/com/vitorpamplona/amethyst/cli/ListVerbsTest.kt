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
 * The offline half of the list, mute, follow, badge, report, label, nickname and trust verbs: a
 * wrong argument exits 2 before any account or relay is touched. The edits themselves are tested in
 * commons (`ListDraftTest`).
 */
class ListVerbsTest {
    private fun refused(vararg argv: String) {
        val r = amy(*argv)
        assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
        assertTrue(r.stderr.contains("bad_args"), r.stderr)
    }

    @Test
    fun missingOrMalformedArgumentsExit2() {
        for (line in listOf(
            "mute",
            "mute frobnicate",
            "mute user",
            "mute word",
            "mute hashtag #",
            "mute thread nope",
            "mute list a b",
            "mute word x --privat",
            "unmute",
            "unmute list",
            "unmute user",
            "bookmark",
            "bookmark add",
            "bookmark remove",
            "bookmark migrate extra",
            "bookmark group",
            "bookmark group create",
            "bookmark group move G e",
            "pin add",
            "pin add x --private",
            "list create",
            "list show",
            "list show a b",
            "list edit x",
            "list edit x --title=",
            "list add x",
            "list delete",
            "list favorite",
            "list add x y --privte",
            "pack create",
            "pack add p",
            "pack add p u --private",
            "pack follow",
            "pack follow a b",
            "interest create",
            "interest edit s",
            "interest move s bitcoin --to sideways",
            "follow",
            "unfollow",
            "follow hashtag",
            "follow geohash",
            "follow quiet --since soon",
            "follow list a b",
            "follow quiet now",
            "feed create",
            "feed create Name",
            "feed create Name --kind 1",
            "feed create Name --relay nope://x",
            "feed edit f",
            "feed show",
            "feed list x",
            "nickname",
            "nickname set",
            "nickname set bob",
            "nickname show",
            "nickname list extra",
            "badge edit b",
            "badge show",
            "badge list a b",
            "badge define --id b --dim 10x10",
            "badge define --id b --image u --dim big",
            "badge received x",
            "report",
            "report list",
            "report x sideways",
            "report x spam why extra",
            "label",
            "label x",
            "label find",
            "label list",
            "trust provider",
            "trust provider set",
            "trust provider set key",
            "trust provider set key --relay wss://a.example --service followers",
        )) {
            refused(*line.split(' ').toTypedArray())
        }
    }

    @Test
    fun aDeletionNeedsYes() {
        for (line in listOf("list delete x", "pack delete x", "bookmark group delete x", "interest delete x", "badge delete x", "feed delete x", "trust remove")) {
            val r = amy(*line.split(' ').toTypedArray())
            assertEquals(2, r.exit, line)
            assertTrue(r.stderr.contains("--yes"), r.stderr)
        }
    }

    @Test
    fun aRepeatedFlagIsRefused() {
        for (line in listOf("list create T --d a --d b", "mute word x --timeout 1 --timeout 2", "badge define --id a --id b")) {
            val r = amy(*line.split(' ').toTypedArray())
            assertEquals(2, r.exit, line)
            assertTrue(r.stderr.contains("more than once"), r.stderr)
        }
    }

    @Test
    fun helpListsEveryVerb() {
        val verbs =
            mapOf(
                "mute" to "list user word hashtag thread",
                "bookmark" to "list add remove migrate group",
                "pin" to "list add remove",
                "list" to "list show create edit add remove clone delete favorites favorite unfavorite",
                "pack" to "list show create edit add remove clone delete follow",
                "interest" to "list show create edit add remove move clone delete",
                "feed" to "list show create edit delete",
                "nickname" to "set show clear list",
                "badge" to "define edit delete award received accept unaccept list show",
                "follow" to "list quiet hashtag geohash hashtags geohashes",
                "report" to "list",
                "label" to "list find",
            )
        for ((group, words) in verbs) {
            val r = amy(group, "--help")
            assertEquals(0, r.exit, group)
            for (verb in words.split(' ')) assertTrue(Regex("\\b$verb\\b").containsMatchIn(r.stderr), "help of $group should mention $verb")
        }
    }
}
