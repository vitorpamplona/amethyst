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

import com.vitorpamplona.amethyst.commons.model.preferences.NamecoinSettingsStore
import com.vitorpamplona.amethyst.commons.service.namecoin.NamecoinServices
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxServer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.IElectrumXClient
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NameShowResult
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinBackend
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinLookupException
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient
import javax.net.SocketFactory

/**
 * Namecoin lookups with the saved settings (`amy namecoin settings`), on the apps' own
 * [NamecoinServices]: behind `amy namecoin resolve` and every USER given as `name@domain.bit`.
 */
class AmyNamecoin(
    dataDir: DataDir,
    okHttpClient: OkHttpClient,
    scope: CoroutineScope,
) {
    val settings = NamecoinSettingsStore(AmyPlatformFactories.sharedSettings(dataDir), scope)
    val services = NamecoinServices(settings, scope, SocketFactory::getDefault, { okHttpClient })

    fun resolver(timeoutMs: Long = 20_000L) =
        NamecoinNameResolver(
            lookupTimeoutMs = timeoutMs,
            electrumxClient =
                object : IElectrumXClient {
                    override suspend fun nameShowWithFallback(
                        identifier: String,
                        servers: List<ElectrumxServer>,
                    ): NameShowResult? {
                        val saved = settings.loaded()
                        if (LocalOnly.enabled && saved.backend == NamecoinBackend.ELECTRUMX && !saved.hasCustomServers) {
                            throw NamecoinLookupException.ServersUnreachable(IllegalStateException("${LocalOnly.ENV} is set and no server of your own is saved"))
                        }
                        return services.buildBackend().nameShowWithFallback(identifier, servers)
                    }
                },
            serverListProvider = { settings.customServersOrNull.orEmpty() },
        )
}
