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
 * The offline half of the `notes show|thread|reply|quote|react|repost`,
 * `delete` and `notifications` contract: argument validation exits 2 before any
 * account or relay is touched. Reference parsing and the loaders are tested in commons
 * (`relayClient/oneshot`); the relay half lives in `cli/tests/notes/`.
 */
class NoteVerbsTest {
    private val id = "ab47ce8e660e1bcd5a31bc0b6ec31fa20337bc2288c935a03af62f0b66b36c22"

    @Test
    fun missingArgumentsExit2() {
        for (argv in listOf(
            arrayOf("notes", "show"),
            arrayOf("notes", "thread"),
            arrayOf("notes", "reply", id),
            arrayOf("notes", "reply", id, "  "),
            arrayOf("notes", "reply", id, "text", "--as", "bogus"),
            arrayOf("notes", "reply", id, "text", "--edit"),
            arrayOf("notes", "post", "two", "words"),
            arrayOf("notes", "post", "text", "--tag", "novalue"),
            arrayOf("notes", "react"),
            arrayOf("notes", "repost"),
            arrayOf("notes", "quote"),
            arrayOf("delete"),
            arrayOf("notes", "show", "not-an-event"),
            arrayOf("notes", "thread", id, "--limit", "0"),
            arrayOf("notifications", "--type", "likes"),
            arrayOf("notes", "feed", "--following", "--hashtag", "nostr"),
            arrayOf("notes", "feed", "--global", "--geohash", "u4pru"),
            arrayOf("notes", "feed", "--since", "soon"),
            arrayOf("notes", "feed", "--type", "songs"),
            arrayOf("notes", "feed", "extra"),
            arrayOf("notes", "show", id, "extra"),
            arrayOf("notes", "thread", id, "extra"),
            arrayOf("notes", "post", "hello", "world"),
            arrayOf("notes", "post"),
            arrayOf("notes", "post", "hi", "--private", "--anonymous"),
            arrayOf("notes", "post", "hi", "--at", "soon"),
            arrayOf("notes", "post", "hi", "--attach", "/no/such/file.jpg"),
            arrayOf("notes", "post", "hi", "--draft-tag", "t"),
            arrayOf("notes", "fork", id),
            arrayOf("notes", "unreact"),
            arrayOf("notes", "unrepost"),
            arrayOf("notes", "broadcast"),
            arrayOf("notes", "interactions", id, "--limit", "0"),
            arrayOf("notes", "comment", "nostr", "no such subject"),
            arrayOf("notes", "comment", "#nostr"),
            arrayOf("notes", "comments"),
            arrayOf("notes", "message", id),
            arrayOf("notes", "scheduled"),
            arrayOf("notes", "scheduled", "cancel"),
            arrayOf("notifications", "extra"),
            arrayOf("draft"),
            arrayOf("draft", "save"),
            arrayOf("draft", "show"),
            arrayOf("draft", "delete", "tag"),
            arrayOf("draft", "delete", "--all"),
            arrayOf("draft", "delete", "tag", "--all", "--yes"),
            arrayOf("draft", "edit"),
            arrayOf("draft", "edit", "tag", "text", "--pow", "8"),
            arrayOf("ots", "stamp"),
            arrayOf("ots", "verify", "not-an-event"),
            arrayOf("edit", id),
            arrayOf("edit", id, "two", "words"),
            arrayOf("edit", "accept"),
            arrayOf("user-status", "set"),
            arrayOf("user-status", "set", "two", "words"),
            arrayOf("user-status", "set", "busy", "--expiration", "soon"),
            arrayOf("article", "edit", "mine", "body", "--slug", "other"),
            arrayOf("article", "publish", "--title", "T"),
            arrayOf("article", "delete", "mine"),
            arrayOf("wiki", "publish", "slug", "body"),
            arrayOf("wiki", "edit", "slug"),
            arrayOf("wiki", "redirect", "slug", "not-an-address"),
            arrayOf("wiki", "merge-request", "slug"),
            arrayOf("wiki", "delete", "slug"),
            arrayOf("highlight", "a quote"),
            arrayOf("highlight", "a quote", "--event", "30023:$id:post"),
            arrayOf("highlight", "delete", id),
            arrayOf("highlight", "list", "--url", "https://a.example", "--event", id),
            arrayOf("highlight", "list", "--article", "nope"),
        )) {
            val r = amy(*argv)
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), r.stderr)
        }
    }

    @Test
    fun notesHelpListsTheNewVerbs() {
        val r = amy("notes", "--help")
        assertEquals(0, r.exit)
        for (verb in listOf("show", "thread", "reply", "quote", "react", "repost", "delete", "fork", "comment", "message", "scheduled", "interactions")) {
            assertTrue(r.stdout.contains("notes $verb"), "help should mention notes $verb")
        }
    }
}
