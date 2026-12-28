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
import com.vitorpamplona.amethyst.commons.podcasts.PodcastRemoteContent
import com.vitorpamplona.amethyst.commons.podcasts.PodcastTemplates
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.episode.Podcasting20EpisodeEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.metadata.Podcasting20PodcastMetadata
import com.vitorpamplona.quartz.nipXXPodcasting20.trailer.Podcasting20TrailerEvent
import com.vitorpamplona.quartz.podcasts.PodcastChapters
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
 *   show      one episode in full, with its chapters and transcript when asked
 *
 * Thin assembly only: the events are built by commons' [PodcastTemplates], the same builders the
 * app's podcast authoring screens use. Those screens open on what is published, so a flag left out
 * here keeps what the show or the `--d` episode already says, and an empty one clears it.
 */
object Podcast20Commands {
    val USAGE: String =
        """
        |Podcasts (Podcasting 2.0 / podstr):
        |  podcast20 metadata --title T                 publish kind:30078 show metadata (JSON body), or
        |      [--description D] [--author A] [--email E] edit it: what you leave out is kept, "" clears it
        |      [--image URL] [--language L] [--website URL]
        |      [--categories A,B] [--funding URL,URL]
        |      [--copyright C] [--type episodic|serial] [--explicit|--no-explicit]
        |      [--complete|--no-complete] [--locked|--no-locked]
        |      [--guid G] [--value-json JSON] [--relay URL[,URL…]]
        |  podcast20 episode --title T --audio URL[,URL]  publish a kind:30054 episode. With the --d of one
        |      [--d ID] [--audio-type MIME] [--description D] you published it is an edit: what you leave
        |      [--image URL] [--duration SECS]           out, title and audio too, is kept; "" clears it
        |      [--video URL] [--video-type MIME]
        |      [--episode N] [--season N] [--transcript URL] [--chapters URL]
        |      [--value-json JSON] [--topic A,B] [--content MARKDOWN] [--pubdate RFC2822]
        |      [--relay URL[,URL…]]                      (--identifier is an alias for --d)
        |  podcast20 trailer --title T --url URL          publish a kind:30055 trailer; with the --d of one
        |      [--d ID] [--type MIME] [--length BYTES]   you published it is an edit that keeps the rest
        |      [--season N] [--pubdate RFC2822]
        |      [--relay URL[,URL…]]
        |  podcast20 list [USER] [--limit N]            list a creator's metadata + episodes + trailers
        |      [--relay URL[,URL…]]                     (N of each), from the creator's own relays;
        |      [--also-relay URL[,URL…]] [--timeout S]  --relay reads only there, --also-relay there too
        |  podcast20 show EPISODE [--chapters]           one episode in full (--chapters and --transcript
        |      [--transcript] [--relay URL[,URL…]]       also fetch the files it links to)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "podcast20",
            tail,
            "podcast20 <metadata|episode|trailer|list|show>",
            help = USAGE,
            routes =
                mapOf(
                    "metadata" to { rest -> metadata(dataDir, rest) },
                    "episode" to { rest -> episode(dataDir, rest) },
                    "trailer" to { rest -> trailer(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
                ),
        )

    private suspend fun metadata(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.flag("title")
        require(title == null || title.isNotBlank()) { "a show needs a title" }
        val description = args.flag("description")
        val author = args.flag("author")
        val email = args.flag("email")
        val image = args.flag("image")
        val language = args.flag("language")
        val website = args.flag("website")
        val copyright = args.flag("copyright")
        val categories = args.listFlagOrNull("categories")
        val funding = if (args.given("funding")) args.urlListFlag("funding") else null
        val explicit = args.switch("explicit")
        val locked = args.switch("locked")
        val complete = args.switch("complete")
        val type = args.flag("type")
        require(type.isNullOrEmpty() || type == "episodic" || type == "serial") { "--type is episodic or serial, got '$type'" }
        val guid = args.flag("guid")
        val value = valueFlag(args)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val given = listOf(title, description, author, email, image, language, website, copyright, categories, funding, explicit, locked, complete, type, guid, value)
        require(given.any { it != null }) { "podcast20 metadata needs something to publish" }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val filter = Filter(kinds = listOf(AppSpecificDataEvent.KIND), tags = mapOf("d" to listOf(Podcasting20PodcastMetadata.PODCAST_METADATA_D_TAG)), limit = 1)
            val current = ActionSupport.newestOwn(ctx, args, filter) as? AppSpecificDataEvent
            val existing = current?.let { Podcasting20PodcastMetadata.parse(it) }
            if (current != null && existing == null) {
                return Output.error("unreadable", "your show metadata (${current.id}) is not readable JSON, so an edit would replace it; delete it first to start over", mapOf("event_id" to current.id))
            }
            val saved = existing?.let(PodcastTemplates::draftOf) ?: PodcastTemplates.ShowDraft(title = title ?: return Output.error("bad_args", "podcast20 metadata requires --title"))
            val draft =
                saved.copy(
                    title = title ?: saved.title,
                    description = description ?: saved.description,
                    author = author ?: saved.author,
                    email = email ?: saved.email,
                    image = image ?: saved.image,
                    language = language ?: saved.language,
                    categories = categories ?: saved.categories,
                    explicit = explicit ?: saved.explicit,
                    website = website ?: saved.website,
                    copyright = copyright ?: saved.copyright,
                    funding = funding ?: saved.funding,
                    locked = locked ?: saved.locked,
                    type = type ?: saved.type,
                    complete = complete ?: saved.complete,
                    guid = guid ?: saved.guid,
                    value = if (value != null) value.value else saved.value,
                )
            if (draft.title.isBlank()) return Output.error("bad_args", "podcast20 metadata requires --title")
            val signed = ctx.signer.sign(PodcastTemplates.show(draft, existing))
            val ack = ctx.publish(signed, RawEventSupport.publishTargets(ctx, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "d" to Podcasting20PodcastMetadata.PODCAST_METADATA_D_TAG,
                    "title" to draft.title,
                    "replaced" to (existing != null),
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** The user's own latest event of [kind] at [dTag], or null when there is none; fails when no relay could say. */
    private suspend fun latest(
        ctx: Context,
        args: Args,
        kind: Int,
        dTag: String,
    ): Event? = ActionSupport.newestOwn(ctx, args, Filter(kinds = listOf(kind), tags = mapOf("d" to listOf(dTag)), limit = 1))

    private suspend fun episode(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.flag("title")
        require(title == null || title.isNotBlank()) { "an episode needs a title" }
        val audioUrls = if (args.given("audio")) args.urlListFlag("audio") else null
        val dTagFlag = args.flagOf("d", "identifier")
        if (dTagFlag == null) {
            title ?: return Output.error("bad_args", "podcast20 episode requires --title")
            if (audioUrls.isNullOrEmpty()) return Output.error("bad_args", "podcast20 episode requires --audio URL[,URL…]")
        }
        val value = valueFlag(args)
        val audioType = args.flag("audio-type")
        require(audioType == null || !audioUrls.isNullOrEmpty()) { "--audio-type goes with --audio" }
        val description = args.flag("description")
        val image = args.flag("image")
        val duration = args.wholeNumberOrClear("duration")
        val video = args.flag("video")
        val videoType = args.flag("video-type")
        val number = args.wholeNumberOrClear("episode")
        val season = args.wholeNumberOrClear("season")
        val transcript = args.flag("transcript")
        val chapters = args.flag("chapters")
        val topics = args.listFlagOrNull("topic")
        val markdown = args.flag("content")
        val pubdate = args.flag("pubdate")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()

        RawEventSupport.rejectUnknown(args)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // An existing --d is an edit in place, as the app's episode editor makes it.
            val existing = dTagFlag?.let { latest(ctx, args, Podcasting20EpisodeEvent.KIND, it) as? Podcasting20EpisodeEvent }
            if (existing == null) {
                if (title == null) return Output.error("bad_args", "you have no episode '$dTagFlag', and a new one requires --title")
                if (audioUrls.isNullOrEmpty()) return Output.error("bad_args", "you have no episode '$dTagFlag', and a new one requires --audio URL[,URL…]")
            }
            val current = existing?.let(PodcastTemplates::draftOf) ?: PodcastTemplates.EpisodeDraft(title = title.orEmpty(), audioUrls = emptyList())
            val draft =
                current.copy(
                    title = title ?: current.title,
                    audioUrls = audioUrls.orEmpty(),
                    audioType = audioType,
                    description = description ?: current.description,
                    image = image ?: current.image,
                    durationInSeconds = if (duration != null) duration.value else current.durationInSeconds,
                    videoUrl = video ?: current.videoUrl,
                    videoType = videoType ?: if (video == null) current.videoType else null,
                    episodeNumber = if (number != null) number.value?.toInt() else current.episodeNumber,
                    season = if (season != null) season.value?.toInt() else current.season,
                    transcriptUrl = transcript ?: current.transcriptUrl,
                    chaptersUrl = chapters ?: current.chaptersUrl,
                    value = if (value != null) value.value else current.value,
                    topics = topics ?: current.topics,
                    markdown = markdown,
                    dTag = dTagFlag,
                    pubdate = pubdate,
                )
            val signed = ctx.signer.sign(PodcastTemplates.episode(draft, existing))
            val ack = ctx.publish(signed, RawEventSupport.publishTargets(ctx, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "d" to signed.dTag(),
                    "title" to signed.title(),
                    "audios" to signed.audios().map { it.url },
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
        val dTagFlag = args.flagOf("d", "identifier")
        val title = args.flag("title")
        val url = args.flag("url")
        if (dTagFlag == null) {
            title ?: return Output.error("bad_args", "podcast20 trailer requires --title")
            url ?: return Output.error("bad_args", "podcast20 trailer requires --url")
        }
        val type = args.flag("type")
        val length = args.wholeNumberOrClear("length")
        val season = args.wholeNumberOrClear("season")
        val pubdate = args.flag("pubdate")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val existing = dTagFlag?.let { latest(ctx, args, Podcasting20TrailerEvent.KIND, it) as? Podcasting20TrailerEvent }
            // Another file has its own type and size.
            val sameFile = existing?.takeIf { url == null || url == it.url() }
            val template =
                PodcastTemplates.trailer(
                    title = title ?: existing?.title() ?: return Output.error("bad_args", "you have no trailer '$dTagFlag', and a new one requires --title"),
                    url = url ?: existing?.url() ?: return Output.error("bad_args", "you have no trailer '$dTagFlag', and a new one requires --url"),
                    mimeType = type ?: sameFile?.mimeType(),
                    lengthInBytes = if (length != null) length.value else sameFile?.lengthInBytes(),
                    season = if (season != null) season.value?.toInt() else existing?.season(),
                    dTag = dTagFlag,
                    pubdate = pubdate,
                    existing = existing,
                )
            val signed = ctx.signer.sign(template)
            val ack = ctx.publish(signed, RawEventSupport.publishTargets(ctx, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "d" to signed.dTag(),
                    "title" to signed.title(),
                    "url" to signed.url(),
                    "edited" to (existing != null),
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        // `episode` takes the two as URLs.
        val args = Args(rest, booleanFlags = setOf("chapters", "transcript"))
        val ref = args.positional(0, "episode")
        val withChapters = args.bool("chapters")
        val withTranscript = args.bool("transcript")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val episode = AuthoredEvents.find(ctx, args, ref, Podcasting20EpisodeEvent.KIND) as? Podcasting20EpisodeEvent ?: return@use Output.error("not_found", "no podcast20 episode $ref")
            val chapters = if (withChapters) episode.chaptersUrl()?.let { PodcastRemoteContent.fetchText(it, ctx.okhttp) }?.let(PodcastChapters::parse) else null
            val transcript = if (withTranscript) episode.transcriptUrl()?.let { PodcastRemoteContent.fetchText(it, ctx.okhttp) } else null
            if (withChapters && chapters == null) System.err.println("[podcast20] ${episode.chaptersUrl()?.let { "could not read the chapters at $it" } ?: "the episode links to no chapters"}")
            if (withTranscript && transcript == null) System.err.println("[podcast20] ${episode.transcriptUrl()?.let { "could not read the transcript at $it" } ?: "the episode links to no transcript"}")
            Output.emit(
                mapOf("pubkey" to episode.pubKey, "address" to episode.address().toValue()) +
                    describe(episode) +
                    mapOf("content" to episode.content) +
                    (if (withChapters) mapOf("chapter_list" to chapters?.chapters?.map { mapOf("start" to it.startTime, "title" to it.title, "url" to it.url, "image" to it.img) }) else emptyMap()) +
                    (if (withTranscript) mapOf("transcript_text" to transcript) else emptyMap()),
            )
            0
        }
    }

    private fun describe(episode: Podcasting20EpisodeEvent): Map<String, Any?> =
        mapOf(
            "event_id" to episode.id,
            "d" to episode.dTag(),
            "title" to episode.title(),
            "season" to episode.season(),
            "episode" to episode.number(),
            "audios" to episode.audios().map { it.url },
            "created_at" to episode.createdAt,
            "description" to episode.description(),
            "image" to episode.image(),
            "duration" to episode.durationInSeconds(),
            "pubdate" to episode.pubDate(),
            "video" to episode.video()?.url,
            "transcript" to episode.transcriptUrl(),
            "chapters" to episode.chaptersUrl(),
            "topics" to episode.topics(),
            "people" to episode.persons().map { mapOf("name" to it.name, "role" to it.role, "group" to it.group, "image" to it.img, "url" to it.href) },
            "soundbites" to episode.soundbites().map { mapOf("start" to it.startTimeSeconds, "duration" to it.durationSeconds, "title" to it.title) },
            "value" to episode.value()?.let(::describe),
        )

    /** The value-for-value block in the shape `--value-json` takes. */
    private fun describe(value: PodcastValue): Map<String, Any?> =
        mapOf(
            "enabled" to value.enabled,
            "amount" to value.amount,
            "currency" to value.currency,
            "recipients" to
                value.recipients.map {
                    mapOf("name" to it.name, "type" to it.type, "address" to it.address, "split" to it.split, "customKey" to it.customKey, "customValue" to it.customValue, "fee" to it.fee)
                        .filterValues { field -> field != null }
                },
        ).filterValues { it != null }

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
                    .map(::describe)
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
                            "type" to it.mimeType(),
                            "length" to it.lengthInBytes(),
                            "pubdate" to it.pubDate(),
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
                                "website" to it.showWebsites().firstOrNull(),
                                "email" to it.email(),
                                "language" to it.language(),
                                "copyright" to it.showCopyright(),
                                "type" to it.type(),
                                "explicit" to it.showIsExplicit(),
                                "complete" to it.showIsComplete(),
                                "locked" to it.isLocked(),
                                "guid" to it.guid(),
                                "people" to it.showPersons().map { person -> mapOf("name" to person.name, "role" to person.role) },
                                "value" to it.showValue()?.let(::describe),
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

    /** A flag that was given: its [value], or null for the empty one, which clears the field. */
    private class Given<T>(
        val value: T?,
    )

    private fun Args.wholeNumberOrClear(name: String): Given<Long>? = if (flag(name)?.isBlank() == true) Given(null) else wholeNumber(name)?.let { Given(it.also { n -> require(n <= Int.MAX_VALUE || name == "length") { "--$name is too large" } }) }

    /** The `--value-json` value-for-value block; malformed JSON is `bad_args`. */
    private fun valueFlag(args: Args): Given<PodcastValue>? {
        val json = args.flag("value-json") ?: return null
        if (json.isBlank()) return Given(null)
        return Given(requireNotNull(runCatching { JsonMapper.fromJson<PodcastValue>(json) }.getOrNull()) { "--value-json is not valid JSON" })
    }
}
