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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListDecryptionCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent

/**
 * What the `amy muteset` verbs share: reading SET, fetching sets and the subscription list from
 * the relays, the `--json` shape of a set, and publishing. No rule of the feature is decided here:
 * edits go through commons `MuteSetActions`, sets are read through commons [OwnedMuteSet], the
 * subscription entries through commons [SubscribedMuteSetsListDecryptionCache].
 */
internal object MuteSetSupport {
    /** [rest] parsed, refusing a repeated flag: several values go comma-separated in one. */
    fun args(rest: Array<String>): Args = Args(rest).also { it.rejectRepeated() }

    /** A comma-separated list, trimmed, without empty items. */
    fun commaList(raw: String): List<String> = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** A mute set named on the command line, with the relays an `naddr1…` names. */
    class SetRef(
        val address: Address,
        val relays: Set<NormalizedRelayUrl>,
    )

    /** One of the user's sets by `d` tag, any set as `naddr1…` or `<kind>:<pubkey>:<d>`; null when [input] is none of those. */
    fun resolve(
        ctx: Context,
        input: String,
    ): SetRef? {
        val trimmed = input.trim().removePrefix("nostr:")
        if (trimmed.isEmpty()) return null
        val ref =
            when {
                trimmed.startsWith("naddr1") -> NAddress.parse(trimmed)?.let { SetRef(it.address(), it.relay.toSet()) }
                trimmed.startsWith("${MuteSetEvent.KIND}:") -> Address.parse(trimmed)?.let { SetRef(it, emptySet()) }
                else -> SetRef(MuteSetEvent.createAddress(ctx.identity.pubKeyHex, trimmed), emptySet())
            }
        return ref?.takeIf { it.address.kind == MuteSetEvent.KIND }
    }

    fun badSet(input: String) = Output.error("bad_args", "not a mute set: '$input' (expected your set's d tag, naddr1…, or ${MuteSetEvent.KIND}:<pubkey>:<d>)")

    fun notFound(address: Address) = Output.error("not_found", "no mute set at ${address.toValue()}")

    /**
     * The newest version of each set at [refs] that the relays and the local store hold, or null
     * when there is none. Each author's deletions of those sets are fetched too, so a set deleted
     * since amy last saw it is dropped from the store rather than shown.
     */
    suspend fun fetchSets(
        ctx: Context,
        refs: Collection<SetRef>,
        timeoutMs: Long,
    ): Map<Address, MuteSetEvent?> {
        val filters = HashMap<NormalizedRelayUrl, MutableList<Filter>>()
        for ((author, authorRefs) in refs.groupBy { it.address.pubKeyHex }) {
            val addresses = authorRefs.map { it.address }
            val authorFilters =
                listOf(
                    Filter(kinds = listOf(MuteSetEvent.KIND), authors = listOf(author), tags = mapOf("d" to addresses.map { it.dTag })),
                    Filter(kinds = listOf(DeletionRequestEvent.KIND), authors = listOf(author), tags = mapOf("a" to addresses.map { it.toValue() })),
                )
            for (relay in ctx.readRelaysOf(author) + authorRefs.flatMap { it.relays }) {
                filters.getOrPut(relay) { mutableListOf() }.addAll(authorFilters)
            }
        }
        if (filters.isNotEmpty()) ctx.drain(filters, timeoutMs)
        return refs.associate { it.address to storedSet(ctx, it.address) }
    }

    suspend fun fetchSet(
        ctx: Context,
        ref: SetRef,
        timeoutMs: Long,
    ): MuteSetEvent? = fetchSets(ctx, listOf(ref), timeoutMs)[ref.address]

    private suspend fun storedSet(
        ctx: Context,
        address: Address,
    ): MuteSetEvent? =
        ctx.store
            .query<MuteSetEvent>(Filter(kinds = listOf(address.kind), authors = listOf(address.pubKeyHex), tags = mapOf("d" to listOf(address.dTag))))
            .maxByOrNull { it.createdAt }

    /**
     * The account's subscription list as its relays and the local store hold it. [list] null with
     * [answered] true means the account has none; with [answered] false nobody could say, and a
     * write must not start a new list over one it could not see.
     */
    class SubscriptionListRead(
        val list: SubscribedMuteSetsListEvent?,
        val answered: Boolean,
    ) {
        val known: Boolean get() = list != null || answered
    }

    suspend fun fetchSubscriptionList(
        ctx: Context,
        timeoutMs: Long,
    ): SubscriptionListRead {
        val self = ctx.identity.pubKeyHex
        val filter = Filter(kinds = listOf(SubscribedMuteSetsListEvent.KIND), authors = listOf(self), limit = 1)
        val outbox = ctx.outboxRelays()
        val answered = outbox.isNotEmpty() && ctx.drainResult(outbox.associateWith { listOf(filter) }, timeoutMs).anyRelayServed
        return SubscriptionListRead(ctx.latestReplaceable(self, SubscribedMuteSetsListEvent.KIND) as? SubscribedMuteSetsListEvent, answered)
    }

    const val LIST_NOT_KNOWN = "no relay answered for your subscription list"

    /** The subscription entries in the app's order, or null when the private part cannot be decrypted. */
    suspend fun entries(
        ctx: Context,
        list: SubscribedMuteSetsListEvent,
    ): List<AddressBookmark>? = SubscribedMuteSetsListDecryptionCache(ctx.signer).subscribedMuteSetsIfReadInFull(list)

    fun naddr(address: Address): String? = NAddress.createOrNull(address.kind, address.pubKeyHex, address.dTag, null)

    /** A set's `--json` shape, read as the app reads it ([OwnedMuteSet]). */
    fun summary(event: MuteSetEvent): Map<String, Any?> = summary(event, OwnedMuteSet.of(event))

    fun summary(
        event: MuteSetEvent,
        set: OwnedMuteSet,
    ): Map<String, Any?> =
        mapOf(
            "d_tag" to set.identifier,
            "address" to set.address.toValue(),
            "naddr" to naddr(set.address),
            "author" to event.pubKey,
            "title" to set.title,
            "description" to set.description,
            "word_count" to set.distinctWords.size,
            "event_id" to event.id,
            "created_at" to event.createdAt,
        )

    suspend fun requireOutbox(ctx: Context): Set<NormalizedRelayUrl>? = ctx.outboxRelays().ifEmpty { null }

    fun noRelays() = Output.error("no_relays", EmojiCommands.NO_RELAYS)

    /** Publishes [event] to [relays] and emits [fields] with the publish result; a total rejection is the exit code. */
    suspend fun publish(
        ctx: Context,
        event: Event,
        relays: Set<NormalizedRelayUrl>,
        fields: Map<String, Any?>,
    ): Int {
        val ack = ctx.publish(event, relays)
        RawEventSupport.publishGuard(ack, event.id)?.let { return it }
        Output.emit(fields + mapOf("event_id" to event.id, "created_at" to event.createdAt) + RawEventSupport.ackFields(ack))
        return 0
    }
}
