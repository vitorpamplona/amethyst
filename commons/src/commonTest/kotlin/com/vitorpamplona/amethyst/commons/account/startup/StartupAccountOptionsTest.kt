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
package com.vitorpamplona.amethyst.commons.account.startup

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StartupAccountOptionsTest {
    @AfterTest
    fun liftGate() = LocalOnlyNetwork.lift()

    private fun read(
        values: Map<String, String>,
        files: Map<String, String> = emptyMap(),
    ) = StartupAccountOptions.read(setting = { env, key -> values[env] ?: values[key] }, readFile = { files[it] })

    @Test
    fun readsEveryOptionByEnvOrKey() {
        val options =
            read(
                mapOf(
                    "AMETHYST_SIGNUP" to " Lab ",
                    "amethyst.localRelays" to "ws://relay.interop-lab.test:7777, ws://127.0.0.1:7777,",
                    "AMETHYST_LOCAL_ONLY" to "TRUE",
                ),
            )
        assertEquals("Lab", options.signUpName)
        assertEquals(listOf("ws://relay.interop-lab.test:7777", "ws://127.0.0.1:7777"), options.localRelays)
        assertTrue(options.localOnly)
        assertNull(options.loginKey)
    }

    @Test
    fun loginFileWinsOverKeyAndLoginOverSignUp() {
        val options =
            read(
                mapOf("AMETHYST_LOGIN_FILE" to "/k", "AMETHYST_LOGIN" to "npub1other", "AMETHYST_SIGNUP" to "Lab"),
                mapOf("/k" to "nsec1abc\n"),
            )
        assertEquals("nsec1abc", options.loginKey)
        assertNull(options.signUpName)
        // The key never reaches a log line.
        assertFalse(options.toString().contains("nsec1abc"))
    }

    @Test
    fun unreadableLoginFileFallsBackToKey() {
        assertEquals("npub1x", read(mapOf("AMETHYST_LOGIN_FILE" to "/missing", "AMETHYST_LOGIN" to "npub1x")).loginKey)
    }

    @Test
    fun localOnlySignUpNamesOnlyTheLocalRelays() {
        val options = read(mapOf("AMETHYST_SIGNUP" to "Lab", "AMETHYST_LOCAL_RELAYS" to "ws://127.0.0.1:7777", "AMETHYST_LOCAL_ONLY" to "1"))
        assertEquals(setOf("ws://127.0.0.1:7777/"), options.effectiveSignUpRelays?.map { it.url }?.toSet())
        // Without local-only, a sign-up keeps the defaults unless sign-up relays are given.
        assertNull(read(mapOf("AMETHYST_SIGNUP" to "Lab", "AMETHYST_LOCAL_RELAYS" to "ws://127.0.0.1:7777")).effectiveSignUpRelays)
    }

    @Test
    fun gateAllowsOnlyLocalHostsAndLoopback() {
        assertTrue(LocalOnlyNetwork.allowsUrl("wss://relay.damus.io"))
        val options = read(mapOf("AMETHYST_LOCAL_RELAYS" to "ws://relay.interop-lab.test:7777", "AMETHYST_LOCAL_ONLY" to "1"))
        LocalOnlyNetwork.restrictTo(options.normalizedLocalRelays)
        assertTrue(LocalOnlyNetwork.isOn)
        assertTrue(LocalOnlyNetwork.forcesTorOff)
        assertTrue(LocalOnlyNetwork.allowsRelay(options.normalizedLocalRelays.single()))
        assertTrue(LocalOnlyNetwork.allowsUrl("http://relay.interop-lab.test:7777/"))
        assertTrue(LocalOnlyNetwork.allowsHost("RELAY.interop-lab.test."))
        assertTrue(LocalOnlyNetwork.allowsUrl("ws://127.0.0.1:7777"))
        assertTrue(LocalOnlyNetwork.allowsHost("localhost"))
        assertTrue(LocalOnlyNetwork.allowsHost("[::1]"))
        assertFalse(LocalOnlyNetwork.allowsUrl("wss://relay.damus.io"))
        assertFalse(LocalOnlyNetwork.allowsUrl("https://user:pw@nostr.build/a.png"))
        assertFalse(LocalOnlyNetwork.allowsHost("127.example.com"))
        assertFalse(LocalOnlyNetwork.allowsHost("192.168.0.12"))
        LocalOnlyNetwork.lift()
        assertTrue(LocalOnlyNetwork.allowsUrl("wss://relay.damus.io"))
    }

    @Test
    fun readsReachableRelaysByEnvOrKey() {
        val byEnv = read(mapOf("AMETHYST_REACHABLE_RELAYS" to " ws://outbox.interop-lab.test:7777 ,, ws://groups.interop-lab.test:7777"))
        assertEquals(listOf("ws://outbox.interop-lab.test:7777", "ws://groups.interop-lab.test:7777"), byEnv.reachableRelays)
        assertEquals(listOf("ws://outbox.interop-lab.test:7777", "ws://groups.interop-lab.test:7777"), read(mapOf("amethyst.reachableRelays" to "ws://outbox.interop-lab.test:7777,ws://groups.interop-lab.test:7777")).reachableRelays)
        assertFalse(byEnv.isEmpty)
        assertTrue(byEnv.toString().contains("reachableRelays=[ws://outbox.interop-lab.test:7777, ws://groups.interop-lab.test:7777]"))
        // Reachable relays are never local relays: nothing adds them to an account.
        assertTrue(byEnv.localRelays.isEmpty())
        assertTrue(byEnv.normalizedLocalRelays.isEmpty())
    }

    @Test
    fun localOnlyRelaysAreLocalPlusReachableWithoutDuplicates() {
        val options =
            read(
                mapOf(
                    "AMETHYST_LOCAL_RELAYS" to "ws://127.0.0.1:7777",
                    "AMETHYST_REACHABLE_RELAYS" to "ws://groups.interop-lab.test:7777, ws://127.0.0.1:7777/, not a relay",
                    "AMETHYST_LOCAL_ONLY" to "1",
                ),
            )
        assertEquals(listOf("ws://127.0.0.1:7777/"), options.normalizedLocalRelays.map { it.url })
        assertEquals(listOf("ws://groups.interop-lab.test:7777/", "ws://127.0.0.1:7777/"), options.normalizedReachableRelays.map { it.url })
        assertEquals(listOf("ws://127.0.0.1:7777/", "ws://groups.interop-lab.test:7777/"), options.localOnlyRelays.map { it.url })
        // A local-only sign-up still names only the local relays.
        assertEquals(setOf("ws://127.0.0.1:7777/"), read(mapOf("AMETHYST_SIGNUP" to "Lab", "AMETHYST_LOCAL_RELAYS" to "ws://127.0.0.1:7777", "AMETHYST_REACHABLE_RELAYS" to "ws://groups.interop-lab.test:7777", "AMETHYST_LOCAL_ONLY" to "1")).effectiveSignUpRelays?.map { it.url }?.toSet())

        LocalOnlyNetwork.restrictTo(options.localOnlyRelays)
        assertTrue(LocalOnlyNetwork.allowsUrl("ws://groups.interop-lab.test:7777"))
        assertFalse(LocalOnlyNetwork.allowsUrl("wss://relay.damus.io"))
    }

    @Test
    fun hostOfHandlesPortsPathsAndIpv6() {
        assertEquals("relay.example.com", LocalOnlyNetwork.hostOf("wss://Relay.Example.com:443/path?x=1"))
        assertEquals("::1", LocalOnlyNetwork.hostOf("ws://[::1]:7777/"))
        assertNull(LocalOnlyNetwork.hostOf("ws:///nohost"))
    }
}
