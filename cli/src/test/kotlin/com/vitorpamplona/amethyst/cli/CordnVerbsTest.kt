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
 * The offline half of the `amy cordn` contract: argument errors exit 2 with `bad_args`, before any
 * account, relay or upload is touched. A stray word or a mistyped flag is refused, not dropped.
 */
class CordnVerbsTest {
    private val id = "a".repeat(64)

    @Test
    fun missingOrMalformedArgumentsExit2() {
        for (argv in listOf(
            arrayOf("cordn"),
            arrayOf("cordn", "frobnicate"),
            arrayOf("cordn", "ref", "encode"),
            arrayOf("cordn", "ref", "decode"),
            arrayOf("cordn", "exposure"),
            arrayOf("cordn", "coordinator", "add"),
            arrayOf("cordn", "coordinator", "list", "extra"),
            arrayOf("cordn", "coordinator", "discover", "extra"),
            arrayOf("cordn", "coordinator", "forget"),
            arrayOf("cordn", "coordinator", "relabel"),
            arrayOf("cordn", "coordinator", "purge"),
            arrayOf("cordn", "keypackage", "check"),
            arrayOf("cordn", "keypackage", "withdraw"),
            arrayOf("cordn", "keypackage", "maintain", "--count", "many"),
            arrayOf("cordn", "keypackage", "publish", "--cont", "3"),
            arrayOf("cordn", "group", "create"),
            arrayOf("cordn", "group", "create", "--name", "x", "extra"),
            arrayOf("cordn", "group", "edit"),
            arrayOf("cordn", "group", "remove-member"),
            arrayOf("cordn", "invite"),
            arrayOf("cordn", "request"),
            arrayOf("cordn", "requests", "accept"),
            arrayOf("cordn", "requests", "accept", "--pubkey", id, "--all"),
            arrayOf("cordn", "requests", "decline"),
            arrayOf("cordn", "join"),
            arrayOf("cordn", "join", "--gid", "g", "--all"),
            arrayOf("cordn", "decline"),
            arrayOf("cordn", "send"),
            arrayOf("cordn", "send", "--text", "a", "--reply-to", id, "--edit", id),
            arrayOf("cordn", "send", "--text", "hi", "there"),
            arrayOf("cordn", "watch", "--timeout", "soon"),
            arrayOf("cordn", "fetch", "extra"),
            arrayOf("cordn", "messages", "--limt", "3"),
            arrayOf("cordn", "read", "extra"),
            arrayOf("cordn", "media", "get"),
            arrayOf("cordn", "media", "get", "--id", id),
            arrayOf("cordn", "poll", "create", "--question", "Q"),
            arrayOf("cordn", "poll", "create", "--question", "Q", "--options", "A"),
            arrayOf("cordn", "poll", "show"),
            arrayOf("cordn", "vote", "--id", id),
            arrayOf("cordn", "calendar", "list", "extra"),
            arrayOf("cordn", "rsvp", "--id", id),
            arrayOf("cordn", "rsvp", "--id", id, "--status", "maybe"),
            arrayOf("cordn", "backup", "export"),
            arrayOf("cordn", "backup", "export", "--out", "x"),
            arrayOf("cordn", "backup", "import"),
            arrayOf("cordn", "migrate", "export"),
            arrayOf("cordn", "migrate", "import"),
            arrayOf("cordn", "migrate", "status", "extra"),
        )) {
            val r = amy(*argv)
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), "amy ${argv.joinToString(" ")} → ${r.stderr}")
        }
    }

    @Test
    fun destructiveVerbsWantYes() {
        for (argv in listOf(
            arrayOf("cordn", "coordinator", "purge", "--coordinator", id),
            arrayOf("cordn", "group", "remove-member", "--pubkey", id),
        )) {
            val r = amy(*argv)
            assertTrue(r.exit != 0, "amy ${argv.joinToString(" ")} went ahead")
            assertTrue(r.stderr.contains("--yes"), "amy ${argv.joinToString(" ")} → ${r.stderr}")
        }
    }
}
