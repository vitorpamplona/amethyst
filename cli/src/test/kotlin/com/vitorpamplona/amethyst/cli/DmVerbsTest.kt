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
 * The offline half of the `amy dm` contract: argument errors exit 2 with `bad_args`, before any
 * account, relay or upload is touched. A stray word or a mistyped flag is refused, not dropped.
 */
class DmVerbsTest {
    private val id = "a".repeat(64)

    @Test
    fun missingOrMalformedArgumentsExit2() {
        for (argv in listOf(
            arrayOf("dm"),
            arrayOf("dm", "frobnicate"),
            arrayOf("dm", "rooms", "--limt", "5"),
            arrayOf("dm", "rooms", "extra"),
            arrayOf("dm", "rooms", "--known", "--requests"),
            arrayOf("dm", "list", "--type", "banana"),
            arrayOf("dm", "list", "--since", "soon"),
            arrayOf("dm", "list", id, "extra"),
            arrayOf("dm", "list", id, "--room", id),
            arrayOf("dm", "show"),
            arrayOf("dm", "show", "nonsense"),
            arrayOf("dm", "show", id, "extra"),
            arrayOf("dm", "watch", "--type", "banana"),
            arrayOf("dm", "await", "--timeout", "soon"),
            arrayOf("dm", "send"),
            arrayOf("dm", "send", id),
            arrayOf("dm", "send", id, "hi", "there"),
            arrayOf("dm", "send", id, "hi", "--pow", "many"),
            // What a DM can't carry is refused, not dropped.
            arrayOf("dm", "send", id, "hi", "--attach", "/dev/null"),
            arrayOf("dm", "send", id, "hi", "--no-notify"),
            arrayOf("dm", "send", id, "hi", "--mention", id),
            arrayOf("dm", "send", id, "hi", "--tag", "t=x"),
            arrayOf("dm", "send", id, "hi", "--created-at", "1h"),
            arrayOf("dm", "send-file", id),
            arrayOf("dm", "get-file", id),
            arrayOf("dm", "get-file", "--out", "x"),
            arrayOf("dm", "react", id),
            arrayOf("dm", "react", id, "+", "extra"),
            arrayOf("dm", "delete"),
            arrayOf("dm", "delete", id, "extra"),
            arrayOf("dm", "rename", id),
            arrayOf("dm", "pin"),
            arrayOf("dm", "pin", id, "maybe"),
            arrayOf("dm", "mark-read"),
            arrayOf("dm", "mark-read", id, "--all"),
            arrayOf("dm", "draft"),
            arrayOf("dm", "draft", "save", id),
            arrayOf("dm", "draft", "delete"),
            arrayOf("dm", "draft", "list", "extra"),
            arrayOf("gift", "wrap"),
            arrayOf("gift", "unwrap", "a", "b"),
        )) {
            val r = amy(*argv)
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), "amy ${argv.joinToString(" ")} → ${r.stderr}")
        }
    }
}
