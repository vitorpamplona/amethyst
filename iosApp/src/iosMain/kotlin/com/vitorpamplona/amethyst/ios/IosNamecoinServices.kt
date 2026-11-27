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
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.NAMECOIN_LOOKUP_TIMEOUT_MS
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.NamecoinSettings
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.TOR_ELECTRUMX_SERVERS
import com.vitorpamplona.amethyst.commons.service.namecoin.NamecoinClients
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.CompositeNamecoinBackend
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxNameBackend
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxServer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.IElectrumXClient
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NameShowResult
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinBackend
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinCoreRpcConfig
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinLookupException
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameBackend
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.RpcProbeResult
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ServerTestResult

/** The configured Namecoin resolver and the live ElectrumX controls the shared settings screen uses. */
class IosNamecoinServices(
    private val settings: () -> NamecoinSettings,
    private val electrumXClient: IElectrumXClient,
    private val useTor: () -> Boolean,
    private val testServer: suspend (ElectrumxServer) -> ServerTestResult,
    private val pinCertificate: (String) -> Unit,
) : NamecoinClients {
    private fun defaultServers(): List<ElectrumxServer> = if (useTor()) TOR_ELECTRUMX_SERVERS else DEFAULT_ELECTRUMX_SERVERS

    private fun configuredServers(): List<ElectrumxServer> = settings().toElectrumxServers() ?: defaultServers()

    /** Build per lookup so changes to the settings or Tor route apply to the very next request. */
    private fun buildBackend(): IElectrumXClient {
        val current = settings()
        if (!current.enabled) return unavailableBackend("Namecoin resolution is disabled")

        val custom = current.toElectrumxServers()
        val defaults = defaultServers()
        val customExBackend = custom?.let { servers -> ElectrumxNameBackend(electrumXClient) { servers } }
        val defaultExBackend = ElectrumxNameBackend(electrumXClient) { defaults }

        return when (current.backend) {
            NamecoinBackend.ELECTRUMX -> {
                CompositeNamecoinBackend(
                    primary = customExBackend ?: defaultExBackend,
                    defaultElectrumx = if (customExBackend != null) defaultExBackend else null,
                    policy = current.toFallbackPolicy(),
                )
            }

            NamecoinBackend.NAMECOIN_CORE_RPC -> {
                // Core RPC has no iOS HTTP client yet. Say so, and only leak the lookup to an
                // ElectrumX backend when the user's explicit fallback settings allow it.
                CompositeNamecoinBackend(
                    primary =
                        NamecoinNameBackend {
                            throw NamecoinLookupException.ServersUnreachable(IllegalStateException(CORE_RPC_UNAVAILABLE))
                        },
                    customElectrumx = customExBackend,
                    defaultElectrumx = defaultExBackend,
                    policy = current.toFallbackPolicy(),
                    isPrimaryCoreRpc = true,
                )
            }
        }
    }

    val resolver: NamecoinNameResolver =
        NamecoinNameResolver(
            lookupTimeoutMs = NAMECOIN_LOOKUP_TIMEOUT_MS,
            electrumxClient =
                object : IElectrumXClient {
                    override suspend fun nameShowWithFallback(
                        identifier: String,
                        servers: List<ElectrumxServer>,
                    ): NameShowResult? = buildBackend().nameShowWithFallback(identifier, servers)
                },
            serverListProvider = ::configuredServers,
        )

    override suspend fun testElectrumxServer(server: ElectrumxServer): ServerTestResult = testServer(server)

    override suspend fun probeCoreRpc(config: NamecoinCoreRpcConfig): RpcProbeResult = RpcProbeResult(success = false, elapsedMs = 0, error = CORE_RPC_UNAVAILABLE)

    override fun addPinnedCert(pem: String) = pinCertificate(pem)

    override fun setCoreRpcConfig(config: NamecoinCoreRpcConfig) {
        // NamecoinSettingsStore persists the config. There is no live Core RPC client on iOS yet.
    }

    private fun unavailableBackend(message: String): IElectrumXClient =
        object : IElectrumXClient {
            override suspend fun nameShowWithFallback(
                identifier: String,
                servers: List<ElectrumxServer>,
            ): NameShowResult? = throw NamecoinLookupException.ServersUnreachable(IllegalStateException(message))
        }

    companion object {
        const val CORE_RPC_UNAVAILABLE = "Namecoin Core RPC is not available on iOS yet; use ElectrumX"
    }
}
