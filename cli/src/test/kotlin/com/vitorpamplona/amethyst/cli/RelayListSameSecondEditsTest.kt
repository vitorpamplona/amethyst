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

/**
 * A script edits a relay list several times a second (`relay add`, then `relay dm remove`, then
 * `relay dm add`, as the Marmot interop harness does). Each edit signs a new version of the
 * list; dated `now`, two versions of one second tied, NIP-01 kept the lower id, and an edit
 * came back undone about half the time (the harness's test 71 then routed a Welcome to the relay
 * it had just removed). Each version is now dated after the one before.
 */
class RelayListSameSecondEditsTest {
    private fun dmList(): List<String> {
        val r = amy("--json", "--secret-backend", "plaintext", "--account", "T", "relay", "dm", "list")
        assertEquals(0, r.exit, r.stderr)
        return Regex("\"(ws://[^\"]+)\"").findAll(r.stdoutLines.last()).map { it.groupValues[1] }.toList()
    }

    private fun run(vararg argv: String) {
        val r = amy("--json", "--secret-backend", "plaintext", "--account", "T", *argv)
        assertEquals(0, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
    }

    @Test
    fun editsInOneSecondAllLand() {
        withSharedAmyHome {
            run("init")
            repeat(12) { i ->
                run("relay", "dm", "add", "ws://127.0.0.9:${100 + i}/")
                run("relay", "dm", "remove", "ws://127.0.0.9:${100 + i}/")
                run("relay", "dm", "add", "ws://127.0.0.9:${200 + i}/")
                assertEquals((0..i).map { "ws://127.0.0.9:${200 + it}/" }, dmList(), "after round $i")
            }
        }
    }
}
