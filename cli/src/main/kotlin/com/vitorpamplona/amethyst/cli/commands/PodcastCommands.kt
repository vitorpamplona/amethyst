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
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nipF4Podcasts.authored.AuthoredPodcastsEvent
import com.vitorpamplona.quartz.nipF4Podcasts.episode.PodcastEpisodeEvent
import com.vitorpamplona.quartz.nipF4Podcasts.episode.tags.AudioTag
import com.vitorpamplona.quartz.nipF4Podcasts.metadata.PodcastMetadataEvent
import com.vitorpamplona.quartz.nipF4Podcasts.metadata.tags.AuthorTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy podcast <metadata|publish|list|authored>` — NIP-F4 podcasts (nak's `podcast`), where the show
 * has its own key. The app only reads these kinds, so the events are built with quartz directly.
 */
object PodcastCommands {
    private val ROLES = listOf(AuthorTag.ROLE_HOST, AuthorTag.ROLE_COHOST, AuthorTag.ROLE_EDITOR)

    val USAGE: String =
        """
        |Podcasts (NIP-F4):
        |  podcast metadata --title T --image URL        publish kind:10154 show metadata. The first time
        |      --description D [--website URL[,URL]]     all three are needed; later, what you leave out
        |      [--author USER[:host|cohost|editor],…]    is kept ("" clears the websites or authors)
        |      [--relay URL[,URL…]]
        |  podcast publish --title T --description D     publish a kind:54 episode
        |      --audio URL[,URL] [--audio-type MIME]
        |      [--image URL] [--content MARKDOWN]
        |      [--relay URL[,URL…]]
        |  podcast list [USER] [--limit N]              list a user's metadata + episodes
        |      [--relay URL[,URL…]]
        |  podcast authored [USER]                      the shows a person says they make (kind:10064):
        |  podcast authored set SHOW…                    a show's author counts once both sides say so.
        |  podcast authored clear --yes                  set replaces the list
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "podcast",
            tail,
            "podcast <metadata|publish|list|authored>",
            help = USAGE,
            routes =
                mapOf(
                    "metadata" to { rest -> metadata(dataDir, rest) },
                    "publish" to { rest -> publish(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "authored" to { rest -> authored(dataDir, rest) },
                ),
        )

    private suspend fun metadata(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.flag("title")
        val image = args.flag("image")
        val description = args.flag("description")
        val websites = args.commaListOrNull("website")
        val authors =
            args.commaListOrNull("author")?.map { entry ->
                val role = entry.substringAfterLast(':', "").takeIf { it in ROLES }
                (if (role == null) entry else entry.dropLast(role.length + 1)) to role
            }
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        require(listOf(title, image, description, websites, authors).any { it != null }) { "podcast metadata needs something to publish" }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val existing = ActionSupport.newestOwn(ctx, args, Filter(kinds = listOf(PodcastMetadataEvent.KIND), limit = 1)) as? PodcastMetadataEvent
            val newTitle = title ?: existing?.title() ?: return Output.error("bad_args", "podcast metadata requires --title")
            val newImage = image ?: existing?.image() ?: return Output.error("bad_args", "podcast metadata requires --image")
            val newDescription = description ?: existing?.description() ?: return Output.error("bad_args", "podcast metadata requires --description")
            val newAuthors = authors?.map { (user, role) -> AuthorTag(ctx.requireUserHex(user), role) } ?: existing?.claimedAuthors().orEmpty()
            val signed = ctx.signer.sign(PodcastMetadataEvent.build(newTitle, newImage, newDescription, websites ?: existing?.websites().orEmpty(), newAuthors, TimeUtils.nextCreatedAt(existing?.createdAt)))
            val ack = ctx.publish(signed, RawEventSupport.publishTargets(ctx, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "title" to newTitle,
                    "replaced" to (existing != null),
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
        val audios = args.commaListOrNull("audio").orEmpty().map { AudioTag(it, audioType) }
        if (audios.isEmpty()) return Output.error("bad_args", "podcast publish requires --audio URL[,URL…]")
        val markdown = args.flag("content").orEmpty()
        val image = args.flag("image")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val template = PodcastEpisodeEvent.build(title = title, description = description, audios = audios, markdownContent = markdown, image = image)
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

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val limit = args.wholeInt("limit", 1) ?: 50
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        // Read-only: runs anonymously when there is no account (pass a USER to
        // list someone else's podcasts).
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val author = args.positionalOrNull(0)?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            // Its own filter: sharing the limit, --limit episodes newer than the show would hide it.
            val filters =
                listOf(
                    Filter(kinds = listOf(PodcastMetadataEvent.KIND), authors = listOf(author), limit = 1),
                    Filter(kinds = listOf(PodcastEpisodeEvent.KIND), authors = listOf(author), limit = limit),
                )
            val received = ctx.drain(RawEventSupport.queryTargets(ctx, args).associateWith { filters })
            val events = received.map { it.second }.distinctBy { it.id }
            val show = events.filterIsInstance<PodcastMetadataEvent>().maxByOrNull { it.createdAt }
            val episodes =
                events
                    .filterIsInstance<PodcastEpisodeEvent>()
                    .sortedByDescending { it.createdAt }
                    .take(limit)
                    .map {
                        mapOf(
                            "event_id" to it.id,
                            "title" to it.title(),
                            "description" to it.description(),
                            "image" to it.image(),
                            "audios" to it.audios().map { a -> a.url },
                            "content" to it.content,
                            "created_at" to it.createdAt,
                        )
                    }
            Output.emit(
                mapOf(
                    "pubkey" to author,
                    "metadata" to
                        show?.let {
                            mapOf(
                                "title" to it.title(),
                                "description" to it.description(),
                                "image" to it.image(),
                                "websites" to it.websites(),
                                "authors" to it.claimedAuthors().map { a -> mapOf("pubkey" to a.pubKey, "role" to a.role) },
                            )
                        },
                    "episode_count" to episodes.size,
                    "episodes" to episodes,
                ),
            )
            return 0
        }
    }

    private suspend fun authored(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val verb = rest.firstOrNull()
        val args = Args(if (verb == "set" || verb == "clear") rest.drop(1).toTypedArray() else rest)
        val relays = RawEventSupport.relayFlag(args)
        val confirmed = if (verb == "clear") args.bool("yes") else true
        args.rejectUnknown()
        if (verb == "set") require(args.positional.isNotEmpty()) { "podcast authored set needs at least one SHOW" } else args.rejectExtraPositionals(if (verb == "clear") 0 else 1)
        require(confirmed) { "podcast authored clear empties your list; pass --yes to confirm" }

        val user = if (verb == "set" || verb == "clear") null else args.positionalOrNull(0)
        return AuthoredEvents.reader(dataDir, user).use { ctx ->
            ctx.prepare()
            if (verb == "set" || verb == "clear") {
                val shows = args.positional.map { UserTag(ctx.requireUserHex(it)) }.distinctBy { it.pubKey }
                return@use ActionSupport.sendToOutbox(ctx, AuthoredPodcastsEvent.build(shows), relays) { mapOf("shows" to shows.map { it.pubKey }) }
            }
            val pubkey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val list =
                ActionSupport
                    .collectFrom<Event>(ctx, args, pubkey, Filter(kinds = listOf(AuthoredPodcastsEvent.KIND), authors = listOf(pubkey), limit = 1))
                    .filterIsInstance<AuthoredPodcastsEvent>()
                    .maxByOrNull { it.createdAt }
            Output.emit(mapOf("pubkey" to pubkey, "event_id" to list?.id, "shows" to list?.authoredKeys().orEmpty()))
            0
        }
    }
}
