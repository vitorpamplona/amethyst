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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.podcasts.PodcastDirectory
import com.vitorpamplona.amethyst.commons.podcasts.PodcastPerson
import com.vitorpamplona.amethyst.commons.podcasts.PodcastTemplates
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.episode.Podcasting20EpisodeEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.metadata.Podcasting20PodcastMetadata
import com.vitorpamplona.quartz.nipXXPodcasting20.trailer.Podcasting20TrailerEvent
import com.vitorpamplona.quartz.podcasts.PodcastValue

/**
 * `amy podcast20 <metadata|episode|trailer|list>` — the Podcasting-2.0 draft (derekross/podstr),
 * kept separate from the NIP-F4 `podcast` commands because the two models differ: here the
 * logged-in account IS the creator and signs everything with its own key, and episodes/trailers
 * are addressable (`d`-tag) events that can be edited in place.
 *
 *   metadata  publish kind:30078 show metadata (`d=podcast-metadata`, JSON body)
 *   episode   publish a kind:30054 episode
 *   trailer   publish a kind:30055 trailer
 *   list      list a creator's metadata + episodes + trailers
 *
 * Thin assembly only: the events are built by commons' [PodcastTemplates], the same builders
 * the app's podcast authoring screens use (a show keeps its guid and hosts; an episode `--d`
 * that exists is edited in place, keeping its pubdate, people and soundbites).
 */
object Podcast20Commands {
    val USAGE: String =
        """
        |Podcasts (Podcasting 2.0 / podstr):
        |  podcast20 metadata --title T                 publish kind:30078 show metadata (JSON body)
        |      [--description D] [--author A] [--email E] [--image URL] [--language L]
        |      [--categories A,B] [--funding URL,URL] [--website URL]
        |      [--copyright C] [--type episodic|serial] [--explicit] [--complete]
        |      [--locked] [--guid G] [--value-json JSON] [--relay URL[,URL…]]
        |  podcast20 episode --title T --audio URL[,URL]  publish a kind:30054 episode
        |      [--d ID] [--audio-type MIME] [--description D] [--image URL]
        |      [--duration SECS] [--video URL] [--video-type MIME]
        |      [--episode N] [--season N] [--transcript URL] [--chapters URL]
        |      [--value-json JSON] [--topic A,B] [--content MARKDOWN] [--pubdate RFC2822]
        |      [--relay URL[,URL…]]                      (--identifier is an alias for --d)
        |  podcast20 trailer --title T --url URL          publish a kind:30055 trailer
        |      [--d ID] [--type MIME] [--length BYTES] [--season N] [--pubdate RFC2822]
        |      [--relay URL[,URL…]]
        |  podcast20 list [USER] [--limit N]            list a creator's metadata + episodes + trailers
        |      [--relay URL[,URL…]]                     (N of each), from the creator's own relays;
        |      [--also-relay URL[,URL…]] [--timeout S]  --relay reads only there, --also-relay there too
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "podcast20",
            tail,
            "podcast20 <metadata|episode|trailer|list>",
            help = USAGE,
            routes =
                mapOf(
                    "metadata" to { rest -> metadata(dataDir, rest) },
                    "episode" to { rest -> episode(dataDir, rest) },
                    "trailer" to { rest -> trailer(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                ),
        )

    private suspend fun metadata(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.flag("title") ?: return Output.error("bad_args", "podcast20 metadata requires --title")
        val value =
            valueFlag(args).getOrElse {
                return Output.error("bad_args", "podcast20 metadata --value-json is not valid JSON")
            }

        val draft =
            PodcastTemplates.ShowDraft(
                title = title,
                description = args.flag("description"),
                author = args.flag("author"),
                email = args.flag("email"),
                image = args.flag("image"),
                language = args.flag("language"),
                categories = args.listFlag("categories"),
                explicit = args.bool("explicit"),
                website = args.flag("website"),
                copyright = args.flag("copyright"),
                funding = args.urlListFlag("funding"),
                locked = args.bool("locked"),
                type = args.flag("type"),
                complete = args.bool("complete"),
                guid = args.flag("guid"),
                value = value,
            )
        RawEventSupport.rejectUnknown(args)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The app's show editor keeps the guid and hosts of the current show: so does amy.
            val existing =
                latest<AppSpecificDataEvent>(ctx, args, AppSpecificDataEvent.KIND, Podcasting20PodcastMetadata.PODCAST_METADATA_D_TAG)
                    ?.let { Podcasting20PodcastMetadata.parse(it) }
            val signed = ctx.signer.sign(PodcastTemplates.show(draft, existing))
            val ack = ctx.publish(signed, RawEventSupport.publishTargets(ctx, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "d" to Podcasting20PodcastMetadata.PODCAST_METADATA_D_TAG,
                    "title" to title,
                    "replaced" to (existing != null),
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** The user's own latest addressable event of [kind] at [dTag], from the store or their relays. */
    private suspend inline fun <reified T : Event> latest(
        ctx: Context,
        args: Args,
        kind: Int,
        dTag: String,
    ): T? {
        val filter = Filter(kinds = listOf(kind), authors = listOf(ctx.identity.pubKeyHex), tags = mapOf("d" to listOf(dTag)), limit = 1)
        ctx.drain(RawEventSupport.queryTargets(ctx, args).associateWith { listOf(filter) })
        return ctx.store.query<T>(filter).maxByOrNull { it.createdAt }
    }

    private suspend fun episode(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.flag("title") ?: return Output.error("bad_args", "podcast20 episode requires --title")
        val audioUrls = args.urlListFlag("audio")
        if (audioUrls.isEmpty()) return Output.error("bad_args", "podcast20 episode requires --audio URL[,URL…]")
        val value =
            valueFlag(args).getOrElse {
                return Output.error("bad_args", "podcast20 episode --value-json is not valid JSON")
            }

        val dTagFlag = args.flagOf("d", "identifier")
        val draft =
            PodcastTemplates.EpisodeDraft(
                title = title,
                audioUrls = audioUrls,
                audioType = args.flag("audio-type"),
                description = args.flag("description"),
                image = args.flag("image"),
                durationInSeconds = args.longFlagOrNull("duration", min = 0),
                videoUrl = args.flag("video"),
                videoType = args.flag("video-type"),
                episodeNumber = args.intFlagOrNull("episode", min = 0),
                season = args.intFlagOrNull("season", min = 0),
                transcriptUrl = args.flag("transcript"),
                chaptersUrl = args.flag("chapters"),
                value = value,
                topics = args.listFlag("topic"),
                markdown = args.flag("content"),
                dTag = dTagFlag,
                pubdate = args.flag("pubdate"),
            )

        RawEventSupport.rejectUnknown(args)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // An existing --d is an edit in place, as the app's episode editor makes it.
            val existing = dTagFlag?.let { latest<Podcasting20EpisodeEvent>(ctx, args, Podcasting20EpisodeEvent.KIND, it) }
            val template = PodcastTemplates.episode(draft, existing)
            val dTag = template.tags.first { it[0] == "d" }[1]
            val signed = ctx.signer.sign(template)
            val ack = ctx.publish(signed, RawEventSupport.publishTargets(ctx, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "d" to dTag,
                    "title" to title,
                    "audios" to audioUrls,
                    "edited" to (existing != null),
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    private suspend fun trailer(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.flag("title") ?: return Output.error("bad_args", "podcast20 trailer requires --title")
        val url = args.flag("url") ?: return Output.error("bad_args", "podcast20 trailer requires --url")
        val template =
            PodcastTemplates.trailer(
                title = title,
                url = url,
                mimeType = args.flag("type"),
                lengthInBytes = args.longFlagOrNull("length", min = 0),
                season = args.intFlagOrNull("season", min = 0),
                dTag = args.flagOf("d", "identifier"),
                pubdate = args.flag("pubdate"),
            )
        val dTag = template.tags.first { it[0] == "d" }[1]
        RawEventSupport.rejectUnknown(args)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = ctx.signer.sign(template)
            val ack = ctx.publish(signed, RawEventSupport.publishTargets(ctx, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "d" to dTag,
                    "title" to title,
                    "url" to url,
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
        val limit = args.intFlag("limit", 50, min = 0)
        val user = args.positionalOrNull(0)
        val only = RawEventSupport.relayFlag(args)
        val also = RawEventSupport.relayFlag(args, "also-relay")
        if (only.isNotEmpty() && also.isNotEmpty()) throw BadArgs("give --relay (read only there) or --also-relay (read there too), not both")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        // Read-only: runs anonymously when there is no account (pass a USER to
        // list someone else's episodes).
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (user == null && ctx.anonymous) throw BadArgs("whose podcast? give a USER (there is no account here)")
            val person = user?.let { UserHints.resolve(ctx, it) }
            val author = person?.pubKey ?: ctx.identity.pubKeyHex
            val answers = RelayAnswers()
            val access = NoteSupport.access(ctx, answers::heard, skipSilent = true)
            val relays = PodcastDirectory(access, timeoutMs, only, also).relaysOf(PodcastPerson(author, person?.relays.orEmpty()))
            // One filter each: in a shared one, `limit` episodes would crowd out the show and its trailers.
            val filters =
                listOf(
                    Filter(kinds = listOf(AppSpecificDataEvent.KIND), authors = listOf(author), tags = mapOf("d" to listOf(Podcasting20PodcastMetadata.PODCAST_METADATA_D_TAG)), limit = 1),
                    Filter(kinds = listOf(Podcasting20EpisodeEvent.KIND), authors = listOf(author), limit = limit),
                    Filter(kinds = listOf(Podcasting20TrailerEvent.KIND), authors = listOf(author), limit = limit),
                )
            val received = access.fetch(relays.associateWith { filters }, timeoutMs).map { it.second }
            // An addressable event has as many versions as relays that missed an edit: the newest is the episode.
            val events =
                received
                    .distinctBy { it.id }
                    .sortedByDescending { it.createdAt }
                    .distinctBy { if (it is AddressableEvent) it.addressTag() else it.id }
            if (events.isEmpty()) answers.failure()?.let { return it }
            val show =
                events
                    .filterIsInstance<AppSpecificDataEvent>()
                    .mapNotNull { Podcasting20PodcastMetadata.parse(it) }
                    .maxByOrNull { it.event.createdAt }
            val episodes =
                events
                    .filterIsInstance<Podcasting20EpisodeEvent>()
                    .take(limit)
                    .map {
                        mapOf(
                            "event_id" to it.id,
                            "d" to it.dTag(),
                            "title" to it.title(),
                            "season" to it.season(),
                            "episode" to it.number(),
                            "audios" to it.audios().map { a -> a.url },
                            "created_at" to it.createdAt,
                        )
                    }
            val trailers =
                events
                    .filterIsInstance<Podcasting20TrailerEvent>()
                    .take(limit)
                    .map {
                        mapOf(
                            "event_id" to it.id,
                            "d" to it.dTag(),
                            "title" to it.title(),
                            "url" to it.url(),
                            "season" to it.season(),
                            "created_at" to it.createdAt,
                        )
                    }
            Output.emit(
                mapOf(
                    "pubkey" to author,
                    "metadata" to
                        show?.let {
                            mapOf(
                                "title" to it.showTitle(),
                                "description" to it.showDescription(),
                                "image" to it.showImage(),
                                "author" to it.showAuthor(),
                                "categories" to it.showCategories(),
                                "funding" to it.showFundingUrls(),
                            )
                        },
                    "episode_count" to episodes.size,
                    "episodes" to episodes,
                    "trailer_count" to trailers.size,
                    "trailers" to trailers,
                ) + answers.warnings(),
            )
            return 0
        }
    }

    /**
     * Parses the `--value-json` value-for-value block. Success with null means the flag was absent;
     * a failure means it was present but malformed (the caller turns that into a bad_args error).
     */
    private fun valueFlag(args: Args): Result<PodcastValue?> {
        val json = args.flag("value-json") ?: return Result.success(null)
        return runCatching { JsonMapper.fromJson<PodcastValue>(json) }
    }
}
