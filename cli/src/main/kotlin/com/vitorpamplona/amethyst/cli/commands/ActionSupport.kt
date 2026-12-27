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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relays.dialableReadRelays
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import java.io.File

/**
 * Glue the content verbs that publish through commons' `*Templates` share: naming an addressable
 * event on the command line and loading it (store first, then the relays). No event building.
 */
object ActionSupport {
    /**
     * [event] with the relay hint the app's `Note.toEventHint` would write: amy's store keeps no
     * record of which relay served it, so its author's write relay stands in
     * ([EventLocator.storedHints]).
     */
    suspend fun <T : Event> hinted(
        ctx: Context,
        event: T,
    ): EventHintBundle<T> {
        val relay = EventLocator.storedHints(NoteSupport.access(ctx), event).firstOrNull()
        return EventHintBundle(event, relay, relay)
    }

    /** An addressable event as typed: `naddr1…` (with its relays) or `<kind>:<pubkey>:<d>`. */
    fun address(input: String): RawEventSupport.AddressRef? {
        val trimmed = input.trim().removePrefix("nostr:")
        if (trimmed.startsWith("naddr1")) return NAddress.parse(trimmed)?.let { RawEventSupport.AddressRef(it.address(), it.relay.toSet()) }
        return Address.parse(trimmed)?.let { RawEventSupport.AddressRef(it, emptySet()) }
    }

    /** [event]'s `naddr1…`, to print next to its coordinate. */
    fun naddr(event: AddressableEvent): String = event.address().let { NAddress.create(it.kind, it.pubKeyHex, it.dTag, null) }

    /**
     * The newest version of one of this account's own replaceable events that [filter] matches, for an edit that
     * publishes a full replacement: asked of `--relay` and the account's outbox even when the store
     * holds a copy, since that one misses whatever the user changed on another device. Null means a relay
     * answered and none exists.
     *
     * Fails with `no_relays` when no relay answered: "could not check" read as "there is none"
     * would replace the user's list with the one entry being added.
     */
    suspend fun newestOwn(
        ctx: Context,
        args: Args,
        filter: Filter,
        extra: Set<NormalizedRelayUrl> = emptySet(),
        timeoutMs: Long = OWN_READ_TIMEOUT_MS,
    ): Event? = newestOwn(ctx, filter, RawEventSupport.relayFlag(args) + extra, timeoutMs)

    /** [newestOwn] for a verb whose `--relay` is not where it publishes: asks the outbox and [extra], and for [alongside] in the same request. */
    suspend fun newestOwn(
        ctx: Context,
        filter: Filter,
        extra: Set<NormalizedRelayUrl> = emptySet(),
        timeoutMs: Long = OWN_READ_TIMEOUT_MS,
        alongside: List<Filter> = emptyList(),
    ): Event? {
        val mine = filter.copy(authors = listOf(ctx.identity.pubKeyHex))
        // Without our own relay list the outbox is a stock set that may never have seen this event.
        val knowsOutbox = ctx.relaysOf(ctx.identity.pubKeyHex) != null || ctx.refreshOwnRelayList()
        val relays = ctx.outboxRelays() + extra
        val served = knowsOutbox && relays.isNotEmpty() && ctx.drainResult(relays.associateWith { listOf(mine) + alongside }, timeoutMs).anyRelayServed
        if (!served) {
            throw CliFailure("no_relays", "no relay answered when asked for your current version; nothing was changed")
        }
        return ctx.store.query<Event>(mine).maxByOrNull { it.createdAt }
    }

    /**
     * The latest event at [ref], from the query relays plus the ones the `naddr` names, or the
     * stored copy when none of them answers. One of our own is what the caller edits, so it is
     * read as [newestOwn] does, which fails instead.
     */
    suspend fun load(
        ctx: Context,
        ref: RawEventSupport.AddressRef,
        args: Args,
    ): Event? {
        val a = ref.address
        // A plain replaceable (kind 10003, …) carries no `d` tag for a relay to match.
        val tags = if (a.kind.isAddressable()) mapOf("d" to listOf(a.dTag)) else null
        val filter = Filter(kinds = listOf(a.kind), authors = listOf(a.pubKeyHex), tags = tags, limit = 1)
        if (!ctx.anonymous && a.pubKeyHex == ctx.identity.pubKeyHex) return newestOwn(ctx, args, filter, ref.relays)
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

    /**
     * [collect] for one author's events: asked of `--relay`, else of [author]'s own write relays and
     * ours ([Context.readRelaysOf]). A deleted or replaced event is gone from the store it reads.
     */
    suspend fun <T : Event> collectFrom(
        ctx: Context,
        args: Args,
        author: HexKey,
        filter: Filter,
    ): List<T> {
        val relays = RawEventSupport.relayFlag(args).ifEmpty { if (author == ctx.identity.pubKeyHex) ctx.outboxRelays() else StaticSiteManifests.relaysFor(ctx, author) }
        ctx.drain(relays.associateWith { listOf(filter) })
        return ctx.store.query(filter)
    }

    /**
     * The NIP-65 read relays of [users]: where a note that tags them goes. Read from the store,
     * and drained from the query relays only for the users it has no list of. Someone else's
     * local relays are kept only when they are ours too ([dialableReadRelays] with our relays),
     * the rule `Nip17WrapRelays` applies.
     */
    suspend fun inboxesOf(
        ctx: Context,
        args: Args,
        users: Collection<HexKey>,
    ): Set<NormalizedRelayUrl> {
        if (users.isEmpty()) return emptySet()
        // Chunked as every kind:10002 lookup is: a relay caps a filter's authors.
        val stored = AccountSync.relayListFilters(users.toSet()).flatMap { ctx.store.query<AdvertisedRelayListEvent>(it) }
        val missing = users.toSet() - stored.mapTo(HashSet()) { it.pubKey }
        val lists =
            if (missing.isEmpty()) {
                stored
            } else {
                val fetch = AccountSync.relayListFilters(missing)
                ctx.drain(RawEventSupport.queryTargets(ctx, args).associateWith { fetch })
                stored + fetch.flatMap { ctx.store.query<AdvertisedRelayListEvent>(it) }
            }
        val mine = ctx.outboxRelays() + ctx.inboxRelays()
        return lists
            .groupBy { it.pubKey }
            .values
            .flatMap { it.maxBy { list -> list.createdAt }.dialableReadRelays(mine).orEmpty() }
            .toSet()
    }

    /** A long text argument: `--file PATH`, else the positional at [index] (`-` reads stdin). */
    fun text(
        args: Args,
        index: Int,
    ): String? {
        args.flag("file")?.let { return File(it).readText() }
        val arg = args.positionalOrNull(index) ?: return null
        return if (arg == "-") System.`in`.readBytes().decodeToString() else arg
    }

    /**
     * Signs [template] and sends it where the app's broadcast planner sends it (the author's
     * outbox, the inboxes of the people it tags, …) plus [extra], then emits [fields]. One that would
     * name a private note is refused, as by the app.
     */
    suspend fun broadcastLikeTheApp(
        ctx: Context,
        template: EventTemplate<out Event>,
        extra: Set<NormalizedRelayUrl>,
        fields: (Event) -> Map<String, Any?>,
        notes: OneShotNoteCache = OneShotNoteCache(NoteSupport.access(ctx)),
    ): Int {
        PrivateNotes.refuseCitations(ctx, template.tags, template.content)
        val signed: Event = ctx.signer.sign(template)
        return sendLikeTheApp(ctx, signed, emptySet(), fields(signed), alsoTo = extra, notes = notes)
    }

    /**
     * Sends an already signed [signed] where the app's broadcast planner sends it plus [alsoTo], or to
     * [override] alone when given, then emits [fields] and what [after] adds once a relay took it.
     */
    suspend fun sendLikeTheApp(
        ctx: Context,
        signed: Event,
        override: Set<NormalizedRelayUrl>,
        fields: Map<String, Any?>,
        alsoTo: Set<NormalizedRelayUrl> = emptySet(),
        notes: OneShotNoteCache = OneShotNoteCache(NoteSupport.access(ctx)),
        after: suspend () -> Map<String, Any?> = { emptyMap() },
    ): Int {
        val targets =
            override.ifEmpty {
                notes.addUsers(signed.taggedUserIds(), fetchMissing = true)
                val mine = notes.addMine(signed) ?: return Output.error("runtime", "could not cache ${signed.id}")
                NoteSupport.route(ctx, notes) { it.computeRelayListToBroadcast(mine) } + alsoTo
            }
        if (targets.isEmpty()) return RawEventSupport.noRelays()
        return RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind) + fields, after)
    }

    /**
     * [broadcastLikeTheApp], or only to [only] (a verb's `--relay`) when given. [about] are the events
     * [template] points at, which the planner follows: an RSVP reaches the people its appointment
     * invites, a room's new version the people in it.
     */
    suspend fun sendLikeTheApp(
        ctx: Context,
        template: EventTemplate<out Event>,
        only: Set<NormalizedRelayUrl>,
        extra: Set<NormalizedRelayUrl> = emptySet(),
        about: List<Event> = emptyList(),
        fields: (Event) -> Map<String, Any?>,
    ): Int {
        if (only.isNotEmpty()) return sendToOutbox(ctx, template, only, fields)
        val notes = OneShotNoteCache(NoteSupport.access(ctx))
        about.forEach { notes.add(it) }
        notes.addUsers(about.flatMap { it.taggedUserIds() + it.pubKey }, fetchMissing = true)
        return broadcastLikeTheApp(ctx, template, extra, fields, notes)
    }

    /** Where the app's broadcast planner sends [signed], for a verb that publishes several events at once. */
    suspend fun relaysLikeTheApp(
        ctx: Context,
        signed: Event,
    ): Set<NormalizedRelayUrl> {
        val notes = OneShotNoteCache(NoteSupport.access(ctx))
        notes.addUsers(signed.taggedUserIds(), fetchMissing = true)
        val mine = notes.addMine(signed) ?: return emptySet()
        return NoteSupport.route(ctx, notes) { it.computeRelayListToBroadcast(mine) }
    }

    /** Signs [template] and sends it to the user's outbox, or to `--relay` when given, as the app's list and status edits go. */
    suspend fun sendToOutbox(
        ctx: Context,
        template: EventTemplate<out Event>,
        relays: Set<NormalizedRelayUrl>,
        fields: (Event) -> Map<String, Any?>,
    ): Int {
        PrivateNotes.refuseCitations(ctx, template.tags, template.content)
        val signed: Event = ctx.signer.sign(template)
        return sendSigned(ctx, signed, relays, fields)
    }

    /** Sends an already signed [signed] (a list version a quartz builder signed) like [sendToOutbox]. */
    suspend fun sendSigned(
        ctx: Context,
        signed: Event,
        relays: Set<NormalizedRelayUrl>,
        fields: (Event) -> Map<String, Any?>,
    ): Int {
        val targets = relays.ifEmpty { accountOutbox(ctx) }
        if (targets.isEmpty()) return RawEventSupport.noRelays()
        return RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind) + fields(signed))
    }

    /**
     * The loaded account's outbox, where the app's list and status edits go (NIP-65 write plus
     * its private-storage, local and broadcast relays), or amy's default set for an account
     * that has advertised none.
     */
    suspend fun accountOutbox(ctx: Context): Set<NormalizedRelayUrl> {
        val account = ctx.account()
        AccountSync.awaitRoutingLists(ctx, account, everywhere = false)
        return ctx.withoutStockRelays(account.outboxRelays.current()).ifEmpty { ctx.outboxRelays() }
    }

    /** The newest event of [kind] by [author] with `d` = [dTag], read as [load] does. */
    suspend fun latestAddressable(
        ctx: Context,
        args: Args,
        kind: Int,
        author: HexKey,
        dTag: String,
    ): Event? = load(ctx, RawEventSupport.AddressRef(Address(kind, author, dTag), emptySet()), args)

    /** The event [ref] names: a note/nevent/hex id, or an naddr / coordinate for its latest version. */
    suspend fun event(
        ctx: Context,
        args: Args,
        ref: String,
    ): Event? {
        address(ref)?.let { return load(ctx, it, args) }
        val id = GitSupport.resolveEventId(ref) ?: return null
        return GitSupport.fetchEvent(ctx, id, args)
    }

    /** How long a relay may stay silent before an edit's read of our current version gives up on it. */
    private const val OWN_READ_TIMEOUT_MS = 8_000L
}
