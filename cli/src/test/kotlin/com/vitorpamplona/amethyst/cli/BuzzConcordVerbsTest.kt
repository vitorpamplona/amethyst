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

/** `amy buzz` and `amy concord` argument errors exit 2 before any account or relay is touched. */
class BuzzConcordVerbsTest {
    private val relay = "ws://127.0.0.1:1"
    private val key = "a".repeat(64)

    private fun refused(vararg argv: String) {
        val r = amy(*argv)
        assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stdout}${r.stderr}")
        assertTrue(r.stderr.contains("bad_args"), r.stderr)
    }

    @Test
    fun buzzArgumentErrorsExit2() {
        refused("buzz", "invite")
        refused("buzz", "invite", relay, "--ttl", "soon")
        refused("buzz", "invites", "accept", relay)
        refused("buzz", "invites", relay, "extra")
        refused("buzz", "channels", relay, "--add-all=yes")
        refused("buzz", "workspaces", "add")
        refused("buzz", "workspaces", "forget", relay)
        refused("buzz", "post", relay, "g")
        // An unquoted text is refused, not cut to its first word.
        refused("buzz", "post", relay, "g", "hello", "world")
        refused("buzz", "post", relay, "g", "hi", "--file", "/no/such/file")
        refused("buzz", "post", relay, "g", "hi", "--mention", "bob")
        refused("buzz", "reply", relay, "g", "m", "hi", "--brodcast")
        refused("buzz", "edit", relay, "g", "m", "new", "words")
        refused("buzz", "thread", relay, "g")
        refused("buzz", "read", relay, "g", "--until", "yesterday")
        refused("buzz", "send-later", "schedule", relay, "g", "hi", "--in", "60", "--broadcast")
        refused("buzz", "report", "file", relay, "m", "notatype")
        refused("buzz", "report", "file", relay, "--user", "bob", "spam")
        refused("buzz", "attest", "clear")
        refused("buzz", "attest", "hold")
        refused("buzz", "persona", "set", "Not A Slug", "--name", "N")
        refused("buzz", "persona", "set", "ada", "--shared", "--private")
        refused("buzz", "persona", "delete", "ada")
        refused("buzz", "workflow", "def", relay, "--channel", "g", "--yaml", "y", "--expected", key)
        refused("buzz", "workflow", "defs", relay)
        refused("buzz", "job", "upvote", relay)
        refused("buzz", "observe", relay, "--live", "0")
        refused("buzz", "community", "icon", relay)
        refused("buzz", "community", "timeout", relay, key)
        refused("buzz", "dm", "unhide", relay)
    }

    @Test
    fun concordArgumentErrorsExit2() {
        refused("concord", "frobnicate")
        refused("concord", "ban")
        refused("concord", "admin", "add")
        refused("concord", "await", "message")
        refused("concord", "links", "a", "b")
        refused("concord", "list", "extra")
        refused("concord", "publish-list", "--remov")
    }
}
