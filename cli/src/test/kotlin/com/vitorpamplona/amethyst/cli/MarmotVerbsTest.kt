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
 * The offline half of the `amy marmot` contract: argument errors exit 2 with `bad_args`, before any
 * account, relay or upload is touched. A stray word or a mistyped flag is refused, not dropped.
 */
class MarmotVerbsTest {
    private val id = "a".repeat(64)

    @Test
    fun missingOrMalformedArgumentsExit2() {
        for (argv in listOf(
            arrayOf("marmot", "message", "list"),
            arrayOf("marmot", "message", "list", id, "--limt", "5"),
            arrayOf("marmot", "message", "list", id, "--kind", "nine"),
            arrayOf("marmot", "message", "list", id, "--since", "soon"),
            arrayOf("marmot", "message", "show", id),
            arrayOf("marmot", "message", "show", id, id, "extra"),
            arrayOf("marmot", "message", "watch"),
            arrayOf("marmot", "message", "watch", id, "--all"),
            arrayOf("marmot", "message", "poll-results", id),
            arrayOf("marmot", "message", "unreact", id),
            arrayOf("marmot", "message", "react", id, id),
            arrayOf("marmot", "message", "send", id),
            arrayOf("marmot", "media", "enable"),
            arrayOf("marmot", "media", "enable", id, "extra"),
            arrayOf("marmot", "media", "send", id),
            arrayOf("marmot", "media", "get", id, id),
            arrayOf("marmot", "group", "create", "extra"),
            arrayOf("marmot", "group", "create", "--nme", "x"),
            arrayOf("marmot", "group", "list", "extra"),
            arrayOf("marmot", "group", "list", "--known", "--requests"),
            arrayOf("marmot", "group", "read"),
            arrayOf("marmot", "group", "read", id, "--all"),
            arrayOf("marmot", "group", "pin"),
            arrayOf("marmot", "group", "pin", id, "maybe"),
            arrayOf("marmot", "group", "rename", id),
            arrayOf("marmot", "group", "set-retention", id, "soon"),
            arrayOf("marmot", "group", "clear-avatar-url"),
            arrayOf("marmot", "await"),
            arrayOf("marmot", "await", "message", id),
            arrayOf("marmot", "await", "reaction", id),
            arrayOf("marmot", "await", "edit", id),
            arrayOf("marmot", "await", "delete", id),
            arrayOf("marmot", "await", "vote", id),
            arrayOf("marmot", "await", "removed"),
            arrayOf("marmot", "await", "disbanded"),
            arrayOf("marmot", "await", "retention", id),
            arrayOf("marmot", "await", "retention", id, "soon"),
            arrayOf("marmot", "await", "epoch", id, "--min", "x"),
            arrayOf("marmot", "await", "message", id, "--match", "x", "--timeout", "soon"),
            arrayOf("marmot", "key-package", "check"),
            arrayOf("marmot", "key-package", "status", "extra"),
        )) {
            val r = amy(*argv)
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), "amy ${argv.joinToString(" ")} → ${r.stderr}")
        }
    }

    @Test
    fun destructiveVerbsWantYes() {
        for (argv in listOf(
            arrayOf("marmot", "group", "disband", id),
        )) {
            val r = amy(*argv)
            assertTrue(r.exit != 0, "amy ${argv.joinToString(" ")} went ahead")
            assertTrue(r.stderr.contains("--yes"), "amy ${argv.joinToString(" ")} → ${r.stderr}")
        }
    }
}
