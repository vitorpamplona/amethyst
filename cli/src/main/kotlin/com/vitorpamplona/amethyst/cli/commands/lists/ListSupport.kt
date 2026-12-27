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
package com.vitorpamplona.amethyst.cli.commands.lists

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.commands.ActionSupport
import com.vitorpamplona.amethyst.cli.commands.NoteSupport
import com.vitorpamplona.amethyst.cli.commands.PrivateNotes
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import com.vitorpamplona.amethyst.commons.actions.DeletionActions
import com.vitorpamplona.amethyst.commons.lists.actions.ListDraft
import com.vitorpamplona.amethyst.commons.lists.actions.ListSide
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.LocatedEvent
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.Tag
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import kotlinx.coroutines.CancellationException

/**
 * Reading lists for the list verbs: from the author's relays together with the author's deletions,
 * so a list deleted on another device neither shows up nor comes back. No event building.
 */
internal object ListSupport {
    /** [rest] parsed, refusing a repeated flag and more than [positionals] words (any number without it). */
    fun args(
        rest: Array<String>,
        positionals: Int? = null,
    ): Args =
        Args(rest).also {
            it.rejectRepeated()
            if (positionals != null) it.rejectExtraPositionals(positionals)
        }

    /** The rest of the words after the first [skip], each one also split at its commas. */
    fun words(
        args: Args,
        skip: Int = 0,
    ): List<String> =
        args.positional
            .drop(skip)
            .flatMap { word -> word.split(',').map { it.trim() } }
            .filter { it.isNotEmpty() }

    /** Opens the account for an edit: one that can sign. */
    suspend fun editing(
        dataDir: DataDir,
        block: suspend (Context) -> Int,
    ): Int =
        Context.open(dataDir).use { ctx ->
            if (!ctx.signer.isWriteable()) throw CliFailure("read_only", "this account can't sign (npub-only login)")
            ctx.prepare()
            block(ctx)
        }

    suspend fun reading(
        dataDir: DataDir,
        block: suspend (Context) -> Int,
    ): Int =
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            block(ctx)
        }

    /**
     * The newest version of each of [author]'s events of [kinds], one per address, from their relays
     * and [extra] and else the store. Fails with `no_relay_served` when no relay answered and the
     * store has none: that is "unknown", not an empty list.
     */
    suspend fun read(
        ctx: Context,
        author: HexKey,
        kinds: List<Int>,
        extra: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
        dTag: String? = null,
    ): List<Event> {
        val filter = Filter(kinds = kinds, authors = listOf(author), tags = dTag?.let { mapOf("d" to listOf(it)) })
        val served = refresh(ctx, author, filter, ctx.readRelaysOf(author) + extra, timeoutMs)
        val events = stored(ctx, filter)
        if (events.isEmpty() && !served) throw noneServed()
        return events
    }

    /**
     * Brings [author]'s events of [filter] up to date from [relays], then their deletions, so one
     * deleted elsewhere leaves the store. Only the deletions that name them are asked for: an author's
     * whole list of them is long, and a relay that caps it could leave out the one that matters.
     * True when a relay answered.
     */
    suspend fun refresh(
        ctx: Context,
        author: HexKey,
        filter: Filter,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Boolean {
        if (relays.isEmpty()) return false
        val result = ctx.drainResult(relays.associateWith { listOf(filter) }, timeoutMs)
        val answered = result.doneReasons.filterValues { it == "eose" }.keys
        val events = ctx.store.query<Event>(filter)
        if (answered.isEmpty() || events.isEmpty()) return result.anyRelayServed

        fun deleting(
            tag: String,
            values: List<String>,
        ) = values.distinct().chunked(MAX_VALUES).map { Filter(kinds = listOf(DeletionRequestEvent.KIND), authors = listOf(author), tags = mapOf(tag to it)) }
        val deletions = deleting("a", events.map { Address(it.kind, author, (it as? AddressableEvent)?.dTag().orEmpty()).toValue() }) + deleting("e", events.map { it.id })
        ctx.drain(answered.associateWith { deletions }, timeoutMs)
        return true
    }

    private const val MAX_VALUES = 500

    fun noneServed() = CliFailure("no_relay_served", "no relay answered and nothing is stored here")

    /** [author]'s newest event of a plain replaceable [kind], or null, unknown included: for a read it only adds to. */
    suspend fun newestOf(
        ctx: Context,
        author: HexKey,
        kind: Int,
        timeoutMs: Long,
    ): Event? {
        val filter = Filter(kinds = listOf(kind), authors = listOf(author), limit = 1)
        ctx.drain(ctx.readRelaysOf(author).associateWith { listOf(filter) }, timeoutMs)
        return stored(ctx, filter).firstOrNull()
    }

    private suspend fun stored(
        ctx: Context,
        filter: Filter,
    ): List<Event> =
        ctx.store
            .query<Event>(filter)
            .groupBy { (it as? AddressableEvent)?.address()?.toValue() ?: it.id }
            .map { (_, versions) -> versions.maxBy { it.createdAt } }

    /** The account's own newest event of a plain replaceable [kind], for an edit ([ActionSupport.newestOwn]). */
    suspend fun ownList(
        ctx: Context,
        args: Args,
        kind: Int,
        timeoutMs: Long,
    ): Event? = ActionSupport.newestOwn(ctx, args, Filter(kinds = listOf(kind), limit = 1), timeoutMs = timeoutMs)

    /**
     * The account's own newest event at [kind] and [dTag], for an edit. Its deletions are read
     * with it, so an edit does not bring back a list another device deleted.
     */
    suspend fun ownSet(
        ctx: Context,
        args: Args,
        kind: Int,
        dTag: String,
        timeoutMs: Long,
    ): Event? {
        val address = Address(kind, ctx.identity.pubKeyHex, dTag)
        val deletions = Filter(kinds = listOf(DeletionRequestEvent.KIND), authors = listOf(address.pubKeyHex), tags = mapOf("a" to listOf(address.toValue())))
        return ActionSupport.newestOwn(ctx, Filter(kinds = listOf(kind), tags = mapOf("d" to listOf(dTag)), limit = 1), RawEventSupport.relayFlag(args), timeoutMs, alongside = listOf(deletions))
    }

    /** When the account last deleted [address], as the store knows it after [ownSet]. */
    suspend fun deletedAt(
        ctx: Context,
        address: Address,
    ): Long? =
        ctx.store
            .query<Event>(Filter(kinds = listOf(DeletionRequestEvent.KIND), authors = listOf(address.pubKeyHex), tags = mapOf("a" to listOf(address.toValue()))))
            .maxOfOrNull { it.createdAt }

    /** All of the account's own sets of [kind] the store holds. */
    suspend fun storedSets(
        ctx: Context,
        kind: Int,
    ): List<Event> = stored(ctx, Filter(kinds = listOf(kind), authors = listOf(ctx.identity.pubKeyHex)))

    /** The draft an edit starts from; `decrypt_failed` when the private half can't be read, so it is never dropped. */
    suspend fun draft(
        ctx: Context,
        event: Event?,
    ): ListDraft =
        try {
            ListDraft.of(event, ctx.signer)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw CliFailure("decrypt_failed", "could not read the list's private entries; nothing was changed")
        }

    /** A list as it is shown: its entries by half, [privateUnreadable] when ours but not decrypted. */
    class Shown(
        val public: List<Tag>,
        val private: List<Tag>,
        val privateUnreadable: Boolean,
    )

    /** Someone else's private half is encrypted to them, so only the public one is shown. */
    suspend fun shown(
        ctx: Context,
        event: Event?,
    ): Shown {
        if (event == null) return Shown(emptyList(), emptyList(), false)
        if (event.pubKey != ctx.identity.pubKeyHex) return Shown(event.tags.toList(), emptyList(), false)
        return try {
            val draft = ListDraft.of(event, ctx.signer)
            Shown(draft.publicTags, draft.privateTags, false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Shown(event.tags.toList(), emptyList(), true)
        }
    }

    fun notFound(message: String) = CliFailure("not_found", message)

    /** Asks every relay that has [event] to delete it (NIP-09), all its versions for an addressable one. */
    suspend fun delete(
        ctx: Context,
        event: Event,
        relays: Set<NormalizedRelayUrl>,
        fields: () -> Map<String, Any?>,
    ): Int = ActionSupport.sendSigned(ctx, DeletionActions.delete(listOf(event), ctx.signer).single(), relays) { fields() }

    /**
     * For every relay [people] write to, whom of them to ask there: the outbox model, a few
     * relays each. Someone with no write relay we can reach is asked for on our own.
     */
    suspend fun writersPerRelay(
        ctx: Context,
        people: Set<HexKey>,
        timeoutMs: Long,
    ): Map<NormalizedRelayUrl, Set<HexKey>> {
        if (people.isEmpty()) return emptyMap()
        val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
        notes.addUsers(people, fetchMissing = true)
        val perRelay = HashMap<NormalizedRelayUrl, MutableSet<HexKey>>()
        val own = ctx.inboxRelays() + ctx.outboxRelays()
        people.forEach { person ->
            val writes = ctx.dialable(notes.user(person).outboxRelays().orEmpty()).take(RELAYS_PER_WRITER)
            writes.ifEmpty { own }.forEach { perRelay.getOrPut(it) { HashSet() }.add(person) }
        }
        return perRelay
    }

    private const val RELAYS_PER_WRITER = 3

    fun naddr(address: Address): String? = NAddress.createOrNull(address.kind, address.pubKeyHex, address.dTag, null)

    /**
     * The event [ref] names (hex, note, nevent, naddr or `kind:pubkey:d`): the store, then the relays
     * it names, `--relay`, its author's outbox and the ones amy reads from.
     */
    suspend fun locate(
        ctx: Context,
        args: Args,
        ref: String,
        timeoutMs: Long,
    ): LocatedEvent? {
        val named = eventRef(ctx, args, ref)
        named.filter.ids?.forEach { PrivateNotes.refuseToAsk(ctx, it) }
        return EventLocator.locate(NoteSupport.access(ctx), named, refresh = false, timeoutMs = timeoutMs)
    }

    private suspend fun eventRef(
        ctx: Context,
        args: Args,
        ref: String,
    ): EventRef {
        val extra = RawEventSupport.queryTargets(ctx, args)
        val named = ActionSupport.address(ref)
        if (named != null) {
            val a = named.address
            val filter =
                Filter(
                    kinds = listOf(a.kind),
                    authors = listOf(a.pubKeyHex),
                    tags = if (a.kind.isAddressable()) mapOf("d" to listOf(a.dTag)) else null,
                    limit = 1,
                )
            return EventRef(ref, filter, named.relays, a.pubKeyHex).with(extra)
        }
        return EventRef.parse(ref).with(extra)
    }

    private fun EventRef.with(extra: Set<NormalizedRelayUrl>) = EventRef(input, filter, hints + extra, author)

    /** `--private` / `--public`: the half to put entries in, moving those already in the other one. */
    fun sideFlag(args: Args): ListSide? {
        val private = args.bool("private")
        val public = args.bool("public")
        require(!private || !public) { "--private and --public exclude each other" }
        return if (private) {
            ListSide.PRIVATE
        } else if (public) {
            ListSide.PUBLIC
        } else {
            null
        }
    }
}
