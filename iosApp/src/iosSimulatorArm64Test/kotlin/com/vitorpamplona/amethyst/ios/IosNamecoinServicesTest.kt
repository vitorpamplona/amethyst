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
package com.vitorpamplona.amethyst.ios

import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.DEFAULT_ELECTRUMX_SERVERS
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.NamecoinSettings
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.TOR_ELECTRUMX_SERVERS
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Fetcher
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxServer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.IElectrumXClient
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NameShowResult
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinBackend
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinCoreRpcConfig
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinLookupException
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinResolveOutcome
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ServerTestResult
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class IosNamecoinServicesTest {
    @Test
    fun directNameResolutionUsesDefaultsAndParsesRecord() =
        runTest {
            val client = RecordingClient { name, _ -> record(name) }
            val services = services(client)

            val outcome = services.resolver.resolveDetailed("d/testls")

            val success = assertIs<NamecoinResolveOutcome.Success>(outcome)
            assertEquals(PUBKEY, success.result.pubkey)
            assertEquals(listOf("d/testls"), client.names)
            assertEquals(listOf(DEFAULT_ELECTRUMX_SERVERS), client.serverLists)
        }

    @Test
    fun namecoinNip05UsesResolverInsteadOfHttps() =
        runTest {
            val client = RecordingClient { name, _ -> record(name) }
            val services = services(client)
            var httpsFetches = 0
            val nip05 =
                Nip05Client(
                    fetcher =
                        object : Nip05Fetcher {
                            override suspend fun fetch(url: String): String {
                                httpsFetches += 1
                                error("Namecoin NIP-05 must not use HTTPS: $url")
                            }
                        },
                    namecoinResolverBuilder = { services.resolver },
                )
            val id = Nip05Id("m", "testls.bit")

            val result = nip05.get(id)

            assertNotNull(result)
            assertEquals(PUBKEY, result.pubkey)
            assertEquals(listOf("wss://relay.example.com"), result.relays)
            assertTrue(nip05.verify(id, PUBKEY))
            assertFalse(nip05.verify(id, OTHER_PUBKEY))
            assertEquals(0, httpsFetches)
            assertEquals(listOf("d/testls", "d/testls", "d/testls"), client.names)
        }

    @Test
    fun customServersStayExclusiveWithoutOptInFallback() =
        runTest {
            val client =
                RecordingClient { _, _ ->
                    throw NamecoinLookupException.ServersUnreachable()
                }
            val settings = NamecoinSettings(customServers = listOf("custom.example:50002"))
            val outcome = services(client, settings = { settings }).resolver.resolveDetailed("d/testls")

            assertIs<NamecoinResolveOutcome.ServersUnreachable>(outcome)
            assertEquals(1, client.names.size)
            assertEquals(
                "custom.example",
                client.serverLists
                    .single()
                    .single()
                    .host,
            )
        }

    @Test
    fun customFailureFallsBackOnlyWhenEnabled() =
        runTest {
            val client =
                RecordingClient { name, servers ->
                    if (servers.singleOrNull()?.host == "custom.example") {
                        throw NamecoinLookupException.ServersUnreachable()
                    } else {
                        record(name)
                    }
                }
            val settings =
                NamecoinSettings(
                    customServers = listOf("custom.example:50002"),
                    fallbackToDefaultElectrumx = true,
                )

            val outcome = services(client, settings = { settings }).resolver.resolveDetailed("d/testls")

            assertIs<NamecoinResolveOutcome.Success>(outcome)
            assertEquals(2, client.names.size)
            assertEquals("custom.example", client.serverLists[0].single().host)
            assertEquals(DEFAULT_ELECTRUMX_SERVERS, client.serverLists[1])
        }

    @Test
    fun routeChangeSelectsTorServersForNextLookup() =
        runTest {
            var tor = false
            val client = RecordingClient { name, _ -> record(name) }
            val services = services(client, useTor = { tor })

            services.resolver.resolveDetailed("d/testls")
            tor = true
            services.resolver.resolveDetailed("d/testls")

            assertEquals(DEFAULT_ELECTRUMX_SERVERS, client.serverLists[0])
            assertEquals(TOR_ELECTRUMX_SERVERS, client.serverLists[1])
        }

    @Test
    fun unavailableIsNotReportedAsMissingName() =
        runTest {
            val missing = RecordingClient { _, _ -> null }
            assertIs<NamecoinResolveOutcome.NameNotFound>(services(missing).resolver.resolveDetailed("d/testls"))

            val unavailable =
                RecordingClient { _, _ ->
                    throw NamecoinLookupException.ServersUnreachable()
                }
            assertIs<NamecoinResolveOutcome.ServersUnreachable>(services(unavailable).resolver.resolveDetailed("d/testls"))
        }

    @Test
    fun disabledResolutionDoesNotQueryServers() =
        runTest {
            val client = RecordingClient { name, _ -> record(name) }
            val settings = NamecoinSettings(enabled = false)

            val outcome = services(client, settings = { settings }).resolver.resolveDetailed("d/testls")

            assertIs<NamecoinResolveOutcome.ServersUnreachable>(outcome)
            assertTrue(client.names.isEmpty())
        }

    @Test
    fun coreRpcIsExplicitlyUnavailableAndFallbackIsOptIn() =
        runTest {
            val client = RecordingClient { name, _ -> record(name) }
            val settings = NamecoinSettings(backend = NamecoinBackend.NAMECOIN_CORE_RPC)
            val services = services(client, settings = { settings })

            assertIs<NamecoinResolveOutcome.ServersUnreachable>(services.resolver.resolveDetailed("d/testls"))
            assertTrue(client.names.isEmpty())
            val probe = services.probeCoreRpc(NamecoinCoreRpcConfig())
            assertFalse(probe.success)
            assertEquals(IosNamecoinServices.CORE_RPC_UNAVAILABLE, probe.error)

            val withFallback = settings.copy(fallbackToDefaultElectrumx = true)
            val fallbackOutcome = services(client, settings = { withFallback }).resolver.resolveDetailed("d/testls")
            assertIs<NamecoinResolveOutcome.Success>(fallbackOutcome)
            assertEquals(listOf("d/testls"), client.names)
        }

    @Test
    fun cancellationPropagatesInsteadOfBecomingNotFound() =
        runTest {
            val client =
                RecordingClient { _, _ ->
                    throw CancellationException("cancelled by test")
                }

            assertFailsWith<CancellationException> {
                services(client).resolver.resolveDetailed("d/testls")
            }
        }

    @Test
    fun settingsControlsDelegateToLiveElectrumXClient() =
        runTest {
            val server = ElectrumxServer("custom.example", 50002)
            var tested: ElectrumxServer? = null
            var pinned: String? = null
            val services =
                IosNamecoinServices(
                    settings = { NamecoinSettings.DEFAULT },
                    electrumXClient = RecordingClient { name, _ -> record(name) },
                    useTor = { false },
                    testServer = {
                        tested = it
                        ServerTestResult(server = it, success = true, responseTimeMs = 12)
                    },
                    pinCertificate = { pinned = it },
                )

            val result = services.testElectrumxServer(server)
            services.addPinnedCert("pem")

            assertTrue(result.success)
            assertEquals(server, tested)
            assertEquals("pem", pinned)
        }

    private fun services(
        client: IElectrumXClient,
        settings: () -> NamecoinSettings = { NamecoinSettings.DEFAULT },
        useTor: () -> Boolean = { false },
    ) = IosNamecoinServices(
        settings = settings,
        electrumXClient = client,
        useTor = useTor,
        testServer = { ServerTestResult(server = it, success = true, responseTimeMs = 1) },
        pinCertificate = {},
    )

    private class RecordingClient(
        private val handler: suspend (String, List<ElectrumxServer>) -> NameShowResult?,
    ) : IElectrumXClient {
        val names = mutableListOf<String>()
        val serverLists = mutableListOf<List<ElectrumxServer>>()

        override suspend fun nameShowWithFallback(
            identifier: String,
            servers: List<ElectrumxServer>,
        ): NameShowResult? {
            names += identifier
            serverLists += servers
            return handler(identifier, servers)
        }
    }

    companion object {
        private const val PUBKEY = "6cdebccabda1dfa058ab85352a79509b592b2bdfa0370325e28ec1cb4f18667d"
        private const val OTHER_PUBKEY = "aaaa000000000000000000000000000000000000000000000000000000000001"

        private fun record(name: String) =
            NameShowResult(
                name = name,
                value =
                    """
                    {
                      "nostr": {
                        "names": { "m": "$PUBKEY" },
                        "relays": { "$PUBKEY": ["wss://relay.example.com"] }
                      }
                    }
                    """.trimIndent(),
            )
    }
}
