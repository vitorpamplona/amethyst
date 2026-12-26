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
package com.vitorpamplona.amethyst.commons.service.namecoin

import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.DEFAULT_ELECTRUMX_SERVERS
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.NamecoinSettings
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxServer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.IElectrumXClient
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NameShowResult
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinResolveOutcome
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NamecoinBackendGateTest {
    @Test
    fun disabledResolutionNeverBuildsOrQueriesABackend() =
        runTest {
            val client = RecordingClient()
            var built = 0
            val resolver =
                resolver {
                    namecoinBackendFor(NamecoinSettings(enabled = false)) {
                        built++
                        client
                    }
                }

            for (name in listOf("d/testls", "id/testls", "testls.bit", "m@testls.bit")) {
                assertIs<NamecoinResolveOutcome.ServersUnreachable>(resolver.resolveDetailed(name), name)
            }
            assertEquals(0, built)
            assertTrue(client.names.isEmpty())
        }

    @Test
    fun enabledResolutionQueriesTheBuiltBackend() =
        runTest {
            val client = RecordingClient()
            val resolver = resolver { namecoinBackendFor(NamecoinSettings(enabled = true)) { client } }

            val success = assertIs<NamecoinResolveOutcome.Success>(resolver.resolveDetailed("d/testls"))

            assertEquals(PUBKEY, success.result.pubkey)
            assertEquals(listOf("d/testls"), client.names)
        }

    private fun resolver(backend: () -> IElectrumXClient) =
        NamecoinNameResolver(
            electrumxClient =
                object : IElectrumXClient {
                    override suspend fun nameShowWithFallback(
                        identifier: String,
                        servers: List<ElectrumxServer>,
                    ): NameShowResult? = backend().nameShowWithFallback(identifier, servers)
                },
            serverListProvider = { DEFAULT_ELECTRUMX_SERVERS },
        )

    private class RecordingClient : IElectrumXClient {
        val names = mutableListOf<String>()

        override suspend fun nameShowWithFallback(
            identifier: String,
            servers: List<ElectrumxServer>,
        ): NameShowResult {
            names += identifier
            return NameShowResult(
                name = identifier,
                value = """{ "nostr": { "names": { "_": "$PUBKEY", "m": "$PUBKEY" } } }""",
            )
        }
    }

    companion object {
        private const val PUBKEY = "6cdebccabda1dfa058ab85352a79509b592b2bdfa0370325e28ec1cb4f18667d"
    }
}
