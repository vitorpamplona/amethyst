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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.service.zaps.ZapContext
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner

/**
 * The app's [ZapContext]: the account's signer and NIP-65 inbox, and the recipients' Lightning
 * addresses, offers and inboxes from the [Account]'s cache. amy has its own over its store.
 */
class AccountZapContext(
    private val account: Account,
) : ZapContext {
    override val signer: NostrSigner get() = account.signer

    override suspend fun ownInboxRelays(): Set<NormalizedRelayUrl> = account.nip65RelayList.inboxFlow.value

    override suspend fun relayGroupHostsFor(event: Event): Set<NormalizedRelayUrl> = account.cache.relayGroupHostsFor(event)

    override suspend fun lnAddressOf(pubKey: HexKey): String? = account.cache.checkGetOrCreateUser(pubKey)?.lnAddress()

    override suspend fun bolt12OfferOf(pubKey: HexKey): String? =
        account.cache
            .checkGetOrCreateUser(pubKey)
            ?.bolt12Offers()
            ?.firstOrNull()

    override suspend fun inboxRelaysOf(pubKey: HexKey): Set<NormalizedRelayUrl> =
        account.cache
            .checkGetOrCreateUser(pubKey)
            ?.inboxRelays()
            ?.toSet()
            .orEmpty()
}
