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

import com.vitorpamplona.amethyst.cli.commands.NoteSupport
import com.vitorpamplona.amethyst.commons.clink.ClinkTransport
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.amethyst.commons.service.lnurl.OkHttpLnurlTransport
import com.vitorpamplona.amethyst.commons.service.zaps.OneShotZapContext
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent

/*
 * The payment ports amy hands to the shared commons code: the same LNURL, zap, CLINK and
 * NWC paths the app runs, over amy's store, relays and HTTP client instead of the app's
 * Account. Extensions here rather than members of [Context], which stays the graph's.
 */

/** LNURL HTTP over amy's client, so `AMY_LOCAL_ONLY` and the DNS cache cover it like relay sockets. */
internal fun Context.lnurlTransport(): LnurlHttpTransport = OkHttpLnurlTransport { okhttp }

/** The app's LNURL-pay resolver (`LightningInvoiceResolver`) over [lnurlTransport]. */
internal fun Context.invoiceResolver(): LightningInvoiceResolver = LightningInvoiceResolver(lnurlTransport())

/**
 * The [com.vitorpamplona.amethyst.commons.service.zaps.ZapContext] amy zaps with: its signer,
 * its NIP-65 inbox ([Context.nip65ReadRelays]) for receipts, and people's profiles, relay lists
 * and offers from the store, fetched once when missing.
 */
internal fun Context.zapContext(
    timeoutMs: Long,
    includeOffers: Boolean = false,
): OneShotZapContext =
    OneShotZapContext(
        access = NoteSupport.access(this),
        signer = signer,
        ownInbox = { nip65ReadRelays() },
        groupHosts = { event -> relayGroupHostsOf(event) },
        timeoutMs = timeoutMs,
        includeOffers = includeOffers,
    )

/**
 * The host relays of the NIP-29 group [event] belongs to, as this account's kind:10009 group
 * list names them: amy's view of the app's joined-room registry.
 */
internal suspend fun Context.relayGroupHostsOf(event: Event): Set<NormalizedRelayUrl> {
    val groupId = event.groupId() ?: return emptySet()
    val list = latestReplaceable(identity.pubKeyHex, SimpleGroupListEvent.KIND) as? SimpleGroupListEvent ?: return emptySet()
    val groups = list.publicGroups() + (list.privateGroups(signer) ?: emptyList())
    return groups.filter { it.groupId == groupId }.mapNotNullTo(mutableSetOf()) { RelayUrlNormalizer.normalizeOrNull(it.relayUrl) }
}

/** amy's [ClinkTransport]: one request/response over its own relay connection. */
internal fun Context.clinkTransport(): ClinkTransport = ClinkTransport { request, relays, responseFilter, timeoutMs -> requestResponse(request, relays, responseFilter, timeoutMs) }
