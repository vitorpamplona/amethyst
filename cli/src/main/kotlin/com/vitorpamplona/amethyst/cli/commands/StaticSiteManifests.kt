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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.nipB7Blossom.BlossomServerListEdits
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.RootSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.SiteSnapshotEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.nip5dNapplets.named.NamedNappletEvent
import com.vitorpamplona.quartz.nip5dNapplets.root.RootNappletEvent
import com.vitorpamplona.quartz.nip5dNapplets.snapshot.NappletSnapshotEvent
import com.vitorpamplona.quartz.nip5dNapplets.tags.IconTag
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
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

    /**
     * The relays, servers and time a verb was given, read once from [args]. Relays may also be given as
     * plain arguments from [relaysFrom] on, once the verb has read its other ones.
     */
    class Options(
        args: Args,
        relaysFrom: Int? = null,
    ) {
        val servers = BlossomArgs.servers(args)
        val relays: Set<NormalizedRelayUrl> = if (relaysFrom == null) RawEventSupport.relayFlag(args) else RawEventSupport.targetRelays(args, from = relaysFrom)
        val timeoutMs = args.longFlag("timeout", 8L, min = 0) * 1000
    }

    /** What `[SITE] [--d ID] [--snapshot EVENT]` says, before anything is looked up. */
    class Named(
        args: Args,
        usage: String,
    ) {
        private val snapshot = args.flag("snapshot")
        private val identifier = args.flagOf("d", "identifier")
        private val input = if (snapshot == null) args.positionalOrNull(0) ?: throw BadArgs(usage) else null

        /** How many plain arguments name the site: the ones after them are relays. */
        val words = if (snapshot == null) 1 else 0

        init {
            if (snapshot != null && identifier != null) throw BadArgs("--snapshot names one version: drop --d")
        }

        suspend fun resolve(
            ctx: Context,
            kinds: Kinds,
        ): SiteRef = if (snapshot != null) SiteLocator.snapshot(snapshot, kinds) else SiteLocator.site(ctx, input!!, identifier, kinds)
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

    /** A manifest and the relays it was looked for on, where its author's server list is asked for too. */
    class Found(
        val event: Event,
        val relays: Set<NormalizedRelayUrl>,
    )

    /** The newest event [site] names, or null. */
    suspend fun find(
        ctx: Context,
        site: SiteRef,
        kinds: Kinds,
        options: Options,
    ): Found? {
        val relays = SiteLocator.relaysFor(ctx, site, options.relays, options.timeoutMs)
        if (relays.isEmpty()) return null
        val authors = site.pubKey?.let { listOf(it) }
        val filter =
            when {
                site.eventId != null -> Filter(ids = listOf(site.eventId), limit = 1)
                site.identifier != null -> Filter(kinds = listOf(kinds.named), authors = authors, tags = mapOf("d" to listOf(site.identifier)), limit = 1)
                else -> Filter(kinds = listOf(kinds.root), authors = authors, limit = 1)
            }
        // What a relay sent is not what was asked for until it is checked.
        return ctx
            .drain(relays.associateWith { listOf(filter) }, options.timeoutMs)
            .map { (_, event) -> event }
            .filter { isNamedBy(site, it, kinds) }
            .maxByOrNull { it.createdAt }
            ?.let { Found(it, relays) }
    }

    private fun isNamedBy(
        site: SiteRef,
        event: Event,
        kinds: Kinds,
    ): Boolean {
        if (site.pubKey != null && event.pubKey != site.pubKey) return false
        if (site.eventId != null) return event.id == site.eventId && event.kind in kinds.all && (site.kind == null || event.kind == site.kind)
        return if (site.identifier != null) event.kind == kinds.named && dTag(event) == site.identifier else event.kind == kinds.root
    }

    /** The error of a [site] that no relay asked has. */
    fun notFound(
        site: SiteRef,
        kinds: Kinds,
        what: String,
    ): Int =
        Output.error(
            "not_found",
            if (site.eventId != null) "no $what with this id" else "no $what for this author",
            mapOf(
                "pubkey" to site.pubKey,
                "kind" to (site.kind ?: (if (site.identifier != null) kinds.named else kinds.root).takeIf { site.eventId == null }),
                "d" to site.identifier,
                "event_id" to site.eventId,
            ),
        )

    /** Every root and named manifest of [author], the latest of each. */
    suspend fun all(
        ctx: Context,
        author: SiteRef,
        kinds: Kinds,
        options: Options,
    ): List<Event> {
        val pubkey = requireNotNull(author.pubKey)
        val filter = Filter(kinds = listOf(kinds.root, kinds.named), authors = listOf(pubkey))
        val relays = SiteLocator.relaysFor(ctx, author, options.relays, options.timeoutMs)
        return latest(ctx.drain(relays.associateWith { listOf(filter) }, options.timeoutMs).map { (_, event) -> event }.filter { it.pubKey == pubkey }, kinds)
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
     * Where the account's own files may be: the servers its manifest [listed], its kind 10063 list, and
     * the ones the command names. Someone else's are [SiteLocator.serversFor].
     */
    suspend fun ownServers(
        ctx: Context,
        listed: List<String>,
        options: Options,
    ): List<String> {
        // A manifest and a server list often spell one server with and without its final slash.
        return (listed + ctx.accountBlossomServers() + options.servers).distinctBy(BlossomServerListEdits::key)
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
