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

/** What `relay`, `settings`, `vanish`, `admin` and `serve` refuse before they touch a relay or a list. */
class RelayAndSettingsVerbsTest {
    @Test
    fun malformedArgumentsExit2() {
        withSharedAmyHome {
            amyOk("--account", "a", "init")
            for (argv in listOf(
                arrayOf("relay", "frobnicate"),
                arrayOf("relay", "add"),
                arrayOf("relay", "add", "wss://relay..example.com"),
                arrayOf("relay", "add", "ws://127.0.0.1:1", "--forse"),
                arrayOf("relay", "dm", "add"),
                arrayOf("relay", "dm", "clear", "ws://127.0.0.1:1"),
                arrayOf("relay", "replace", "dm", "ws://127.0.0.1:1"),
                arrayOf("relay", "replace", "nonsense", "ws://127.0.0.1:1", "ws://127.0.0.1:2"),
                arrayOf("relay", "defaults", "nonsense"),
                arrayOf("relay", "publish-lists", "nonsense"),
                arrayOf("relay", "publish-lists", "--forced"),
                arrayOf("relay", "refresh", "--theirs=yes"),
                arrayOf("relay", "auth", "frobnicate"),
                arrayOf("relay", "auth", "allow"),
                arrayOf("relay", "local", "frobnicate"),
                arrayOf("relay", "gather", "--resume", "--from", "ws://127.0.0.1:1"),
                arrayOf("relay", "move"),
                arrayOf("relay", "move", "--to", "ws://127.0.0.1:1", "--from", "ws://127.0.0.1:1"),
                arrayOf("relay", "move", "--to", "ws://127.0.0.1:1", "--keep-old"),
                arrayOf("relay", "checkup", "--remove-dead"),
                arrayOf("relay", "checkup", "--roles", "nonsense"),
                arrayOf("relay-member", "list"),
                arrayOf("relay-member", "join", "ws://127.0.0.1:1"),
                arrayOf("settings", "frobnicate"),
                arrayOf("settings", "get", "nonsense"),
                arrayOf("settings", "set", "filter-spam"),
                arrayOf("settings", "set", "filter-spam", "maybe"),
                arrayOf("settings", "set", "report-threshold", "0"),
                arrayOf("settings", "set", "filter-spam", "on", "off"),
                arrayOf("vanish", "request"),
                arrayOf("vanish", "request", "--everywhere", "--relay", "ws://127.0.0.1:1", "--yes"),
                arrayOf("vanish", "request", "--everywhere", "--before", "99999999999", "--yes"),
                arrayOf("admin"),
                arrayOf("admin", "ws://127.0.0.1:1", "frobnicate"),
                arrayOf("admin", "ws://127.0.0.1:1", "ban-pubkey"),
                arrayOf("serve", "--auth", "--optional-auth"),
                arrayOf("serve", "--buzz", "--membership"),
                arrayOf("serve", "--info", "/nonexistent.json"),
                arrayOf("serve", "--prot", "1"),
            )) {
                assertBadArgs("--account", "a", "--secret-backend", "plaintext", *argv)
            }
        }
    }

    @Test
    fun aVanishRequestWithoutYesIsADryRun() {
        withSharedAmyHome {
            amyOk("--account", "a", "init")
            val r = amy("--account", "a", "--json", "vanish", "request", "--relay", "ws://127.0.0.1:1")
            assertEquals(2, r.exit, r.stderr)
            assertTrue(JsonNode.parse(r.stdout.trim())["dry_run"].asBoolean())
        }
    }

    @Test
    fun aLocalSettingIsReadBack() {
        withSharedAmyHome {
            amyOk("--account", "a", "init")
            val keys = amyOk("--account", "a", "settings")
            assertTrue(keys.toString().contains("client"), keys.toString())
            assertEquals("deny", amyOk("--account", "a", "settings", "set", "relay-auth-ask", "deny")["value"].asText())
            assertEquals("deny", amyOk("--account", "a", "settings", "get", "relay-auth-ask")["value"].asText())
        }
    }

    @Test
    fun relayLoginExceptionsAreReadBack() {
        withSharedAmyHome {
            amyOk("--account", "a", "init")
            val url = "wss://paid.example/"
            amyOk("--account", "a", "relay", "auth", "allow", url)
            assertTrue(amy("--account", "a", "--json", "relay", "auth").stdout.contains(url))
            amyOk("--account", "a", "relay", "auth", "forget", url)
            assertTrue(!amy("--account", "a", "--json", "relay", "auth", "list").stdout.contains(url))
        }
    }
}
