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
import com.vitorpamplona.amethyst.commons.music.actions.MusicTrackTemplates
import com.vitorpamplona.quartz.experimental.music.track.MusicTrackEvent

/**
 * `amy music publish --title T --artist A --audio URL [--cover URL] [--album A] [--duration SECS]
 * [--format F] [--edit TRACK] [DESCRIPTION]` — a music track built by commons'
 * [MusicTrackTemplates] (the app's track editor); `--edit` makes a new version of one of yours.
 */
object MusicCommand {
    const val USAGE = "music publish --title T --artist A --audio URL [--cover URL] [--album A] [--duration SECS] [--format F] [--edit TRACK] [DESCRIPTION] [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = route("music", tail, "music <publish>", mapOf("publish" to { rest -> publish(dataDir, rest) }), help = USAGE)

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
        val durationRaw = args.flag("duration")
        val duration = durationRaw?.toIntOrNull()
        if (durationRaw != null && duration == null) return Output.error("bad_args", "--duration is whole seconds")
        val format = args.flag("format")
        val description = ActionSupport.text(args, 0)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val existing =
                editArg?.let { ref ->
                    val track = ActionSupport.event(ctx, args, ref) as? MusicTrackEvent ?: return@use Output.error("not_found", "no music track $ref")
                    if (track.pubKey != ctx.identity.pubKeyHex) return@use Output.error("bad_args", "only the artist's account can edit a track")
                    track
                }
            val title = titleArg ?: existing?.title() ?: return@use Output.error("bad_args", USAGE)
            val artist = artistArg ?: existing?.artist() ?: return@use Output.error("bad_args", USAGE)
            val audio = audioArg ?: existing?.url() ?: return@use Output.error("bad_args", USAGE)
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
}
