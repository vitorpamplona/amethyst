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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient

/** An [Account] wired as the app wires one, on the global [LocalCache], for the tools' live tests. */
internal fun testAccount(
    signer: NostrSignerInternal,
    client: INostrClient,
    scope: CoroutineScope,
    /** Relays set as the account's local relays, which count as its inbox, DM and home relays. */
    localRelays: Set<String> = emptySet(),
) = Account(
    settings = AccountSettings(signer.keyPair).also { if (localRelays.isNotEmpty()) it.updateLocalRelayServers(localRelays) },
    signer = signer,
    geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.Loading) },
    nwcFilterAssembler = { NWCPaymentFilterAssembler(client) },
    cashuMintDirectoryFilterAssembler = { CashuMintDirectoryFilterAssembler(client) },
    cashuMintTransport = OkHttpMintTransport { OkHttpClient() },
    otsResolverBuilder = { EmptyOtsResolverBuilder.build() },
    cache = LocalCache,
    client = client,
    scope = scope,
    appVersion = "test",
    encryptionKeyCache = EncryptionKeyCache(),
    saveSettings = {},
    marmotNotifier = { MarmotGroupNotifier.None },
    nip46Consent = Nip46ConsentPrompter.Unanswered,
    geohashIdentityStore = InMemoryGeohashIdentityStore(),
)
