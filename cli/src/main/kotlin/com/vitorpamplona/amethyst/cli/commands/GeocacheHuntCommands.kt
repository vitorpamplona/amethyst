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
import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheHuntTemplates
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.relayClient.geocaches.GeocacheListingKinds
import com.vitorpamplona.amethyst.commons.relayClient.geocaches.makeGeocachesFilter
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nipCCGeocaching.curation.GeocacheCurationListEvent
import com.vitorpamplona.quartz.nipCCGeocaching.curation.tags.ListTheme
import com.vitorpamplona.quartz.nipCCGeocaching.curation.tags.MapStyle
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent

/**
 * `amy geocache hunt …` — NIP-CC hunts (kind 37517): caches in the order to visit them, built by
 * commons' [GeocacheHuntTemplates] (the app's hunt composer and "Add to hunt").
 */
object GeocacheHuntCommands {
    val USAGE: String =
        """
        |amy geocache hunt — routes through caches (kind 37517)
        |
        |  geocache hunt list [SCOPE] [--limit N] [--timeout SECS]   hunts, newest first
        |  geocache hunt show HUNT                                   one hunt and its caches, in order
        |  geocache hunt create --title T --caches CACHE,CACHE       publish one
        |  geocache hunt edit HUNT                                   change only the flags given
        |      [--title T] [--caches CACHE,…] [--description D] [--image URL]
        |      [--theme adventure|mojave] [--map original|dark|satellite|adventure]
        |  geocache hunt add HUNT CACHE                              put a cache at its end
        |  geocache hunt remove HUNT CACHE                           take one out
        |  geocache hunt move HUNT CACHE POSITION                    make it stop number POSITION (from 1)
        |
        |HUNT is an naddr1…, 37517:<pubkey>:<d>, or the d tag of one of yours; CACHE an naddr1… or
        |37516:<pubkey>:<d>. SCOPE as in `geocache list`. --relay URL[,URL] overrides the targets.
        """.trimMargin()

    private const val BAD_HUNT = "HUNT is an naddr1… or 37517:<pubkey>:<d>"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "geocache hunt",
            tail,
            "geocache hunt <list|show|create|edit|add|remove|move>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "create" to { rest -> create(dataDir, rest) },
                "edit" to { rest -> edit(dataDir, rest) },
                "add" to { rest -> membership(dataDir, rest) { hunt, cache -> GeocacheHuntTemplates.withCache(hunt, cache) } },
                "remove" to { rest -> membership(dataDir, rest) { hunt, cache -> GeocacheHuntTemplates.withoutCache(hunt, cache) } },
                "move" to { rest -> move(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val scope = ListScope.parse(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val found = scope.load(ctx, { makeGeocachesFilter(it, null) })
            val rows =
                found
                    .addressables(listOf(GeocacheCurationListEvent.KIND)) { (it.event as? GeocacheCurationListEvent)?.isWellFormed() == true }
                    .sortedWith(compareByDescending<Note> { it.createdAt() ?: 0L }.thenBy { it.idHex })
                    .take(scope.limit)
                    .mapNotNull { it.event as? GeocacheCurationListEvent }
            Output.emit(found.fields() + mapOf("count" to rows.size, "hunts" to rows.map { row(it) }))
            0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "hunt")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val ref = ref(ctx, input) ?: return@use Output.error("bad_args", BAD_HUNT)
            val hunt = ActionSupport.load(ctx, ref, args) as? GeocacheCurationListEvent ?: return@use Output.error("not_found", "no hunt at ${ref.address.toValue()}")
            val caches = caches(ctx, args, hunt)
            Output.emit(
                row(hunt) +
                    mapOf(
                        "stops" to hunt.geocaches().mapNotNull { caches[it]?.let { cache -> GeocacheCommands.row(cache) } },
                        "missing" to hunt.geocaches().filterNot { it in caches }.map { it.toValue() },
                    ),
            )
            0
        }
    }

    private suspend fun caches(
        ctx: Context,
        args: Args,
        hunt: GeocacheCurationListEvent,
    ): Map<Address, GeocacheListingEvent> {
        val wanted = hunt.geocaches()
        val filters =
            wanted.groupBy { it.kind to it.pubKeyHex }.map { (who, list) ->
                Filter(kinds = listOf(who.first), authors = listOf(who.second), tags = mapOf("d" to list.map { it.dTag }))
            }
        if (filters.isEmpty()) return emptyMap()
        val relays = RawEventSupport.queryTargets(ctx, args) + hunt.addressHints().map { it.relay }
        ctx.drain(relays.associateWith { filters })
        return filters
            .flatMap { ctx.store.query<Event>(it) }
            .filterIsInstance<GeocacheListingEvent>()
            .sortedBy { it.createdAt }
            .associateBy { it.address() }
    }

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val details = details(args, GeocacheHuntTemplates.Hunt(title = "", caches = emptyList()))
        require(details.title.isNotBlank()) { "--title is required" }
        require(details.caches.isNotEmpty()) { "--caches is required: a hunt needs at least one" }
        val only = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ActionSupport.sendLikeTheApp(ctx, GeocacheHuntTemplates.hunt(details), only) { fields(it) }
        }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "hunt")
        val blank = GeocacheHuntTemplates.Hunt(title = "", caches = emptyList())
        // Read once before anything is loaded, so a bad flag is refused first; the values are applied below.
        details(args, blank)
        val given = listOf("title", "caches", "description", "image", "theme", "map").any { args.flag(it) != null }
        require(given) { "nothing to change: pass at least one of --title, --caches, --description, --image, --theme, --map" }
        args.rejectExtraPositionals(1)
        return change(dataDir, args, input) { hunt ->
            val edited = details(args, GeocacheHuntTemplates.detailsOf(hunt))
            require(edited.title.isNotBlank()) { "--title can't be blank" }
            require(edited.caches.isNotEmpty()) { "a hunt needs at least one cache" }
            GeocacheHuntTemplates.hunt(edited, hunt)
        }
    }

    private suspend fun membership(
        dataDir: DataDir,
        rest: Array<String>,
        next: (GeocacheCurationListEvent, Address) -> EventTemplate<GeocacheCurationListEvent>?,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "hunt")
        val cache = cache(args.positional(1, "cache"))
        args.rejectExtraPositionals(2)
        return change(dataDir, args, input) { next(it, cache) }
    }

    private suspend fun move(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "hunt")
        val cache = cache(args.positional(1, "cache"))
        val position = args.positional(2, "position").toIntOrNull()
        require(position != null && position >= 1) { "POSITION is a stop number, from 1" }
        args.rejectExtraPositionals(3)
        return change(dataDir, args, input) { GeocacheHuntTemplates.withCacheAt(it, cache, position - 1) }
    }

    /** Publishes what [next] makes of one of the account's own hunts; null means there was nothing to do. */
    private suspend fun change(
        dataDir: DataDir,
        args: Args,
        input: String,
        next: (GeocacheCurationListEvent) -> EventTemplate<GeocacheCurationListEvent>?,
    ): Int {
        val only = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val ref = ref(ctx, input) ?: return@use Output.error("bad_args", BAD_HUNT)
            if (ref.address.pubKeyHex != ctx.identity.pubKeyHex) return@use Output.error("not_yours", "you can only change your own hunts")
            val hunt = ActionSupport.load(ctx, ref, args) as? GeocacheCurationListEvent ?: return@use Output.error("not_found", "no hunt at ${ref.address.toValue()}")
            val template = next(hunt) ?: return@use Output.error("no_change", "the hunt already is that way, or that cache is not on it")
            // As `edit` and the app: a hunt without caches is not shown by any client.
            if (template.tags.none { it.size > 1 && it[0] == "a" }) return@use Output.error("bad_args", "that is the hunt's last cache: add another first, or delete the hunt")
            ActionSupport.sendLikeTheApp(ctx, template, only) { fields(it) }
        }
    }

    private fun ref(
        ctx: Context,
        input: String,
    ): RawEventSupport.AddressRef? =
        if (ctx.anonymous) {
            ActionSupport.address(input)?.takeIf { it.address.kind == GeocacheCurationListEvent.KIND }
        } else {
            RawEventSupport.resolveAddress(input, GeocacheCurationListEvent.KIND, ctx.identity.pubKeyHex)
        }

    private fun cache(input: String): Address {
        val address = ActionSupport.address(input)?.address
        require(address != null && address.kind in GeocacheListingKinds) { "${GeocacheCommands.BAD_CACHE}: $input" }
        return address
    }

    private fun details(
        args: Args,
        current: GeocacheHuntTemplates.Hunt,
    ): GeocacheHuntTemplates.Hunt =
        current.copy(
            title = args.flag("title") ?: current.title,
            caches =
                args
                    .flag("caches")
                    ?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.map(::cache) ?: current.caches,
            description = args.flag("description") ?: current.description,
            imageUrl = args.flag("image") ?: current.imageUrl,
            theme = args.flag("theme")?.let { ListTheme.fromCode(it.trim().lowercase()) ?: throw IllegalArgumentException("--theme is ${ListTheme.entries.joinToString("|") { t -> t.code }}") } ?: current.theme,
            mapStyle = args.flag("map")?.let { MapStyle.fromCode(it.trim().lowercase()) ?: throw IllegalArgumentException("--map is ${MapStyle.entries.joinToString("|") { m -> m.code }}") } ?: current.mapStyle,
        )

    private fun fields(event: Event): Map<String, Any?> = mapOf("kind" to event.kind) + row(event as GeocacheCurationListEvent).filterKeys { it == "address" || it == "naddr" || it == "caches" }

    private fun row(hunt: GeocacheCurationListEvent): Map<String, Any?> =
        mapOf(
            "id" to hunt.id,
            "address" to hunt.address().toValue(),
            "naddr" to ActionSupport.naddr(hunt),
            "author" to hunt.pubKey,
            "title" to hunt.title(),
            "description" to hunt.description(),
            "image" to hunt.image(),
            "theme" to hunt.themeCode(),
            "map" to hunt.mapStyleCode(),
            "caches" to hunt.geocaches().map { it.toValue() },
            "created_at" to hunt.createdAt,
        )
}
