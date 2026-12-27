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
import com.vitorpamplona.amethyst.commons.model.nipB7Blossom.BlossomServerListEdits
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.RootSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.SiteSnapshotEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.nip5dNapplets.named.NamedNappletEvent
import com.vitorpamplona.quartz.nip5dNapplets.root.RootNappletEvent
import com.vitorpamplona.quartz.nip5dNapplets.snapshot.NappletSnapshotEvent
import com.vitorpamplona.quartz.nip5dNapplets.tags.IconTag
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServersEvent
import java.util.concurrent.ConcurrentHashMap

/** Finding the NIP-5A site or NIP-5D napplet manifest a verb names, for `amy nsite` and `amy napplet`. */
internal object StaticSiteManifests {
    /** The root, named and snapshot kinds of one protocol. */
    class Kinds(
        val root: Int,
        val named: Int,
        val snapshot: Int,
    ) {
        val all = listOf(root, named, snapshot)
    }

    /** What names a manifest on the command line. */
    class Target(
        val author: String?,
        val identifier: String?,
        val eventId: HexKey?,
        val relays: Set<NormalizedRelayUrl>,
    )

    /** The relays, servers and time a verb was given, read once from [args]. */
    class Options(
        args: Args,
    ) {
        val servers = StaticSiteFetch.commaList(args.flag("server"))
        val relays: Set<NormalizedRelayUrl> = relayFlag(args)
        val timeoutMs = args.longFlag("timeout", 8L) * 1000
    }

    fun relayFlag(args: Args): Set<NormalizedRelayUrl> =
        StaticSiteFetch
            .commaList(args.flag("relay"))
            .map { url -> RelayUrlNormalizer.normalizeOrNull(url) ?: throw IllegalArgumentException("--relay: not a relay address: $url") }
            .toSet()

    /**
     * What `[TARGET] [--d ID] [--snapshot EVENT]` names: an author (npub, NIP-05, hex, alias), or one
     * manifest by `naddr1…`, or by the `nevent1…`/`note1…` of the event itself.
     */
    fun target(
        args: Args,
        kinds: Kinds,
        usage: String,
    ): Target {
        val snapshot = args.flag("snapshot")
        val alias = args.flag("identifier")
        val identifier = args.flag("d") ?: alias
        val input = args.positionalOrNull(0)?.trim()?.removePrefix("nostr:")
        if (snapshot != null) {
            require(input == null) { "--snapshot names the manifest: give no author with it" }
            val id = GitSupport.resolveEventId(snapshot) ?: throw IllegalArgumentException("--snapshot expects an event id (hex, note1 or nevent1), got '$snapshot'")
            return Target(null, null, id, (Nip19Parser.uriToRoute(snapshot)?.entity as? NEvent)?.relay?.toSet().orEmpty())
        }
        require(input != null) { usage }
        return when (val entity = if (input.startsWith("naddr1") || input.startsWith("nevent1") || input.startsWith("note1")) Nip19Parser.uriToRoute(input)?.entity else null) {
            is NAddress -> {
                require(entity.kind in kinds.all) { "$input names a kind ${entity.kind} event, not one of ${kinds.all.joinToString("/")}" }
                require(identifier == null) { "an naddr already names the identifier: drop --d" }
                Target(entity.author, entity.dTag.ifEmpty { null }, null, entity.relay.toSet())
            }

            is NEvent -> {
                Target(entity.author, null, entity.hex, entity.relay.toSet())
            }

            is NNote -> {
                Target(null, null, entity.hex, emptySet())
            }

            else -> {
                require(!input.startsWith("naddr1") && !input.startsWith("nevent1") && !input.startsWith("note1")) { "could not read $input" }
                Target(input, identifier, null, emptySet())
            }
        }
    }

    /**
     * Where [author]'s public events are looked for: their own write relays, ours, and the stock set
     * a stranger's lists live on.
     */
    suspend fun relaysFor(
        ctx: Context,
        author: HexKey,
    ): Set<NormalizedRelayUrl> {
        val everywhere = ctx.bootstrapRelays()
        if (ctx.relaysOf(author) == null) {
            val list = Filter(kinds = listOf(AdvertisedRelayListEvent.KIND), authors = listOf(author), limit = 1)
            ctx.drain((everywhere + ctx.indexRelays()).associateWith { listOf(list) }, LIST_TIMEOUT_MS)
        }
        return everywhere + ctx.readRelaysOf(author)
    }

    /** The newest event [target] names, or null. [timeoutMs] bounds each relay read. */
    suspend fun find(
        ctx: Context,
        target: Target,
        kinds: Kinds,
        options: Options,
    ): Event? {
        val author = target.author?.let { ctx.requireUserHex(it) }
        val relays = options.relays.ifEmpty { (author?.let { relaysFor(ctx, it) } ?: ctx.bootstrapRelays()) + target.relays }
        if (target.eventId != null) {
            val filter = Filter(ids = listOf(target.eventId), limit = 1)
            return ctx
                .drain(relays.associateWith { listOf(filter) }, options.timeoutMs)
                .map { (_, event) -> event }
                .firstOrNull { it.id == target.eventId && it.kind in kinds.all }
        }
        val pubkey = requireNotNull(author)
        val filter =
            if (target.identifier != null) {
                Filter(kinds = listOf(kinds.named), authors = listOf(pubkey), tags = mapOf("d" to listOf(target.identifier)), limit = 1)
            } else {
                Filter(kinds = listOf(kinds.root), authors = listOf(pubkey), limit = 1)
            }
        return ctx
            .drain(relays.associateWith { listOf(filter) }, options.timeoutMs)
            .map { (_, event) -> event }
            .filter { it.pubKey == pubkey && it.kind in filter.kinds.orEmpty() && (target.identifier == null || dTag(it) == target.identifier) }
            .maxByOrNull { it.createdAt }
    }

    /** Every root and named manifest of [author], the latest of each. */
    suspend fun all(
        ctx: Context,
        author: HexKey,
        kinds: Kinds,
        options: Options,
    ): List<Event> {
        val filter = Filter(kinds = listOf(kinds.root, kinds.named), authors = listOf(author))
        val relays = options.relays.ifEmpty { relaysFor(ctx, author) }
        return latest(ctx.drain(relays.associateWith { listOf(filter) }, options.timeoutMs).map { (_, event) -> event }.filter { it.pubKey == author }, kinds)
    }

    /** The files the account's other manifests name, and the relays that did not say all they hold. */
    class BlobsInUse(
        val hashes: Set<HexKey>,
        val unread: Map<NormalizedRelayUrl, String>,
    )

    /**
     * What every manifest of [event]'s author but [event] still serves: the root, named and snapshot
     * kinds of both protocols, read to the end. One relay that did not answer may hold a site whose
     * files would look unused.
     */
    suspend fun blobsInUse(
        ctx: Context,
        event: Event,
        options: Options,
    ): BlobsInUse {
        val filter = Filter(kinds = ALL_KINDS, authors = listOf(event.pubKey))
        val relays = options.relays.ifEmpty { relaysFor(ctx, event.pubKey) }
        val unread = ConcurrentHashMap<NormalizedRelayUrl, String>()
        val received =
            ctx.drainAllPages(relays.associateWith { listOf(filter) }, options.timeoutMs, onRelayResult = { relay, result ->
                if (result.end != PagedFetchResult.End.DRAINED) unread[relay] = result.message ?: result.end.name.lowercase()
            })
        val manifests = received.map { (_, it) -> it }.filter { it.pubKey == event.pubKey }
        return BlobsInUse(filesInUse(manifests, event), unread)
    }

    /** Every blob [manifests] name, bar [taken] and the versions it or a later one replaced. */
    fun filesInUse(
        manifests: List<Event>,
        taken: Event,
    ): Set<HexKey> =
        manifests
            .groupBy { if (it.kind in SNAPSHOT_KINDS) it.id else "${it.kind}:${dTag(it)}" }
            .values
            .map { versions -> versions.maxBy { it.createdAt } }
            .filter { it.kind != taken.kind || dTag(it) != dTag(taken) }
            .flatMapTo(HashSet(), ::blobsOf)

    /** The hashes [manifest] names: a site's paths, a napplet's artifact and its icon. */
    private fun blobsOf(manifest: Event): List<HexKey> =
        manifest.tags.mapNotNull { tag ->
            when (tag.getOrNull(0)) {
                PathTag.TAG_NAME -> tag.getOrNull(2)
                "x", IconTag.TAG_NAME -> tag.getOrNull(1)
                else -> null
            }?.lowercase()
        }

    /** The newest version of each address in [events], newest first. */
    fun latest(
        events: List<Event>,
        kinds: Kinds,
    ): List<Event> =
        events
            .filter { it.kind == kinds.root || it.kind == kinds.named }
            .groupBy { Triple(it.pubKey, it.kind, if (it.kind == kinds.named) dTag(it) else "") }
            .mapNotNull { (_, versions) -> versions.maxByOrNull { it.createdAt } }
            .sortedByDescending { it.createdAt }

    /**
     * Where a manifest's files are fetched: its own servers, then its author's kind 10063 list (as
     * the apps do), then the ones the command names.
     */
    suspend fun servers(
        ctx: Context,
        author: HexKey,
        listed: List<String>,
        options: Options,
    ): List<String> {
        val filter = Filter(kinds = listOf(BlossomServersEvent.KIND), authors = listOf(author), limit = 1)
        ctx.drain(options.relays.ifEmpty { relaysFor(ctx, author) }.associateWith { listOf(filter) }, LIST_TIMEOUT_MS)
        val authors = ctx.store.query<BlossomServersEvent>(filter).maxByOrNull { it.createdAt }
        // A manifest and a server list often spell one server with and without its final slash.
        return (listed + authors?.servers().orEmpty() + options.servers).distinctBy(BlossomServerListEdits::key)
    }

    fun dTag(event: Event): String =
        event.tags
            .firstOrNull { it.size > 1 && it[0] == "d" }
            ?.get(1)
            .orEmpty()

    /** The `naddr1…` other clients open [event] with. */
    suspend fun naddr(
        ctx: Context,
        event: Event,
        kinds: Kinds,
    ): String? {
        if (event.kind != kinds.root && event.kind != kinds.named) return null
        return NAddress.create(
            event.kind,
            event.pubKey,
            if (event.kind == kinds.named) dTag(event) else "",
            ctx
                .relaysOf(event.pubKey)
                ?.dialableWriteRelays()
                ?.take(2)
                .orEmpty(),
        )
    }

    private val SNAPSHOT_KINDS = setOf(SiteSnapshotEvent.KIND, NappletSnapshotEvent.KIND)
    private val ALL_KINDS = listOf(RootSiteEvent.KIND, NamedSiteEvent.KIND, RootNappletEvent.KIND, NamedNappletEvent.KIND) + SNAPSHOT_KINDS
    private const val LIST_TIMEOUT_MS = 4_000L
}
