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
import com.vitorpamplona.amethyst.commons.mediaServers.MediaServerHealthProbe
import com.vitorpamplona.amethyst.commons.model.mediaServers.DEFAULT_MEDIA_SERVERS
import com.vitorpamplona.amethyst.commons.model.nipB7Blossom.BlossomServerListEdits
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServersEvent
import java.net.URI

/**
 * `amy blossom servers`: the account's media server list (BUD-03, kind 10063), the one the apps'
 * Media Servers screen edits. Its order is the upload and fallback priority.
 */
internal object BlossomServersCommands {
    val USAGE: String =
        """
        |  blossom servers [list [USER]]                the kind:10063 server list (default: yours), in
        |          [--health]                            priority order; --health times each server's answer
        |  blossom servers add URL[,URL] [--defaults]   add servers after the ones listed (--defaults: the
        |                                                apps' recommended ones)
        |  blossom servers remove URL[,URL]             take servers off the list
        |  blossom servers set URL[,URL]                replace the list, in this order
        |  blossom servers clear --yes                  empty the list
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        // Bare `blossom servers` (and `blossom servers --health`) lists.
        if (tail.isEmpty() || (tail[0].startsWith("--") && tail[0] != "--help")) return list(dataDir, tail)
        return route(
            "blossom servers",
            tail,
            "blossom servers [list|add|remove|set|clear]",
            help = "Media servers (BUD-03 kind:10063):\n$USAGE",
            routes =
                mapOf(
                    "list" to { rest -> list(dataDir, rest) },
                    "add" to { rest -> add(dataDir, rest) },
                    "remove" to { rest -> remove(dataDir, rest) },
                    "set" to { rest -> set(dataDir, rest) },
                    "clear" to { rest -> clear(dataDir, rest) },
                ),
        )
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val user = args.positionalOrNull(0)
        val health = args.bool("health")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()

        val open = if (user != null) Context.openOrAnonymous(dataDir) else Context.open(dataDir)
        open.use { ctx ->
            ctx.prepare()
            val pubkey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val event = serverList(ctx, pubkey, relays.ifEmpty { StaticSiteManifests.relaysFor(ctx, pubkey) })
            val servers = event?.servers().orEmpty()
            val rows =
                servers.map { server ->
                    if (health) mapOf("url" to server, "health" to MediaServerHealthProbe.probe(server) { ctx.okhttp }.name.lowercase()) else mapOf("url" to server)
                }
            Output.emit(
                mapOf(
                    "pubkey" to pubkey,
                    "event_id" to event?.id,
                    "created_at" to event?.createdAt,
                    "count" to servers.size,
                    "servers" to rows,
                ),
            )
            return 0
        }
    }

    /** [pubkey]'s newest kind 10063, asked of [relays] and then read from the store. */
    suspend fun serverList(
        ctx: Context,
        pubkey: HexKey,
        relays: Set<NormalizedRelayUrl>,
    ): BlossomServersEvent? {
        val filter = Filter(kinds = listOf(BlossomServersEvent.KIND), authors = listOf(pubkey), limit = 1)
        ctx.drain(relays.associateWith { listOf(filter) })
        return ctx.store.query<BlossomServersEvent>(filter).maxByOrNull { it.createdAt }
    }

    private suspend fun add(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val defaults = args.bool("defaults")
        val urls = urls(args) + if (defaults) DEFAULT_MEDIA_SERVERS.map { it.baseUrl } else emptyList()
        require(urls.isNotEmpty()) { "blossom servers add needs a server URL (or --defaults)" }
        return edit(dataDir, args) { BlossomServerListEdits.add(it, urls) }
    }

    private suspend fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        // Not checked as a new one is: an entry that is no URL must be removable.
        val gone = words(args)
        require(gone.isNotEmpty()) { "blossom servers remove needs a server URL" }
        return edit(dataDir, args) { BlossomServerListEdits.remove(it, gone) }
    }

    private suspend fun set(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val urls = urls(args)
        require(urls.isNotEmpty()) { "blossom servers set needs at least one server URL; `blossom servers clear --yes` empties the list" }
        return edit(dataDir, args) { BlossomServerListEdits.add(emptyList(), urls) }
    }

    private suspend fun clear(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        require(args.bool("yes")) { "blossom servers clear empties your media server list; pass --yes to confirm" }
        return edit(dataDir, args) { emptyList() }
    }

    private fun words(args: Args): List<String> =
        args.positional
            .flatMap { it.split(',') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /** The servers given as words or comma lists, each an http(s) address. */
    private fun urls(args: Args): List<String> =
        words(args).onEach { url ->
            val uri = runCatching { URI(url) }.getOrNull()
            require(uri != null && (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrEmpty()) { "'$url' is not a server address (https://host)" }
        }

    private suspend fun edit(
        dataDir: DataDir,
        args: Args,
        change: (List<String>) -> List<String>,
    ): Int {
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The current list from the relays first: the account, loaded after it, saves over that version.
            val before = (ActionSupport.newestOwn(ctx, args, Filter(kinds = listOf(BlossomServersEvent.KIND), limit = 1)) as? BlossomServersEvent)?.servers().orEmpty()
            val after = change(before)
            if (after == before) {
                Output.emit(mapOf("changed" to false, "count" to after.size, "servers" to after))
                return 0
            }
            val signed = ctx.account().blossomServers.saveBlossomServersList(after)
            return ActionSupport.sendSigned(ctx, signed, relays) {
                mapOf("changed" to true, "count" to after.size, "servers" to after, "added" to (after - before.toSet()), "removed" to (before - after.toSet()))
            }
        }
    }
}
