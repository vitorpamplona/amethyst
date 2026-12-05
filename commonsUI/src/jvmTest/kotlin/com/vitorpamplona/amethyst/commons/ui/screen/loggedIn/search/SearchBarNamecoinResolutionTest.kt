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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.search

import com.vitorpamplona.amethyst.commons.search.AuthorNameRewrite
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip05DnsIdentifiers.INip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.KeyInfoSet
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05KeyInfo
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNostrResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SearchBarNamecoinResolutionTest {
    private val resolver = mockk<NamecoinNameResolver>()
    private val nip05 = RecordingNip05Client()

    @Test
    fun disabledNamecoinDoesNotInvokeEitherBackend() =
        runTest {
            val authorNames =
                AuthorNameRewrite.unresolvedAuthorNames("from:d/alice to:id/bob from:carol.bit to:m@alice.bit").map { it.name }
            assertEquals(listOf("d/alice", "id/bob", "carol.bit", "m@alice.bit"), authorNames)
            (listOf("alice.bit", "m@alice.bit") + authorNames).forEach { name ->
                assertNull(resolvePersonNameOrNull(name, nip05, resolver, namecoinEnabled = false))
            }

            assertTrue(nip05.lookups.isEmpty())
            coVerify(exactly = 0) { resolver.resolve(any()) }
        }

    @Test
    fun disabledNamecoinLeavesOrdinaryNip05Enabled() =
        runTest {
            val expected = Nip05KeyInfo(PUBKEY, emptyList())
            nip05.result = expected

            assertSame(expected, resolvePersonNameOrNull("alice@example.com", nip05, resolver, namecoinEnabled = false))
            assertEquals(listOf(Nip05Id("alice", "example.com")), nip05.lookups)
            coVerify(exactly = 0) { resolver.resolve(any()) }
        }

    @Test
    fun enabledNamecoinKeepsBothResolutionRoutes() =
        runTest {
            val expected = Nip05KeyInfo(PUBKEY, emptyList())
            nip05.result = expected
            coEvery { resolver.resolve("d/alice") } returns
                NamecoinNostrResult(
                    pubkey = PUBKEY,
                    relays = emptyList(),
                    namecoinName = "d/alice",
                    localPart = "_",
                )

            assertSame(expected, resolvePersonNameOrNull("alice.bit", nip05, resolver, namecoinEnabled = true))
            assertSame(expected, resolvePersonNameOrNull("m@alice.bit", nip05, resolver, namecoinEnabled = true))
            assertEquals(expected, resolvePersonNameOrNull("d/alice", nip05, resolver, namecoinEnabled = true))
            assertEquals(listOf(Nip05Id("_", "alice.bit"), Nip05Id("m", "alice.bit")), nip05.lookups)
            coVerify(exactly = 1) { resolver.resolve("d/alice") }
        }

    private class RecordingNip05Client : INip05Client {
        val lookups = mutableListOf<Nip05Id>()
        var result: Nip05KeyInfo? = null

        override suspend fun get(nip05: Nip05Id): Nip05KeyInfo? {
            lookups += nip05
            return result
        }

        override suspend fun verify(
            nip05: Nip05Id,
            hexKey: HexKey,
        ): Boolean = get(nip05)?.pubkey == hexKey

        override suspend fun load(nip05: Nip05Id): KeyInfoSet? = null

        override suspend fun list(domain: String): KeyInfoSet = KeyInfoSet(emptyMap(), emptyMap())
    }

    private companion object {
        const val PUBKEY = "deadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef"
    }
}
