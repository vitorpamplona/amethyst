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
package com.vitorpamplona.amethyst.commons.podcasts

import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.episode.Podcasting20EpisodeEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.metadata.Podcasting20PodcastMetadata
import com.vitorpamplona.quartz.nipXXPodcasting20.trailer.Podcasting20TrailerEvent
import com.vitorpamplona.quartz.podcasts.PodcastAudio
import com.vitorpamplona.quartz.podcasts.PodcastValue
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * The Podcasting-2.0 (podstr) events a creator publishes, as the app's authoring screens and
 * `amy podcast20` both build them: the show metadata (30078, `d=podcast-metadata`), episodes
 * (30054) and trailers (30055). Pure: the callers sign and send.
 *
 * Editing keeps what the editor doesn't show: a show keeps its `guid` and hosts, an episode its
 * `pubdate`, its extra audio files, people, soundbites and markdown body.
 */
object PodcastTemplates {
    /** A fresh, stable `d` tag for a new addressable episode or trailer. */
    @OptIn(ExperimentalUuidApi::class)
    fun newDTag(prefix: String): String = "$prefix-${TimeUtils.now()}-${Uuid.random().toString().take(8)}"

    /** Now, as the RFC 2822 date the spec's `pubdate` holds. */
    fun rfc2822Now(): String = rfc2822Date(TimeUtils.now())

    /** Splits a comma-separated field into a clean list (trimmed, no blanks). */
    fun parseCsv(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** The show's fields as typed; blank text is unset. */
    data class ShowDraft(
        val title: String,
        val description: String? = null,
        val author: String? = null,
        val email: String? = null,
        val image: String? = null,
        val language: String? = null,
        val categories: List<String> = emptyList(),
        val explicit: Boolean = false,
        val website: String? = null,
        val copyright: String? = null,
        val funding: List<String> = emptyList(),
        val locked: Boolean = false,
        /** "episodic" or "serial", or blank. */
        val type: String? = null,
        val complete: Boolean = false,
        /** The show's guid; null keeps [existing]'s. */
        val guid: String? = null,
        val value: PodcastValue? = null,
    )

    /** What an editor starts from for [existing]: saved as is, it publishes the same show again. */
    fun draftOf(existing: Podcasting20PodcastMetadata): ShowDraft =
        ShowDraft(
            title = existing.showTitle().orEmpty(),
            description = existing.showDescription(),
            author = existing.showAuthor(),
            email = existing.email(),
            image = existing.showImage(),
            language = existing.language(),
            categories = existing.showCategories(),
            explicit = existing.showIsExplicit(),
            website = existing.showWebsites().firstOrNull(),
            copyright = existing.showCopyright(),
            funding = existing.showFundingUrls(),
            locked = existing.isLocked(),
            type = existing.type(),
            complete = existing.showIsComplete(),
            guid = existing.guid(),
            value = existing.showValue(),
        )

    /**
     * The show metadata event for [draft], replacing [existing] (the user's current one, if any).
     * Only the fields that [draft] changes are written: the rest of the JSON, with the keys only
     * another client knows, and the event's other tags stay as they are.
     */
    fun show(
        draft: ShowDraft,
        existing: Podcasting20PodcastMetadata? = null,
    ): EventTemplate<AppSpecificDataEvent> {
        val createdAt = TimeUtils.nextCreatedAt(existing?.event?.createdAt)
        val next = Podcasting20PodcastMetadata.build(content(draft, existing), createdAt)
        if (existing == null) return next

        val before = jsonOf(existing.event.content)
        val asRead = jsonOf(Podcasting20PodcastMetadata.build(content(draftOf(existing), existing), createdAt).content)
        val wanted = jsonOf(next.content)
        val changed = (asRead.keys + wanted.keys).filter { asRead[it] != wanted[it] }.toSet()
        val merged = before.filterKeys { it !in changed } + wanted.filterKeys { it in changed }
        return EventTemplate(createdAt, next.kind, existing.event.tags, JsonObject(merged).toString())
    }

    private fun jsonOf(content: String): JsonObject = Json.parseToJsonElement(content).jsonObject

    private fun content(
        draft: ShowDraft,
        existing: Podcasting20PodcastMetadata?,
    ) = Podcasting20PodcastMetadata.Content(
        title = draft.title.trim(),
        description = draft.description.clean(),
        author = draft.author.clean(),
        email = draft.email.clean(),
        image = draft.image.clean(),
        language = draft.language.clean(),
        categories = draft.categories.map { it.trim() }.filter { it.isNotEmpty() },
        explicit = draft.explicit.takeIf { it },
        website = draft.website.clean(),
        copyright = draft.copyright.clean(),
        funding = draft.funding.map { it.trim() }.filter { it.isNotEmpty() },
        locked = draft.locked.takeIf { it },
        type = draft.type.clean(),
        complete = draft.complete.takeIf { it },
        guid = draft.guid.clean() ?: existing?.guid(),
        value = draft.value,
        persons = existing?.showPersons().orEmpty(),
    )

    /** An episode's fields as typed. */
    data class EpisodeDraft(
        val title: String,
        /** The audio files; the first is the one the app's editor shows and replaces. */
        val audioUrls: List<String>,
        val audioType: String? = null,
        val description: String? = null,
        val image: String? = null,
        val durationInSeconds: Long? = null,
        val videoUrl: String? = null,
        val videoType: String? = null,
        val episodeNumber: Int? = null,
        val season: Int? = null,
        val transcriptUrl: String? = null,
        val chaptersUrl: String? = null,
        val value: PodcastValue? = null,
        val topics: List<String> = emptyList(),
        /** The markdown body; null keeps [existing]'s (the app's editor has no field for it). */
        val markdown: String? = null,
        /** The `d` tag; null keeps [existing]'s, else a new one. */
        val dTag: String? = null,
        /** The `pubdate`; null keeps [existing]'s, else now. */
        val pubdate: String? = null,
    )

    /**
     * What an editor starts from for [existing]. It lists no audio files, which [episode] keeps when
     * the draft names none, each with its own type.
     */
    fun draftOf(existing: Podcasting20EpisodeEvent): EpisodeDraft =
        EpisodeDraft(
            title = existing.title().orEmpty(),
            audioUrls = emptyList(),
            description = existing.description(),
            image = existing.image(),
            durationInSeconds = existing.durationInSeconds(),
            videoUrl = existing.video()?.url,
            videoType = existing.video()?.mediaType,
            episodeNumber = existing.number(),
            season = existing.season(),
            transcriptUrl = existing.transcriptUrl(),
            chaptersUrl = existing.chaptersUrl(),
            value = existing.value(),
            topics = existing.topics(),
            dTag = existing.dTag(),
        )

    /**
     * The episode event for [draft]: a new one, or [existing] edited in place (same `d`, original
     * `pubdate`, and the people, soundbites and other audio files the editor doesn't show).
     */
    fun episode(
        draft: EpisodeDraft,
        existing: Podcasting20EpisodeEvent? = null,
    ): EventTemplate<Podcasting20EpisodeEvent> {
        val typed =
            draft.audioUrls
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { PodcastAudio(it, draft.audioType.clean()) }
        val kept = existing?.audios().orEmpty().drop(typed.size)
        return Podcasting20EpisodeEvent.build(
            dTag = draft.dTag.clean() ?: existing?.dTag() ?: newDTag("episode"),
            title = draft.title.trim(),
            audios = typed + kept,
            pubdate = draft.pubdate.clean() ?: existing?.pubDate() ?: rfc2822Now(),
            description = draft.description.clean(),
            image = draft.image.clean(),
            durationInSeconds = draft.durationInSeconds,
            video = draft.videoUrl.clean()?.let { PodcastAudio(it, draft.videoType.clean()) },
            episodeNumber = draft.episodeNumber,
            season = draft.season,
            transcriptUrl = draft.transcriptUrl.clean(),
            chaptersUrl = draft.chaptersUrl.clean(),
            value = draft.value,
            persons = existing?.persons().orEmpty(),
            soundbites = existing?.soundbites().orEmpty(),
            topics = draft.topics.map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() },
            // The summary lives in the `description` tag; the body stays empty unless one was written,
            // so the episode screen doesn't show the same text twice.
            markdownContent = draft.markdown ?: existing?.content.orEmpty(),
            createdAt = TimeUtils.nextCreatedAt(existing?.createdAt),
        )
    }

    /**
     * A trailer: [url] (an uploaded file or a link), titled, optionally of [season]. An edit of
     * [existing] keeps its `d` and `pubdate`.
     */
    fun trailer(
        title: String,
        url: String,
        mimeType: String? = null,
        lengthInBytes: Long? = null,
        season: Int? = null,
        dTag: String? = null,
        pubdate: String? = null,
        existing: Podcasting20TrailerEvent? = null,
    ): EventTemplate<Podcasting20TrailerEvent> =
        Podcasting20TrailerEvent.build(
            dTag = dTag.clean() ?: existing?.dTag() ?: newDTag("trailer"),
            title = title.trim(),
            url = url.trim(),
            pubdate = pubdate.clean() ?: existing?.pubDate() ?: rfc2822Now(),
            lengthInBytes = lengthInBytes,
            mimeType = mimeType.clean(),
            season = season,
            createdAt = TimeUtils.nextCreatedAt(existing?.createdAt),
        )

    private fun String?.clean(): String? = this?.trim()?.ifBlank { null }
}
