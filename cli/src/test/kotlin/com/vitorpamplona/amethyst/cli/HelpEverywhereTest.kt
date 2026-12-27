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

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `--help` and `--version` answer with no account, wherever they stand, and `--` protects what follows. */
class HelpEverywhereTest {
    private val sources = File("src/main/kotlin/com/vitorpamplona/amethyst/cli")

    @Test
    fun everyNestedGroupIsKnownToTheHelpHoist() {
        val routed =
            sources
                .walkTopDown()
                .filter { it.extension == "kt" }
                .flatMap { ROUTE.findAll(it.readText()) }
                .map { it.groupValues[1] }
                .filter { it.count { c -> c == ' ' } == 1 }
                .toSet()
        assertTrue(routed.size > 10, "the scan found too few nested groups: $routed")
        assertEquals(emptySet(), routed - NESTED_GROUPS)
    }

    @Test
    fun everyTopLevelCommandHasHelpWithoutAnAccount() {
        for (verb in listOf(
            "init",
            "create",
            "login",
            "logoff",
            "use",
            "whoami",
            "status",
            "profile",
            "key",
            "alias",
            "account",
            "nip05",
            "vanish",
            "settings",
            "relay",
            "relay-member",
            "outbox",
            "admin",
            "serve",
            "store",
            "user-status",
            "delete",
            "edit",
            "highlight",
            "report",
            "label",
            "notifications",
            "notes",
            "dm",
            "marmot",
            "cashu",
            "fetch",
            "publish",
            "event",
            "sync",
            "count",
        )) {
            val r = amy(verb, "--help")
            assertEquals(0, r.exit, "amy $verb --help → ${r.stderr}")
            assertTrue(r.stderr.contains(verb), "amy $verb --help → ${r.stderr}")
            assertTrue(r.stdout.isBlank(), "amy $verb --help printed to stdout: ${r.stdout}")
        }
    }

    @Test
    fun helpIsFoundAfterArgumentsAndGlobalFlags() {
        assertEquals(0, amy("login", "nsec1whatever", "--help").exit)
        assertEquals(0, amy("--json", "relay", "--help").exit)
        assertEquals(0, amy("help", "relay").exit)
        assertEquals(0, amy("marmot", "group", "--help").exit)
        assertEquals(0, amy("--help").exit)
    }

    @Test
    fun versionIsPrinted() {
        for (flag in listOf("--version", "-V", "version")) {
            val r = amy(flag)
            assertEquals(0, r.exit, r.stderr)
            assertTrue(Regex("\\d+\\.\\d+").containsMatchIn(r.stdout), r.stdout)
        }
    }

    @Test
    fun whatFollowsTheSentinelIsText() {
        withSharedAmyHome {
            amyOk("--account", "a", "init")
            // Neither --help nor --json is a flag here, so an unknown key is what the verb complains about.
            val r = amy("--account", "a", "settings", "get", "--", "--help")
            assertEquals(2, r.exit)
            assertTrue(r.stderr.contains("unknown key '--help'"), r.stderr)
            assertTrue(amy("--account", "a", "settings", "get", "--", "--json").stderr.contains("unknown key '--json'"))
        }
    }

    @Test
    fun aGlobalFlagWithoutItsValueIsRefused() {
        val r = amy("whoami", "--account")
        assertEquals(2, r.exit, r.stderr)
        assertTrue(r.stderr.contains("bad_args"), r.stderr)
    }

    private companion object {
        val ROUTE = Regex("""\broute\(\s*"([a-z0-9-]+ [a-z0-9 -]+)"""")
    }
}
