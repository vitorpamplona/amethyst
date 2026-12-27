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
import com.vitorpamplona.amethyst.commons.music.actions.MusicPlaylistTemplates
import com.vitorpamplona.quartz.experimental.music.playlist.MusicPlaylistEvent
import com.vitorpamplona.quartz.experimental.music.track.MusicTrackEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter

/** `amy music playlist …`: the app's playlist editor and its "add to playlist" sheet. */
internal object MusicPlaylistCommands {
    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "music playlist",
            tail,
            "music playlist <create|edit|add|remove|list> …",
            help = MusicCommand.USAGE,
            routes =
                mapOf(
                    "create" to { rest -> create(dataDir, rest) },
                    "edit" to { rest -> edit(dataDir, rest) },
                    "add" to { rest -> change(dataDir, rest, adding = true) },
                    "remove" to { rest -> change(dataDir, rest, adding = false) },
                    "list" to { rest -> list(dataDir, rest) },
                ),
        )

    /** Each of [refs] as the address of a track. A bare word is the `d` of one of our own, which must exist: it could be a typo. */
    private suspend fun trackAddresses(
        ctx: Context,
        args: Args,
        refs: List<String>,
    ): List<Address> =
        refs
            .map { ref ->
                val address = ActionSupport.address(ref)?.address ?: (AuthoredEvents.find(ctx, args, ref, MusicTrackEvent.KIND) as? MusicTrackEvent)?.address()
                requireNotNull(address?.takeIf { it.kind == MusicTrackEvent.KIND }) { "not a music track: $ref (use its naddr or kind:pubkey:d coordinate)" }
            }.distinct()

    private fun outcome(event: Event): Map<String, Any?> =
        (event as MusicPlaylistEvent).let {
            mapOf("address" to it.address().toValue(), "title" to it.title(), "tracks" to it.trackAddresses().map(Address::toValue))
        }

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.requireFlag("title").trim()
        require(title.isNotEmpty()) { "--title is empty" }
        val description = args.flag("description")
        val cover = args.flag("cover")
        val tracks = args.commaListOrNull("track").orEmpty()
        val private = args.bool("private")
        val collaborative = args.bool("collaborative")
        val notes = ActionSupport.text(args, 0).orEmpty()
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val playlist = MusicPlaylistTemplates.Playlist(title, description, notes, cover, trackAddresses(ctx, args, tracks), private, collaborative)
            ActionSupport.broadcastLikeTheApp(ctx, MusicPlaylistTemplates.playlist(playlist), relays, ::outcome)
        }
    }

    /** One of this account's playlists, or an error already emitted. */
    private suspend fun own(
        ctx: Context,
        args: Args,
        ref: String,
    ): Pair<MusicPlaylistEvent?, Int> {
        val playlist = AuthoredEvents.find(ctx, args, ref, MusicPlaylistEvent.KIND) as? MusicPlaylistEvent ?: return null to Output.error("not_found", "no playlist $ref")
        if (playlist.pubKey != ctx.identity.pubKeyHex) return null to Output.error("forbidden", "only its author can change a playlist")
        return playlist to 0
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "playlist")
        val title = args.flag("title")?.trim()
        require(title == null || title.isNotEmpty()) { "a playlist needs a title" }
        val description = args.flag("description")
        val notes = args.flag("notes")?.let { if (it == "-") System.`in`.readBytes().decodeToString() else it }
        val cover = args.flag("cover")
        val tracks = args.commaListOrNull("tracks")
        val private = args.either("private", "public")
        val collaborative = args.switch("collaborative")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        require(listOf(title, description, notes, cover, tracks, private, collaborative).any { it != null }) { "music playlist edit needs something to change" }
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val order = tracks?.let { trackAddresses(ctx, args, it) }
            val (playlist, code) = own(ctx, args, ref)
            if (playlist == null) return@use code
            val draft = MusicPlaylistTemplates.draftOf(playlist)
            val edited =
                draft.copy(
                    title = title ?: draft.title,
                    description = description ?: draft.description,
                    notes = notes ?: draft.notes,
                    coverUrl = cover ?: draft.coverUrl,
                    tracks = order ?: draft.tracks,
                    isPrivate = private ?: draft.isPrivate,
                    isCollaborative = collaborative ?: draft.isCollaborative,
                )
            ActionSupport.broadcastLikeTheApp(ctx, MusicPlaylistTemplates.playlist(edited, playlist), relays, ::outcome)
        }
    }

    private suspend fun change(
        dataDir: DataDir,
        rest: Array<String>,
        adding: Boolean,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "playlist")
        require(args.positional.size > 1) { "missing positional arg: track" }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val named = trackAddresses(ctx, args, args.positional.drop(1))
            val (playlist, code) = own(ctx, args, ref)
            if (playlist == null) return@use code
            val held = playlist.trackAddresses().toSet()
            val changed = named.filter { (it in held) != adding }
            if (changed.isEmpty()) {
                Output.emit(mapOf("changed" to false, "event_id" to playlist.id) + outcome(playlist))
                return@use 0
            }
            val template = if (adding) MusicPlaylistTemplates.change(playlist, add = changed) else MusicPlaylistTemplates.change(playlist, remove = changed)
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("changed" to true, (if (adding) "added" else "removed") to changed.map(Address::toValue)) + outcome(it) })
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = AuthoredEvents.list(dataDir, Args(rest), MusicPlaylistEvent::class.java, listOf(MusicPlaylistEvent.KIND), "playlists") { _, it -> describe(it) }

    fun describe(playlist: MusicPlaylistEvent): Map<String, Any?> =
        mapOf(
            "event_id" to playlist.id,
            "address" to playlist.address().toValue(),
            "title" to playlist.title(),
            "description" to playlist.description(),
            "notes" to playlist.content,
            "cover" to playlist.image(),
            "private" to playlist.isPrivate(),
            "collaborative" to playlist.isCollaborative(),
            "track_count" to playlist.trackAddresses().size,
            "tracks" to playlist.trackAddresses().map(Address::toValue),
            "created_at" to playlist.createdAt,
        )

    /** The tracks of [playlist] in its order, with what is known of each; one no relay has is only its address. */
    suspend fun tracks(
        ctx: Context,
        args: Args,
        playlist: MusicPlaylistEvent,
    ): List<Map<String, Any?>> {
        val addresses = playlist.trackAddresses()
        if (addresses.isEmpty()) return emptyList()
        val found =
            addresses.groupBy { it.pubKeyHex }.flatMap { (author, theirs) ->
                val filter = Filter(kinds = listOf(MusicTrackEvent.KIND), authors = listOf(author), tags = mapOf("d" to theirs.map { it.dTag }))
                ActionSupport.collectFrom<Event>(ctx, args, author, filter).filterIsInstance<MusicTrackEvent>()
            }
        val byAddress = found.associateBy { it.address() }
        return addresses.map { address -> byAddress[address]?.let { mapOf("found" to true) + MusicCommand.describe(it) } ?: mapOf("found" to false, "address" to address.toValue()) }
    }
}
