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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent

/**
 * Glue the content verbs that publish through commons' `*Templates` share: naming an addressable
 * event on the command line and loading it (store first, then the relays). No event building.
 */
object ActionSupport {
    /** An addressable event as typed: `naddr1…` (with its relays) or `<kind>:<pubkey>:<d>`. */
    fun address(input: String): RawEventSupport.AddressRef? {
        val trimmed = input.trim().removePrefix("nostr:")
        if (trimmed.startsWith("naddr1")) return NAddress.parse(trimmed)?.let { RawEventSupport.AddressRef(it.address(), it.relay.toSet()) }
        return Address.parse(trimmed)?.let { RawEventSupport.AddressRef(it, emptySet()) }
    }

    /** The latest event at [ref], from the store, else drained from the query relays plus the ones the `naddr` names. */
    suspend fun load(
        ctx: Context,
        ref: RawEventSupport.AddressRef,
        args: Args,
    ): Event? {
        val a = ref.address
        val filter = Filter(kinds = listOf(a.kind), authors = listOf(a.pubKeyHex), tags = mapOf("d" to listOf(a.dTag)), limit = 1)
        ctx.store
            .query<Event>(filter)
            .maxByOrNull { it.createdAt }
            ?.let { return it }
        ctx.drain((RawEventSupport.queryTargets(ctx, args) + ref.relays).associateWith { listOf(filter) })
        return ctx.store.query<Event>(filter).maxByOrNull { it.createdAt }
    }

    /** Every event matching [filter] on the query relays and [extra], after a drain. */
    suspend fun <T : Event> collect(
        ctx: Context,
        args: Args,
        filter: Filter,
        extra: Set<NormalizedRelayUrl> = emptySet(),
    ): List<T> {
        ctx.drain((RawEventSupport.queryTargets(ctx, args) + extra).associateWith { listOf(filter) })
        return ctx.store.query(filter)
    }

    /** The NIP-65 read relays of [users], drained from the query relays: where a note that tags them goes. */
    suspend fun inboxesOf(
        ctx: Context,
        args: Args,
        users: Collection<HexKey>,
    ): Set<NormalizedRelayUrl> {
        if (users.isEmpty()) return emptySet()
        val filter = Filter(kinds = listOf(AdvertisedRelayListEvent.KIND), authors = users.toList())
        return collect<AdvertisedRelayListEvent>(ctx, args, filter)
            .groupBy { it.pubKey }
            .values
            .flatMap { lists ->
                lists
                    .maxBy { it.createdAt }
                    .allReadRelaysNorm()
                    .orEmpty()
                    .filter { it.isDialableFromOthers() }
            }.toSet()
    }
}
