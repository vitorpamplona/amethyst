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
import com.vitorpamplona.amethyst.commons.music.actions.MusicTrackTemplates
import com.vitorpamplona.quartz.experimental.music.playlist.MusicPlaylistEvent
import com.vitorpamplona.quartz.experimental.music.track.MusicTrackEvent

/**
 * `amy music …` — music tracks (kind 36787) built by commons' [MusicTrackTemplates] and playlists
 * (kind 34139) built by [MusicPlaylistTemplates], as the app's track and playlist editors make them.
 */
object MusicCommand {
    val USAGE: String =
        """
        |Music (tracks kind:36787, playlists kind:34139):
        |  music publish --title T --artist A          publish a track. --edit makes a new version of one
        |        --audio URL [DESCRIPTION|-]             of yours: what you leave out is kept, and "" clears
        |        [--file PATH]                           the cover or the album. The description may come
        |        [--cover URL] [--album A]               from stdin (-) or a file
        |        [--duration SECS] [--format F]
        |        [--edit TRACK] [--relay URL]
        |  music list [USER] [--limit N]               a user's tracks (default: yours)
        |  music show TRACK|PLAYLIST                   one track, or a playlist with its tracks
        |  music playlist create --title T [NOTES|-]   publish a playlist (--description is the short one)
        |        [--description D] [--cover URL]
        |        [--file PATH] [--track TRACK,…]
        |        [--private]
        |        [--collaborative] [--relay URL]
        |  music playlist edit PLAYLIST [--title …]    change one of yours: create's flags, plus --notes TEXT|-,
        |        [--tracks A,B,C] [--public|--private]   --no-collaborative, and --tracks for the whole
        |                                                list in a new order. What you leave out is kept
        |  music playlist add|remove PLAYLIST TRACK…   add tracks to a playlist, or take them out
        |  music playlist list [USER] [--limit N]      a user's playlists (default: yours)
        |PLAYLIST and TRACK: an naddr, a coordinate, or the d tag of one of yours.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "music",
            tail,
            "music <publish|list|show|playlist> …",
            help = USAGE,
            routes =
                mapOf(
                    "publish" to { rest -> publish(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
                    "playlist" to { rest -> MusicPlaylistCommands.dispatch(dataDir, rest) },
                ),
        )

    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val editArg = args.flag("edit")
        val titleArg = args.flag("title")
        val artistArg = args.flag("artist")
        val audioArg = args.flag("audio")
        val cover = args.flag("cover")
        val album = args.flag("album")
        val duration = args.intFlagOrNull("duration", min = 1)
        val format = args.flag("format")
        val text = TextArg.at(args, 0)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        // Checked before the account is opened: an edit takes them from the track instead.
        require(editArg != null || (titleArg != null && artistArg != null && audioArg != null)) { "music publish needs --title, --artist and --audio (or --edit TRACK)" }
        val description = text.orNull()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val existing =
                editArg?.let { ref ->
                    val track = AuthoredEvents.find(ctx, args, ref, MusicTrackEvent.KIND) as? MusicTrackEvent ?: return@use Output.error("not_found", "no music track $ref")
                    if (track.pubKey != ctx.identity.pubKeyHex) return@use Output.error("bad_args", "only the artist's account can edit a track")
                    track
                }
            val title = titleArg ?: existing?.title() ?: return@use Output.error("bad_args", "the track has no title, artist or audio of its own: give --title, --artist and --audio")
            val artist = artistArg ?: existing?.artist() ?: return@use Output.error("bad_args", "the track has no title, artist or audio of its own: give --title, --artist and --audio")
            val audio = audioArg ?: existing?.url() ?: return@use Output.error("bad_args", "the track has no title, artist or audio of its own: give --title, --artist and --audio")
            val track =
                MusicTrackTemplates.Track(
                    title = title,
                    artist = artist,
                    audioUrl = audio,
                    description = description ?: existing?.content.orEmpty(),
                    coverUrl = cover ?: existing?.image(),
                    album = album ?: existing?.album(),
                    durationSeconds = duration ?: existing?.duration(),
                    format = format ?: existing?.format(),
                )
            val template = MusicTrackTemplates.track(track, existing)
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("address" to (it as MusicTrackEvent).address().toValue(), "edited" to (existing != null)) })
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = AuthoredEvents.list(dataDir, Args(rest), MusicTrackEvent::class.java, listOf(MusicTrackEvent.KIND), "tracks") { _, it -> describe(it) }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "track-or-playlist")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val event =
                AuthoredEvents.find(ctx, args, ref, MusicTrackEvent.KIND)
                    ?: AuthoredEvents.find(ctx, args, ref, MusicPlaylistEvent.KIND)
            when (event) {
                is MusicTrackEvent -> Output.emit(mapOf("type" to "track", "pubkey" to event.pubKey) + describe(event) + mapOf("description" to event.content))
                is MusicPlaylistEvent -> Output.emit(mapOf("type" to "playlist", "pubkey" to event.pubKey) + MusicPlaylistCommands.describe(event) + mapOf("tracks" to MusicPlaylistCommands.tracks(ctx, args, event)))
                else -> return@use Output.error("not_found", "no music track or playlist $ref")
            }
            0
        }
    }

    internal fun describe(track: MusicTrackEvent): Map<String, Any?> =
        mapOf(
            "event_id" to track.id,
            "address" to track.address().toValue(),
            "title" to track.title(),
            "artist" to track.artist(),
            "album" to track.album(),
            "audio" to track.url(),
            "video" to track.videoUrl(),
            "cover" to track.image(),
            "duration" to track.duration(),
            "format" to track.format(),
            "track_number" to track.trackNumber(),
            "released" to track.released(),
            "language" to track.language(),
            "explicit" to track.isExplicit(),
            "created_at" to track.createdAt,
        )
}
