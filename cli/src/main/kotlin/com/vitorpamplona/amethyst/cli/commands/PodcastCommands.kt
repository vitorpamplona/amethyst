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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.actions.notes.EventIdPrefix
import com.vitorpamplona.amethyst.commons.podcasts.PodcastDirectory
import com.vitorpamplona.amethyst.commons.podcasts.PodcastEpisodeChoice
import com.vitorpamplona.amethyst.commons.podcasts.PodcastListing
import com.vitorpamplona.amethyst.commons.podcasts.PodcastPerson
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.fetch
import com.vitorpamplona.quartz.nipF4Podcasts.episode.PodcastEpisodeEvent
import com.vitorpamplona.quartz.nipF4Podcasts.episode.tags.AudioTag
import com.vitorpamplona.quartz.nipF4Podcasts.metadata.PodcastMetadataEvent
import com.vitorpamplona.quartz.nipF4Podcasts.metadata.tags.AuthorTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * `amy podcast <metadata|publish|list|info|play>` — NIP-F4 podcasts (nak's `podcast`).
 *
 *   metadata  publish a kind:10154 show metadata (replaceable)
 *   publish   publish a kind:54 episode
 *   list      a person's shows + episodes
 *   info      a person's shows alone
 *   play      an episode, in a media player of this machine
 *
 * Thin assembly only: events live in quartz (`PodcastMetadataEvent`,
 * `PodcastEpisodeEvent`), finding shows and choosing an episode in commons ([PodcastDirectory]).
 */
object PodcastCommands {
    val USAGE: String =
        """
        |Podcasts (NIP-F4):
        |  podcast metadata --title T --image URL        publish kind:10154 show metadata
        |      --description D [--website URL[,URL]]
        |      [--author USER[:ROLE][,…]]                ROLE: host, cohost, editor; each author
        |      [--relay URL[,URL…]]                     confirms it in a podcast list of their own
        |  podcast publish --title T --description D     publish a kind:54 episode
        |      --audio URL[,URL] [--audio-type MIME]
        |      [--image URL] [--content MARKDOWN]
        |      [--relay URL[,URL…]]
        |  podcast list [USER…|-] [--limit N]           shows by these people (default: you), their own
        |      [--relay URL[,URL…]]                     key's and those they are an author of, with
        |      [--also-relay URL[,URL…]]                each one's newest episodes
        |      [--timeout S]
        |  podcast info [USER…|-]                       the shows without their episodes
        |  podcast play USER|NEVENT|NOTE [ID-PREFIX]    play the newest episode, or the one whose id
        |      [--player CMD] [--print-url]             starts so, in mpv, vlc or ffplay (else what
        |      [--relay URL] [--also-relay URL]         the system opens it with). Several targets
        |      [--timeout S]                            (or - for stdin) play one after another
        |
        |  Shows are read from their own NIP-65 relays and the relays in the code you give.
        |  --relay reads only there; --also-relay adds to them.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "podcast",
            tail,
            "podcast <metadata|publish|list|info|play>",
            help = USAGE,
            routes =
                mapOf(
                    "metadata" to { rest -> metadata(dataDir, rest) },
                    "publish" to { rest -> publish(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest, withEpisodes = true) },
                    "info" to { rest -> list(dataDir, rest, withEpisodes = false) },
                    "play" to { rest -> play(dataDir, rest) },
                ),
        )

    private suspend fun metadata(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.flag("title") ?: return Output.error("bad_args", "podcast metadata requires --title")
        val image = args.flag("image") ?: return Output.error("bad_args", "podcast metadata requires --image")
        val description = args.flag("description") ?: return Output.error("bad_args", "podcast metadata requires --description")
        val websites =
            args.urlListFlag("website")
        val authors = args.listFlag("author")
        RawEventSupport.rejectUnknown(args)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val claims = authors.map { authorTag(ctx, it) }
            val signed = ctx.signer.sign(PodcastMetadataEvent.build(title, image, description, websites, claims))
            val ack = ctx.publish(signed, RawEventSupport.publishTargets(ctx, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "title" to title,
                    "authors" to claims.map { mapOf("pubkey" to it.pubKey, "role" to it.role) },
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.flag("title") ?: return Output.error("bad_args", "podcast publish requires --title")
        val description = args.flag("description") ?: return Output.error("bad_args", "podcast publish requires --description")
        val audioType = args.flag("audio-type")
        val audios =
            args.urlListFlag("audio").map { AudioTag(it, audioType) }
        if (audios.isEmpty()) return Output.error("bad_args", "podcast publish requires --audio URL[,URL…]")
        val markdown = args.flag("content", "") ?: ""
        val image = args.flag("image")
        RawEventSupport.rejectUnknown(args)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val template =
                PodcastEpisodeEvent.build(
                    title = title,
                    description = description,
                    audios = audios,
                    markdownContent = markdown,
                    image = image,
                )
            val signed = ctx.signer.sign(template)
            val ack = ctx.publish(signed, RawEventSupport.publishTargets(ctx, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "title" to title,
                    "audios" to audios.map { it.url },
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** `USER` or `USER:ROLE`; a role that isn't one of the NIP's would be dropped by every reader. */
    private suspend fun authorTag(
        ctx: Context,
        text: String,
    ): AuthorTag {
        val role = text.substringAfterLast(':', "").lowercase().ifEmpty { null }
        if (role != null && role !in ROLES) throw BadArgs("--author takes USER or USER:ROLE, ROLE one of ${ROLES.joinToString(", ")}; got '$text'")
        return AuthorTag(ctx.requireUserHex(if (role == null) text.removeSuffix(":") else text.substringBeforeLast(':')), role)
    }

    /** The relays a read verb's `--relay` and `--also-relay` name. */
    private class Where(
        args: Args,
    ) {
        val only = RawEventSupport.relayFlag(args)
        val also = RawEventSupport.relayFlag(args, "also-relay")

        init {
            if (only.isNotEmpty() && also.isNotEmpty()) throw BadArgs("give --relay (read only there) or --also-relay (read there too), not both")
        }
    }

    /** People from [inputs], or the account itself without any. */
    private suspend fun people(
        ctx: Context,
        inputs: List<String>,
    ): List<PodcastPerson> {
        if (inputs.isEmpty()) {
            if (ctx.anonymous) throw BadArgs("whose podcasts? give a USER (there is no account here)")
            return listOf(PodcastPerson(ctx.identity.pubKeyHex))
        }
        return inputs.map { UserHints.resolve(ctx, it) }.map { PodcastPerson(it.pubKey, it.relays) }
    }

    /** `podcast list|info [USER…|-]`: top-level keys for the first person's own show, and every show found in `podcasts`. */
    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
        withEpisodes: Boolean,
    ): Int {
        val args = Args(rest)
        val limit = if (withEpisodes) args.intFlag("limit", 50, min = 0) else 0
        val where = Where(args)
        val timeoutMs = args.timeoutMs(8)
        val users = if (args.positionalCount == 0) emptyList() else InputReader.lines(args, "user").values()
        args.rejectUnknown()
        // Read-only: runs anonymously when there is no account (pass a USER to
        // list someone else's podcasts).
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val relays = RelayAnswers()
            val directory = PodcastDirectory(NoteSupport.access(ctx, relays::heard, skipSilent = true), timeoutMs, where.only, where.also)
            val people = people(ctx, users)
            val shows = directory.showsOf(people, limit)
            val first = people.first().pubKey
            val own = shows.first().firstOrNull { it.pubKey == first }
            if (shows.all { it.isEmpty() }) relays.failure()?.let { return it }
            Output.emit(
                mapOf(
                    "pubkey" to first,
                    "metadata" to own?.show?.let(::showJson),
                ) + (
                    if (withEpisodes) {
                        mapOf("episode_count" to (own?.episodes?.size ?: 0), "episodes" to own?.episodes.orEmpty().map(::episodeJson))
                    } else {
                        emptyMap()
                    }
                ) + mapOf("podcasts" to shows.flatten().distinctBy { it.pubKey }.map { podcastJson(it, withEpisodes) }) + relays.warnings(),
            )
            return 0
        }
    }

    private fun showJson(show: PodcastMetadataEvent) = mapOf("title" to show.title(), "description" to show.description(), "image" to show.image(), "websites" to show.websites())

    private fun episodeJson(episode: PodcastEpisodeEvent) =
        mapOf(
            "event_id" to episode.id,
            "title" to episode.title(),
            "description" to episode.description(),
            "audios" to episode.audios().map { a -> a.url },
            "created_at" to episode.createdAt,
        )

    private fun podcastJson(
        listing: PodcastListing,
        withEpisodes: Boolean,
    ): Map<String, Any?> =
        mapOf(
            "pubkey" to listing.pubKey,
            "metadata" to listing.show?.let(::showJson),
            "authors" to listing.authors.map { mapOf("pubkey" to it.pubKey, "role" to it.role, "verified" to it.verified) },
            // The user asked for this key by name; elsewhere such a show is left out.
            "mock_spam" to if (listing.isMockSpam) true else null,
        ).filterValues { it != null } +
            if (withEpisodes) mapOf("episodes" to listing.episodes.map { episodeJson(it) + mapOf("content" to it.content) }) else emptyMap()

    /** `podcast play TARGET… [ID-PREFIX]`. */
    private suspend fun play(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val where = Where(args)
        val timeoutMs = args.timeoutMs(8)
        val asked = args.flag("player")
        val printOnly = args.bool("print-url")
        if (asked != null && printOnly) throw BadArgs("--print-url starts no player: drop --player")
        val prefix = if (args.positionalCount == 2) args.positionalOrNull(1)?.takeIf { word -> word.length < 64 && word.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } } else null
        if (prefix != null && prefix.length < EventIdPrefix.MIN_LENGTH) throw BadArgs("an episode id prefix needs at least ${EventIdPrefix.MIN_LENGTH} characters: $prefix")
        val targets = if (prefix != null) null else InputReader.lines(args, "podcast or episode")
        val target = args.positionalOrNull(0)
        args.rejectUnknown()
        // Before anything is fetched: without one there is nothing to do.
        val player = if (printOnly) null else ExternalPlayer.find(asked) ?: return Output.error("no_player", "no mpv, vlc or ffplay here; name one with --player, or use --print-url")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (targets == null) return playOne(ctx, target.orEmpty(), prefix, where, timeoutMs, player)
            return forEachInput(targets) { playOne(ctx, it, null, where, timeoutMs, player) }
        }
    }

    private suspend fun playOne(
        ctx: Context,
        target: String,
        prefix: String?,
        where: Where,
        timeoutMs: Long,
        player: ExternalPlayer.Player?,
    ): Int {
        val relays = RelayAnswers()
        val access = NoteSupport.access(ctx, relays::heard, skipSilent = true)
        val code = target.trim().removePrefix("nostr:").lowercase()
        val episode: PodcastEpisodeEvent
        if (prefix == null && (code.startsWith("nevent1") || code.startsWith("note1"))) {
            val ref = EventRef.parse(target)
            val event =
                if (where.only.isEmpty()) {
                    EventLocator.locate(access, EventRef(ref.input, ref.filter, ref.hints + where.also, ref.author), refresh = false, timeoutMs = timeoutMs)?.event
                } else {
                    access.fetch(where.only, ref.filter, timeoutMs).map { it.second }.firstOrNull { ref.filter.match(it) }
                }
            if (event == null) return relays.failure() ?: Output.error("not_found", "no event found for $target")
            episode = event as? PodcastEpisodeEvent ?: return Output.error("bad_args", "not a podcast episode (kind ${PodcastEpisodeEvent.KIND}): a kind ${event.kind}")
        } else {
            val person = UserHints.resolve(ctx, target)
            val listings = PodcastDirectory(access, timeoutMs, where.only, where.also).showsOf(PodcastPerson(person.pubKey, person.relays), PLAY_WINDOW)
            episode =
                when (val choice = PodcastEpisodeChoice.of(listings, prefix)) {
                    is PodcastEpisodeChoice.Episode -> {
                        choice.episode
                    }

                    is PodcastEpisodeChoice.SeveralShows -> {
                        return Output.error(
                            "ambiguous_podcast",
                            "${target.trim()} makes several podcasts; give the key of one, or the start of an episode's id",
                            mapOf("podcasts" to choice.listings.map { mapOf("pubkey" to it.pubKey, "title" to it.show?.title()) }),
                        )
                    }

                    is PodcastEpisodeChoice.SeveralEpisodes -> {
                        return Output.error("ambiguous_episode", "several episodes start with $prefix", mapOf("episodes" to choice.episodes.map { mapOf("event_id" to it.id, "title" to it.title()) }))
                    }

                    is PodcastEpisodeChoice.None -> {
                        return relays.failure() ?: Output.error("not_found", if (prefix == null) "no episodes found for ${target.trim()}" else "none of the $PLAY_WINDOW newest episodes starts with $prefix")
                    }
                }
        }
        val url = PodcastEpisodeChoice.audioUrl(episode) ?: return Output.error("no_audio", "episode ${episode.id} has no http(s) audio")
        Output.emit(mapOf("event_id" to episode.id, "pubkey" to episode.pubKey, "title" to episode.title(), "url" to url, "player" to player?.name))
        if (player == null) return 0
        val exit = withContext(Dispatchers.IO) { ExternalPlayer.play(player, url) }
        return if (exit == 0) 0 else Output.error("player_failed", "${player.name} ended with code $exit", mapOf("player_exit" to exit))
    }

    private const val PLAY_WINDOW = 500
    private val ROLES = setOf(AuthorTag.ROLE_HOST, AuthorTag.ROLE_COHOST, AuthorTag.ROLE_EDITOR)
}
