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
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import kotlinx.coroutines.CancellationException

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
     * and with `--delete-blobs` its files too, except those another of its manifests still serves.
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
            val me = ctx.identity.pubKeyHex
            val manifests = StaticSiteManifests.all(ctx, me, kinds, options)
            val event =
                manifests.firstOrNull { if (identifier == null) it.kind == kinds.root else it.kind == kinds.named && StaticSiteManifests.dTag(it) == identifier }
                    ?: return Output.error("not_found", "you have no such manifest on the relays asked", mapOf("d" to identifier))

            val code = DeleteCommand.deleteOwn(ctx, event, options.relays, mapOf("d" to identifier, "title" to title(event)) + if (deleteBlobs) deleteFiles(ctx, event, manifests, options, filesOf, serversOf) else emptyMap())
            return code
        }
    }

    private suspend fun deleteFiles(
        ctx: Context,
        event: Event,
        manifests: List<Event>,
        options: StaticSiteManifests.Options,
        filesOf: (Event) -> List<String>,
        serversOf: (Event) -> List<String>,
    ): Map<String, Any?> {
        val inUse = manifests.filter { it.id != event.id }.flatMapTo(HashSet(), filesOf)
        val (kept, gone) = filesOf(event).distinct().partition { it in inUse }
        val servers = StaticSiteManifests.servers(ctx, event.pubKey, serversOf(event), options)
        val failed = mutableListOf<Map<String, Any?>>()
        var deleted = 0
        for (hash in gone) {
            for (server in servers) {
                val auth = BlossomAuth.createDeleteAuth(hash, "Delete blob", ctx.signer, servers = listOf(server))
                val error =
                    try {
                        if (ctx.blossom.delete(hash, server, auth)) null else "refused, or not held"
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        e.message ?: "unreachable"
                    }
                if (error == null) deleted++ else failed += mapOf("sha256" to hash, "server" to server, "error" to error)
            }
        }
        return mapOf("blobs_deleted" to deleted, "blobs_kept" to kept, "blob_failures" to failed)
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
