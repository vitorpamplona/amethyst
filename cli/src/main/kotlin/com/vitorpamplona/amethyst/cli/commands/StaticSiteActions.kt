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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate

/** The verbs `amy nsite` and `amy napplet` share beyond fetching and publishing: browse, unpublish and snapshot. */
internal object StaticSiteActions {
    /**
     * `browse [--follows|--global] [--limit N]`: other people's sites or napplets, as the app's
     * browse screen lists them: the follow list's by default, everyone's on the relays with `--global`.
     */
    suspend fun browse(
        dataDir: DataDir,
        rest: Array<String>,
        kinds: StaticSiteManifests.Kinds,
        pageLimit: Int,
        listKey: String,
        describe: suspend (Context, Event) -> Map<String, Any?>?,
    ): Int {
        val args = Args(rest)
        val global = args.bool("global")
        val follows = args.bool("follows")
        val limit = args.intFlag("limit", 50)
        val options = StaticSiteManifests.Options(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        require(!(global && follows)) { "--follows and --global exclude each other" }
        require(limit > 0) { "--limit must be at least 1" }

        val open = if (global) Context.openOrAnonymous(dataDir) else Context.open(dataDir)
        open.use { ctx ->
            ctx.prepare()
            val named = listOf(kinds.root, kinds.named)
            val filters =
                if (global) {
                    listOf(Filter(kinds = named, limit = pageLimit))
                } else {
                    val authors = followsOf(ctx)
                    if (authors.isEmpty()) return Output.error("no_follows", "you follow nobody yet; --global browses everyone's")
                    // A relay caps a filter's authors.
                    authors.chunked(AUTHORS_PER_FILTER).map { Filter(kinds = named, authors = it, limit = pageLimit) }
                }
            val relays = options.relays.ifEmpty { ctx.bootstrapRelays() }
            val authors = filters.flatMapTo(HashSet()) { it.authors.orEmpty() }
            val received = ctx.drain(relays.associateWith { filters }, options.timeoutMs).map { (_, event) -> event }
            val items =
                StaticSiteManifests
                    .latest(received.filter { global || it.pubKey in authors }, kinds)
                    .mapNotNull { event -> describe(ctx, event)?.let { mapOf("pubkey" to event.pubKey) + it } }
            Output.emit(mapOf("scope" to if (global) "global" else "follows", "count" to minOf(limit, items.size), "total" to items.size, listKey to items.take(limit)))
            return 0
        }
    }

    /** The account's kind 3 follow list, asked of the relays when the store has none. */
    private suspend fun followsOf(ctx: Context): List<String> {
        val me = ctx.identity.pubKeyHex
        if (ctx.contactsOf(me) == null) {
            ctx.drain(ctx.outboxRelays().associateWith { listOf(Filter(kinds = listOf(3), authors = listOf(me), limit = 1)) })
        }
        return ctx
            .contactsOf(me)
            ?.verifiedFollowKeySet()
            ?.toList()
            .orEmpty()
    }

    /**
     * `unpublish [--d ID] [--delete-blobs] --yes`: takes the account's own manifest down (NIP-09),
     * and with `--delete-blobs` its files too, except those another of its sites, napplets or
     * snapshots still serves. The files go last, once a relay took the deletion, so a refused one
     * leaves a site that still works.
     */
    suspend fun unpublish(
        dataDir: DataDir,
        rest: Array<String>,
        name: String,
        kinds: StaticSiteManifests.Kinds,
        filesOf: (Event) -> List<String>,
        serversOf: (Event) -> List<String>,
    ): Int {
        val args = Args(rest)
        val alias = args.flag("identifier")
        val identifier = args.flag("d") ?: alias
        val deleteBlobs = args.bool("delete-blobs")
        val confirmed = args.bool("yes")
        val options = StaticSiteManifests.Options(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        require(confirmed) { "$name unpublish takes ${identifier?.let { "'$it'" } ?: "your root manifest"} down; pass --yes to confirm" }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = StaticSiteManifests.Target(ctx.identity.pubKeyHex, identifier, null, emptySet())
            val event =
                StaticSiteManifests.find(ctx, target, kinds, options)
                    ?: return Output.error("not_found", "you have no such manifest on the relays asked", mapOf("d" to identifier))
            val fields = mapOf("d" to identifier, "title" to title(event))
            if (!deleteBlobs) return DeleteCommand.deleteOwn(ctx, event, options.relays, fields)

            val used = StaticSiteManifests.blobsInUse(ctx, event, options)
            if (used.unread.isNotEmpty()) {
                return Output.error(
                    "incomplete",
                    "not every relay said which files your other sites use, so nothing was deleted: try again, name the relays with --relay, or leave --delete-blobs out",
                    mapOf("unread_relays" to used.unread.map { (relay, why) -> mapOf("relay" to relay.url, "reason" to why) }),
                )
            }
            val (kept, gone) = filesOf(event).distinct().partition { it in used.hashes }
            val servers = StaticSiteManifests.servers(ctx, event.pubKey, serversOf(event), options)
            return DeleteCommand.deleteOwn(ctx, event, options.relays, fields, after = { deleteFiles(ctx, gone, kept, servers) })
        }
    }

    private suspend fun deleteFiles(
        ctx: Context,
        gone: List<String>,
        kept: List<String>,
        servers: List<String>,
    ): Map<String, Any?> {
        val (deleted, failed) = BlossomDeletes.delete(ctx, gone, servers).partition { it.error == null }
        return mapOf(
            "blobs_deleted" to deleted.size,
            "blobs_kept" to kept,
            "blob_failures" to failed.map { mapOf("sha256" to it.hash, "server" to it.server, "error" to it.error) },
        )
    }

    /**
     * `snapshot [--d ID]`: pins the current version of the account's own manifest as an immutable
     * event, whose id is that version's permanent address.
     */
    suspend fun snapshot(
        dataDir: DataDir,
        rest: Array<String>,
        kinds: StaticSiteManifests.Kinds,
        build: (Event) -> EventTemplate<out Event>?,
    ): Int {
        val args = Args(rest)
        val alias = args.flag("identifier")
        val identifier = args.flag("d") ?: alias
        val options = StaticSiteManifests.Options(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = StaticSiteManifests.Target(ctx.identity.pubKeyHex, identifier, null, emptySet())
            val event =
                StaticSiteManifests.find(ctx, target, kinds, options)
                    ?: return Output.error("not_found", "you have no such manifest on the relays asked", mapOf("d" to identifier))
            val template = build(event) ?: return Output.error("invalid_manifest", "that manifest is not valid, so it cannot be pinned")
            return ActionSupport.sendToOutbox(ctx, template, options.relays) { mapOf("snapshot_of" to event.id, "d" to identifier, "title" to title(event)) }
        }
    }

    private fun title(event: Event): String? = event.tags.firstOrNull { it.size > 1 && it[0] == "title" }?.get(1)

    private const val AUTHORS_PER_FILTER = 500
}
