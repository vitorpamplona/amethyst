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
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport.AddressRef
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListDecryptionCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent

/**
 * What the `amy muteset` verbs share: reading SET, fetching sets and the subscription list from
 * the relays, and the `--json` shape of a set. No rule of the feature is decided here: edits go
 * through commons `MuteSetActions`, sets are read through commons [OwnedMuteSet], the subscription
 * entries through commons [SubscribedMuteSetsListDecryptionCache].
 */
internal object MuteSetSupport {
    /**
     * [rest] parsed, refusing a repeated flag (several values go comma-separated in one) and more
     * than [positionals] positionals. `--subscribe` takes no value.
     */
    fun args(
        rest: Array<String>,
        positionals: Int,
    ): Args =
        Args(rest, booleanFlags = setOf("subscribe")).also {
            it.rejectRepeated()
            it.rejectExtraPositionals(positionals)
        }

    /** A comma-separated list, trimmed, without empty items. */
    fun commaList(raw: String): List<String> = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** One of the user's sets by `d` tag, any set as `naddr1…` or `<kind>:<pubkey>:<d>`; null when [input] is none of those. */
    fun resolve(
        ctx: Context,
        input: String,
    ): AddressRef? = RawEventSupport.resolveAddress(input, MuteSetEvent.KIND, ctx.identity.pubKeyHex)

    fun own(address: Address) = AddressRef(address, emptySet())

    fun badSet(input: String) = Output.error("bad_args", "not a mute set: '$input' (expected your set's d tag, naddr1…, or ${MuteSetEvent.KIND}:<pubkey>:<d>)")

    fun notFound(address: Address) = Output.error("not_found", "no mute set at ${address.toValue()}")

    /**
     * The newest version of each set at [refs] that the relays and the local store hold, null for
     * a set they do not hold. The authors' deletions of those sets are fetched too, so a set deleted
     * since amy last saw it is dropped from the store rather than shown.
     */
    suspend fun fetchSets(
        ctx: Context,
        refs: Collection<AddressRef>,
        timeoutMs: Long,
    ): Map<Address, MuteSetEvent?> {
        // One set filter and one deletion filter per relay, over every set that relay is asked for.
        val byRelay = HashMap<NormalizedRelayUrl, MutableSet<Address>>()
        for ((author, authorRefs) in refs.groupBy { it.address.pubKeyHex }) {
            val relays = ctx.readRelaysOf(author) + authorRefs.flatMap { it.relays }
            for (relay in relays) byRelay.getOrPut(relay) { HashSet() }.addAll(authorRefs.map { it.address })
        }
        val filters =
            byRelay.mapValues { (_, addresses) ->
                val authors = addresses.map { it.pubKeyHex }.distinct()
                listOf(
                    Filter(kinds = listOf(MuteSetEvent.KIND), authors = authors, tags = mapOf("d" to addresses.map { it.dTag }.distinct())),
                    Filter(kinds = listOf(DeletionRequestEvent.KIND), authors = authors, tags = mapOf("a" to addresses.map { it.toValue() })),
                )
            }
        if (filters.isNotEmpty()) ctx.drain(filters, timeoutMs)
        return refs.associate { it.address to storedSet(ctx, it.address) }
    }

    suspend fun fetchSet(
        ctx: Context,
        ref: AddressRef,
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
     * [known] true means the account has none; with [known] false nobody could say, and a write
     * must not start a new list over one it could not see. When no relay answers but the store
     * holds a version from an earlier run, an edit builds on that one, as the app builds on its
     * saved copy.
     */
    class SubscriptionListRead(
        val list: SubscribedMuteSetsListEvent?,
        val known: Boolean,
    )

    const val LIST_NOT_KNOWN = "no relay of your relay list answered for your subscription list"

    /**
     * Reads the list from the account's own write relays ([Context.ownWriteRelays], which looks
     * for the account's relay list first on a fresh machine). Not the outbox fallback: a default
     * relay answering "none" says nothing about the relays the account writes to.
     */
    suspend fun fetchSubscriptionList(
        ctx: Context,
        timeoutMs: Long,
    ): SubscriptionListRead {
        val self = ctx.identity.pubKeyHex
        val filter = Filter(kinds = listOf(SubscribedMuteSetsListEvent.KIND), authors = listOf(self), limit = 1)
        val relays = ctx.ownWriteRelays()
        val answered = relays.isNotEmpty() && ctx.drainResult(relays.associateWith { listOf(filter) }, timeoutMs).anyRelayServed
        val list = ctx.latestReplaceable(self, SubscribedMuteSetsListEvent.KIND) as? SubscribedMuteSetsListEvent
        return SubscriptionListRead(list, known = list != null || answered)
    }

    /** The subscription entries in the app's order, or null when the private part cannot be decrypted. */
    suspend fun entries(
        ctx: Context,
        list: SubscribedMuteSetsListEvent,
    ): List<AddressBookmark>? = SubscribedMuteSetsListDecryptionCache(ctx.signer).subscribedMuteSetsIfReadInFull(list)

    fun naddr(address: Address): String? = NAddress.createOrNull(address.kind, address.pubKeyHex, address.dTag, null)

    /** What the set hides besides words, as hex pubkeys, lowercase hashtags and hex thread roots. */
    fun entries(set: OwnedMuteSet): Map<String, Any?> =
        mapOf(
            "users" to set.entries.users.toList(),
            "hashtags" to set.entries.hashtags.toList(),
            "threads" to set.entries.threads.toList(),
        )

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
            "entry_count" to set.entries.size,
            "event_id" to event.id,
            "created_at" to event.createdAt,
        )
}
