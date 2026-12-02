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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.actions.ReplyActions
import com.vitorpamplona.amethyst.commons.drafts.dal.DraftEventsFeedFilter
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger
import com.vitorpamplona.amethyst.commons.model.composer.messageTags
import com.vitorpamplona.amethyst.commons.model.composer.pTagsWithHints
import com.vitorpamplona.amethyst.commons.model.composer.quoteMessage
import com.vitorpamplona.amethyst.commons.model.rooms.roomFor
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.polls.PollNoteViewModel
import com.vitorpamplona.amethyst.commons.richtext.RichTextParser
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPost
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostStatus
import com.vitorpamplona.amethyst.commons.service.pow.PoWReplay
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.experimental.zapPolls.closedAt
import com.vitorpamplona.quartz.experimental.zapPolls.consensusThreshold
import com.vitorpamplona.quartz.experimental.zapPolls.maxAmount
import com.vitorpamplona.quartz.experimental.zapPolls.minAmount
import com.vitorpamplona.quartz.experimental.zapPolls.tags.PollOptionTag
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchFirst
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.geohash
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTags
import com.vitorpamplona.quartz.nip01Core.tags.people.toPTag
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip10Notes.tags.notify
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.decodeEventIdAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.Entity
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip22Comments.notify
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip38UserStatus.UserStatusEvent
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip73ExternalIds.ExternalId
import com.vitorpamplona.quartz.nip73ExternalIds.location.GeohashId
import com.vitorpamplona.quartz.nip73ExternalIds.topics.HashtagId
import com.vitorpamplona.quartz.nip73ExternalIds.urls.UrlId
import com.vitorpamplona.quartz.nip7DThreads.ThreadEvent
import com.vitorpamplona.quartz.nip84Highlights.HighlightEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip88Polls.poll.tags.OptionTag
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollType
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetaTagBuilder
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip94FileMetadata.blurhash
import com.vitorpamplona.quartz.nip94FileMetadata.dims
import com.vitorpamplona.quartz.nip94FileMetadata.hash
import com.vitorpamplona.quartz.nip94FileMetadata.mimeType
import com.vitorpamplona.quartz.nip94FileMetadata.size
import com.vitorpamplona.quartz.nip94FileMetadata.thumbhash
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.UUID

/**
 * Everything the app's composers publish, as tools: a note with the composer's options, a quote,
 * an edit, a poll, an article, a picture post, a NIP-22 comment, a highlight, drafts, scheduled
 * posts and the user's status. Each builds its event the way the composer's ViewModel does
 * (`ShortNotePostViewModel`, `LongFormPostViewModel`, `CommentPostViewModel`,
 * `NewHighlightPostViewModel`, `EditPostViewModel`) and sends it down the same [Account] path.
 * Zap splits, zap raisers and voice notes are left to the composer itself (navigation's
 * open_composer). Every tool that publishes asks the user each time, with
 * [describe] showing exactly what goes out.
 */
class PostingToolServer(
    private val accountViewModel: BaseAccountViewModel,
) : HostToolServer {
    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountViewModel.account

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if ((tool in ALWAYS_ASK || tool == LIST_DRAFTS) && !account.isWriteable()) return HostToolResult(READ_ONLY, isError = true)
        return try {
            when (tool) {
                POST_WITH_OPTIONS -> postNote(arguments, requireQuote = false)
                QUOTE -> postNote(arguments, requireQuote = true)
                EDIT -> edit(arguments)
                POLL -> poll(arguments)
                POST_ZAP_POLL -> zapPoll(arguments)
                VOTE -> vote(arguments)
                GROUP_THREAD -> groupThread(arguments)
                ARTICLE -> article(arguments)
                PICTURE -> picture(arguments)
                COMMENT -> comment(arguments)
                HIGHLIGHT -> highlight(arguments)
                LIST_DRAFTS -> listDrafts(arguments)
                SAVE_DRAFT -> saveDraft(arguments)
                DELETE_DRAFT -> deleteDraft(arguments)
                SCHEDULE -> schedule(arguments)
                LIST_SCHEDULED -> listScheduled()
                CANCEL_SCHEDULED -> cancelScheduled(arguments)
                SET_STATUS -> setStatus(arguments)
                else -> HostToolResult("No tool named $tool", isError = true)
            }
        } catch (e: UserNoticeException) {
            // The broadcaster's refusal: the event would cite a private note on public relays.
            HostToolResult(AccountToolServer.PRIVATE_REFUSAL, isError = true)
        }
    }

    /** For the approval card: the text as it goes out, its options, and where it goes. */
    override fun describe(
        tool: String,
        arguments: JsonObject,
    ): String? =
        when (tool) {
            POST_WITH_OPTIONS, QUOTE, SAVE_DRAFT, SCHEDULE -> {
                val options = NoteOptions.of(arguments)
                val quoted = cachedNote(arguments.string("quote") ?: arguments.string("note"))
                val mode = if (tool == POST_WITH_OPTIONS) postModeOf(arguments) else PostMode.Public
                val head =
                    when {
                        mode is PostMode.Private ->
                            "Send a private note, gift-wrapped so only these people (and you) can read it: " +
                                mode.recipients.joinToString(", ") { pk -> account.cache.getOrCreateUser(pk).let { "${it.toBestDisplayName()} (${it.pubkeyNpub()})" } } + ":"
                        mode == PostMode.Anonymous -> "Post publicly but anonymously, signed by a new throwaway key that isn't linked to you:"
                        else -> publicHead(tool, arguments, quoted)
                    }
                head + "\n" + options.text + options.describeExtras()
            }
            POST_ZAP_POLL ->
                buildString {
                    append("Post a public zap poll (votes are zaps to you):\n${arguments.string("question").orEmpty()}")
                    arguments.strings("options").forEachIndexed { i, option -> append("\n${i + 1}. $option") }
                    val min = arguments.long("min_sats")
                    val max = arguments.long("max_sats")
                    if (min != null || max != null) append("\nEach vote: ${min ?: 1}–${max ?: "any"} sats.")
                    arguments.long("consensus_percent")?.let { append("\nConsensus at $it%.") }
                    arguments.long("closes_in_hours")?.let { append("\nCloses in $it hours.") }
                }
            VOTE -> describeVote(arguments)
            GROUP_THREAD -> {
                val ref = groupRefOf(arguments.string("relay"), arguments.string("group"))
                "Start a thread in the relay group ${ref?.second ?: arguments.string("group").orEmpty()} on ${ref?.first?.url ?: arguments.string("relay").orEmpty()}" +
                    " (sent only to that relay; members can read it):\n" +
                    "Title: ${arguments.string("title").orEmpty()}\n${arguments.string("text").orEmpty()}"
            }
            else -> describeOther(tool, arguments)
        }

    private fun publicHead(
        tool: String,
        arguments: JsonObject,
        quoted: Note?,
    ): String =
        when (tool) {
            QUOTE -> "Quote ${quoted?.author?.toBestDisplayName() ?: "a note"}" + (quoted?.event?.content?.let { " (“${oneLine(it).take(SNIPPET)}”)" } ?: "") + " publicly:"
            SAVE_DRAFT -> "Save a draft (encrypted, only you can read it, on your private relays):"
            SCHEDULE -> "Schedule a public note for ${scheduleTimeOf(arguments)?.let(::formatTime) ?: "an unclear time"}:"
            else -> "Post publicly" + (quoted?.let { " quoting ${it.author?.toBestDisplayName() ?: "a note"}" } ?: "") + ":"
        }

    private fun describeOther(
        tool: String,
        arguments: JsonObject,
    ): String? =
        when (tool) {
            EDIT -> {
                val note = cachedNote(arguments.string("note"))
                "Publish an edit of your note" + (note?.event?.content?.let { " “${oneLine(it).take(SNIPPET)}”" } ?: "") +
                    ". The new text, readable by anyone:\n${arguments.string("text").orEmpty()}" +
                    (arguments.string("summary")?.let { "\nWhat changed: $it" } ?: "")
            }
            POLL ->
                buildString {
                    append("Post a public poll")
                    if (arguments.bool("multiple_choice") == true) append(" (several answers allowed)")
                    append(":\n${arguments.string("question").orEmpty()}")
                    arguments.strings("options").forEachIndexed { i, option -> append("\n${i + 1}. $option") }
                    arguments.long("closes_in_hours")?.let { append("\nCloses in $it hours.") }
                }
            ARTICLE ->
                buildString {
                    append("Publish a public article (long-form): “${arguments.string("title").orEmpty()}”")
                    arguments.string("summary")?.let { append("\nSummary: $it") }
                    arguments.string("image")?.let { append("\nCover image: $it") }
                    arguments.strings("hashtags").takeIf { it.isNotEmpty() }?.let { append("\nTopics: " + it.joinToString(" ") { t -> "#" + t.removePrefix("#") }) }
                    append("\n\n${arguments.string("content").orEmpty()}")
                }
            PICTURE ->
                buildString {
                    append("Post publicly as a picture post:")
                    arguments.strings("media").forEach { append("\n$it") }
                    arguments.string("caption")?.let { append("\nCaption: $it") }
                    arguments.string("content_warning")?.let { append("\nMarked sensitive" + if (it.isBlank()) "" else ": $it") }
                }
            COMMENT -> "Comment publicly on ${targetOf(arguments)}:\n${arguments.string("text").orEmpty()}"
            HIGHLIGHT -> {
                val note = cachedNote(arguments.string("note"))
                val source = arguments.string("url") ?: note?.let { "${it.author?.toBestDisplayName() ?: "someone"}'s note" } ?: "a note"
                "Publish a public highlight from $source:\n“${arguments.string("quote").orEmpty()}”" +
                    (arguments.string("comment")?.takeIf { it.isNotBlank() }?.let { "\nYour comment: $it" } ?: "")
            }
            DELETE_DRAFT -> {
                val id = arguments.string("draft").orEmpty()
                val text = draftNoteOf(id)?.let { (it.event as? DraftWrapEvent)?.let { e -> account.draftsDecryptionCache.preCachedDraft(e)?.content } }
                "Delete the draft $id" + (text?.let { ": “${oneLine(it).take(SNIPPET)}”" } ?: "")
            }
            CANCEL_SCHEDULED -> {
                val id = arguments.string("id").orEmpty()
                val post =
                    accountViewModel.host.scheduledPostStore
                        ?.flow
                        ?.value
                        ?.firstOrNull { it.id == id }
                "Cancel the scheduled post $id" +
                    (post?.let { " (for ${formatTime(it.publishAtSec)}: “${oneLine(contentOf(it)).take(SNIPPET)}”)" } ?: "")
            }
            SET_STATUS -> {
                val text = arguments.string("text")?.trim().orEmpty()
                if (text.isEmpty()) "Clear your public status" else "Set your public status to: $text"
            }
            else -> null
        }

    // --- Notes ---

    /** A kind 1, as the note composer builds it without zap splits: quote, media, options. */
    private suspend fun postNote(
        arguments: JsonObject,
        requireQuote: Boolean,
    ): HostToolResult {
        val mode = if (requireQuote) PostMode.Public else postModeOf(arguments)
        if (mode is PostMode.Problem) return HostToolResult(mode.message, isError = true)
        val options = NoteOptions.of(arguments)
        val quoteRef = arguments.string("quote") ?: arguments.string("note")
        val quoted =
            if (quoteRef != null) {
                note(quoteRef) ?: return unknownNote(quoteRef)
            } else if (requireQuote) {
                return HostToolResult("Give the note to quote.", isError = true)
            } else {
                null
            }
        if (options.text.isBlank() && quoted == null && options.media.isEmpty()) return HostToolResult("Give the text to post.", isError = true)
        options.problem()?.let { return HostToolResult(it, isError = true) }
        if (quoted != null) {
            if (quoted.isDraft()) return HostToolResult("That is a draft: it can't be quoted.", isError = true)
            if (mode !is PostMode.Private && account.refusesPrivateNote(quoted, "quote")) return HostToolResult(AccountToolServer.PRIVATE_REFUSAL, isError = true)
        }
        return when (mode) {
            is PostMode.Private -> sendPrivately(options, quoted, mode)
            PostMode.Anonymous -> postAnonymously(options, quoted)
            else -> {
                val (template, missing) = noteTemplate(options, quoted)
                broadcast(template, if (quoted != null) "Quoted" else "Posted", missing)
            }
        }
    }

    /**
     * The composer's private note: a kind 1 whose only `p` tags are the chosen people, gift-wrapped
     * to each of them and to the user by [Account.sendPrivateNote]. Nothing reaches public relays.
     */
    private suspend fun sendPrivately(
        options: NoteOptions,
        quoted: Note?,
        mode: PostMode.Private,
    ): HostToolResult {
        val others = mode.recipients.filter { it != account.signer.pubKey }
        if (others.isEmpty()) return HostToolResult("Name at least one person other than the user: they always get a copy.", isError = true)
        val audience = others.map { account.cache.getOrCreateUser(it) }
        val (template, missing) = noteTemplate(options, quoted, audience)
        account.sendPrivateNote(template)
        val pow = if (account.powDifficultyFor(GiftWrapEvent.KIND) != null) " Your proof-of-work setting mines the wraps first, so they go out when mining ends." else ""
        val meta = if (missing.isEmpty()) "" else "\nNo image details (imeta) for ${missing.joinToString()}: it could not be downloaded."
        return HostToolResult("Sent privately to ${audience.joinToString(", ") { it.toBestDisplayName() }}: gift-wrapped, so only they and the user can read it.$pow$meta")
    }

    /**
     * The composer's anonymous post: signed by a new throwaway key ([Account.signAnonymouslyAndBroadcast]),
     * never mined (the composer mines an anonymous post only on an explicit per-post override).
     */
    private suspend fun postAnonymously(
        options: NoteOptions,
        quoted: Note?,
    ): HostToolResult {
        // The composer uploads an anonymous post's files with the throwaway key; upload_file signed them as the user.
        if (options.media.isNotEmpty()) {
            return HostToolResult(
                "Not posted: files from upload_file were uploaded as the user, so the media server can tie them to them. Post anonymously without files, " +
                    "or open the composer (open_composer), which uploads with the throwaway key.",
                isError = true,
            )
        }
        val (template, _) = noteTemplate(options, quoted)
        val event = account.signAnonymouslyAndBroadcast(template)
        return HostToolResult("Posted anonymously, signed by a new key that isn't linked to the user. Its id is ${idOf(event)}.")
    }

    /**
     * The note composer's kind 1 ([ShortNotePostViewModel]'s last branch): the text run through
     * [NewMessageTagger], `p` tags with hints for whoever it cites, [messageTags], the options,
     * custom emoji and an `imeta` for each attached file. Returns the files it found no metadata for.
     */
    private suspend fun noteTemplate(
        options: NoteOptions,
        quoted: Note?,
        audience: List<User>? = null,
    ): Pair<EventTemplate<TextNoteEvent>, List<String>> {
        val body = options.textWithMedia()
        val text = if (quoted != null) quoteMessage(body, quoted).trim() else body
        val tagger = NewMessageTagger(text, audience, null, accountViewModel)
        tagger.run()
        val emojis = account.emoji.findEmojiTags(tagger.message)
        val used = findURLs(tagger.message).toSet()
        val (imetas, missing) = imetasOf(options.media.filter { it in used })
        val inText = findHashtags(tagger.message).mapTo(HashSet()) { it.lowercase() }
        val extraHashtags = options.hashtags.filter { it.lowercase() !in inText }
        val expiresAt = options.expiresInHours?.let { TimeUtils.now() + it * HOUR }
        val template =
            TextNoteEvent.build(tagger.message) {
                tagger.pTagsWithHints(account.cache.relayHints)?.let { notify(it) }
                messageTags(tagger.message)
                if (extraHashtags.isNotEmpty()) hashtags(extraHashtags)
                options.geohash?.let { geohash(it) }
                options.contentWarning?.let { contentWarning(it) }
                expiresAt?.let { expiration(it) }
                emojis(emojis)
                imetas(imetas)
            }
        if (audience == null) return template to missing
        // The composer's onlyToAudience: a private note's `p` tags are its recipients, so the people the
        // text mentions or quotes, and not chosen, are dropped.
        val keep = audience.mapTo(HashSet()) { it.pubkeyHex }
        val tags = template.tags.filter { it.size < 2 || it[0] != "p" || it[1] in keep }.toTypedArray()
        return EventTemplate<TextNoteEvent>(template.createdAt, template.kind, tags, template.content) to missing
    }

    /**
     * The same `imeta` the composer gives a linked file: downloaded, hashed and measured
     * ([MediaUploader.remoteFileHeader], as `IMetaAttachments` does). A link that can't be read gets none.
     */
    private suspend fun imetasOf(urls: List<String>): Pair<List<IMetaTag>, List<String>> {
        val found = mutableListOf<IMetaTag>()
        val missing = mutableListOf<String>()
        urls.forEach { url ->
            val header = headerOf(url)
            if (header == null) missing.add(url) else found.add(header.toIMeta(url))
        }
        return found to missing
    }

    private suspend fun headerOf(url: String): FileHeader? =
        try {
            withTimeoutOrNull(MEDIA_TIMEOUT_MS) { accountViewModel.mediaUploader.remoteFileHeader(url, accountViewModel.httpClientBuilder) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read $url for its imeta", e)
            null
        }

    /**
     * Signs and sends [template] down the composer's public path: mined first when the user's
     * proof-of-work setting covers its kind ([Account.sendMined]), then [Account.signAndComputeBroadcast],
     * which refuses an event citing a private note.
     */
    private suspend fun broadcast(
        template: EventTemplate<out Event>,
        done: String,
        missingMeta: List<String> = emptyList(),
    ): HostToolResult {
        val note = if (missingMeta.isEmpty()) "" else "\nNo image details (imeta) for ${missingMeta.joinToString()}: it could not be downloaded."
        if (account.powDifficultyFor(template.kind) != null) {
            account.broadcaster.refuseIfCitesPrivateNote(template.tags, template.content)
            account.sendMined(template, PoWReplay.Broadcast()) { account.signAndComputeBroadcast(it) }
            return HostToolResult("$done. Your proof-of-work setting mines it first, so it goes out when mining ends, which can take minutes.$note")
        }
        val event = account.signAndComputeBroadcast(template)
        return HostToolResult("$done. Its id is ${idOf(event)}.$note")
    }

    private suspend fun edit(arguments: JsonObject): HostToolResult {
        val text = arguments.string("text")?.trim()
        if (text.isNullOrBlank()) return HostToolResult("Give the note's new text.", isError = true)
        val ref = arguments.string("note") ?: return HostToolResult("Give the note to edit.", isError = true)
        val note = note(ref) ?: return unknownNote(ref)
        val event = note.event
        if (event !is TextNoteEvent) return HostToolResult("Only text notes (kind 1) can be edited.", isError = true)
        if (event.pubKey != account.signer.pubKey) return HostToolResult("That note isn't the user's: only their own notes can be edited.", isError = true)
        if (account.refusesPrivateNote(note, "edit")) return HostToolResult(AccountToolServer.PRIVATE_REFUSAL, isError = true)
        // EditPostViewModel's path: a kind 1010 that e-tags the original, nobody else to notify.
        account.sendEdit(message = text, originalNote = note, notify = null, summary = arguments.string("summary")?.trim()?.ifBlank { null })
        return HostToolResult("Published the edit. Apps that support edits (NIP-41) show the new text; others still show the original.")
    }

    // --- Polls, articles, pictures ---

    /** A NIP-88 poll (kind 1068), as the poll composer (`PollPostScreen`) builds it. */
    private suspend fun poll(arguments: JsonObject): HostToolResult {
        val question = arguments.string("question")?.trim()
        if (question.isNullOrBlank()) return HostToolResult("Give the poll's question.", isError = true)
        val labels = arguments.strings("options").map { it.trim() }.filter { it.isNotEmpty() }
        pollProblem(labels)?.let { return HostToolResult(it, isError = true) }
        val closesAt = arguments.long("closes_in_hours")?.takeIf { it > 0 }?.let { TimeUtils.now() + it * HOUR }
        val type = if (arguments.bool("multiple_choice") == true) PollType.MULTI_CHOICE else PollType.SINGLE_CHOICE

        val text = pollTextOf(question, labels)
        val relays =
            account.nip65RelayList.outboxFlow.value
                .toList()

        val template =
            PollEvent.build(text.question, text.options.map { OptionTag(RandomInstance.randomChars(6), it) }, closesAt, relays, type) {
                pTags(text.mentions)
                quotes(text.quotes)
                hashtags(findHashtags(text.question))
                emojis(text.emojis)
            }
        return broadcast(template, "Posted the poll")
    }

    /** A poll's question and options run through the composer's tagger: `@` mentions become `nostr:` references, tagged. */
    private class PollText(
        val question: String,
        val options: List<String>,
        val mentions: List<PTag>,
        val quotes: List<Entity>,
        val emojis: List<EmojiUrlTag>,
    )

    private suspend fun pollTextOf(
        question: String,
        labels: List<String>,
    ): PollText {
        val tagger = NewMessageTagger(question, null, null, accountViewModel).also { it.run() }
        val options = labels.map { NewMessageTagger(it, null, null, accountViewModel).also { t -> t.run() } }
        return PollText(
            question = tagger.message,
            options = options.map { it.message },
            mentions = (tagger.directMentionsUsers + options.flatMap { it.directMentionsUsers }).map { it.toPTag() },
            quotes = (findNostrUris(tagger.message) + options.flatMap { findNostrUris(it.message) }).distinct(),
            emojis = (account.emoji.findEmojiTags(tagger.message) + options.flatMap { account.emoji.findEmojiTags(it.message) }).distinctBy { it.code },
        )
    }

    /** A zap poll (NIP-69, kind 6969), the poll composer's zap-poll branch: votes are zaps to the user, within the sats range. */
    private suspend fun zapPoll(arguments: JsonObject): HostToolResult {
        val question = arguments.string("question")?.trim()
        if (question.isNullOrBlank()) return HostToolResult("Give the poll's question.", isError = true)
        val labels = arguments.strings("options").map { it.trim() }.filter { it.isNotEmpty() }
        pollProblem(labels)?.let { return HostToolResult(it, isError = true) }
        val min = arguments.long("min_sats")
        val max = arguments.long("max_sats")
        val consensus = arguments.long("consensus_percent")
        zapPollProblem(min, max, consensus)?.let { return HostToolResult(it, isError = true) }
        if (account.userProfile().lnAddress() == null) {
            return HostToolResult("A zap poll's votes are zaps to the user, and their profile has no Lightning address. Set one (lud16) with edit_profile first.", isError = true)
        }
        val closesAt = arguments.long("closes_in_hours")?.takeIf { it > 0 }?.let { TimeUtils.now() + it * HOUR }
        val text = pollTextOf(question, labels)
        val template =
            ZapPollEvent.build(text.question, text.options.mapIndexed { index, label -> PollOptionTag(index, label) }) {
                closesAt?.let { closedAt(it) }
                min?.let { minAmount(it) }
                max?.let { maxAmount(it) }
                consensus?.let { consensusThreshold(it / 100.0) }
                pTags(text.mentions)
                quotes(text.quotes)
                hashtags(findHashtags(text.question))
                emojis(text.emojis)
            }
        return broadcast(template, "Posted the zap poll")
    }

    /**
     * A vote: a NIP-88 response (kind 1018), or inside the poll's room when it has one, as
     * [BaseAccountViewModel.respondToPoll] does; on a zap poll, a zap carrying the option, as the
     * zap poll card's vote does.
     */
    private suspend fun vote(arguments: JsonObject): HostToolResult {
        val ref = arguments.string("note") ?: return HostToolResult("Give the poll's id.", isError = true)
        val poll = note(ref) ?: return unknownNote(ref)
        val wanted = arguments.strings("options").map { it.trim() }.filter { it.isNotEmpty() }
        if (wanted.isEmpty()) return HostToolResult("Give the option to vote for: its text or its number in the list.", isError = true)
        return when (val event = poll.event) {
            is PollEvent -> {
                if (event.endsAt()?.let { it < TimeUtils.now() } == true) return HostToolResult("That poll is closed: it takes no more votes.", isError = true)
                val options = event.options().map { it.code to it.label }
                val choice = pollChoices(options, wanted, matchCodes = true, single = event.pollType() == PollType.SINGLE_CHOICE)
                val codes = choice.codes ?: return HostToolResult(choice.problem ?: "Couldn't read the options.", isError = true)
                val room = poll.roomFor(account)
                if (room != null) {
                    room.respondToPoll(account, poll, codes.toSet())
                } else {
                    if (account.refusesPrivateNote(poll, "vote on")) return HostToolResult(AccountToolServer.PRIVATE_REFUSAL, isError = true)
                    account.pollRespond(event, codes.toSet())
                }
                val labels = options.filter { it.first in codes }.joinToString(", ") { "“${it.second}”" }
                HostToolResult("Voted $labels." + if (room != null) " The vote stays in the poll's room." else " Votes are public.")
            }
            is ZapPollEvent -> zapVote(poll, event, wanted, arguments)
            else -> HostToolResult("That note isn't a poll.", isError = true)
        }
    }

    private suspend fun zapVote(
        poll: Note,
        event: ZapPollEvent,
        wanted: List<String>,
        arguments: JsonObject,
    ): HostToolResult {
        val sats = arguments.long("sats")?.takeIf { it > 0 } ?: return HostToolResult("A zap poll's vote is a zap: give the sats.", isError = true)
        // The zap poll card's own checks.
        val card = PollNoteViewModel().also { it.init(account) }
        card.load(poll)
        if (!card.checkIfCanZap()) return HostToolResult("That is the user's own poll: they can't vote on it.", isError = true)
        if (account.zaps.calculateIfNoteWasZappedByAccount(poll, 0)) return HostToolResult("The user already zapped this poll: a zap poll takes one vote each.", isError = true)
        if (event.closedAt()?.let { zapPollClosed(it, event.createdAt, TimeUtils.now()) } == true) return HostToolResult("That poll is closed: it takes no more votes.", isError = true)
        if (!card.isValidInputVoteAmount(sats)) return HostToolResult("This poll takes votes of ${card.voteAmountPlaceHolderText("sats")}.", isError = true)
        val options =
            event
                .pollOptions()
                .entries
                .sortedBy { it.key }
                .map { it.key.toString() to it.value }
        val choice = pollChoices(options, wanted, matchCodes = false, single = true)
        val option = choice.codes?.firstOrNull()?.toInt() ?: return HostToolResult(choice.problem ?: "Couldn't read the option.", isError = true)
        val label = event.pollOptions()[option]
        return zapAndWait(poll, sats, option, arguments.string("comment").orEmpty(), "Voted “$label” with a zap of $sats sats")
    }

    /** [AccountToolServer]'s zap: hands the zap to the wallet and waits for a refusal for a moment. */
    private suspend fun zapAndWait(
        note: Note,
        sats: Long,
        pollOption: Int?,
        comment: String,
        done: String,
    ): HostToolResult {
        val failed = CompletableDeferred<HostToolResult>()
        val handedOver = CompletableDeferred<Unit>()
        accountViewModel.zap(
            note = note,
            amountInMillisats = sats * 1000,
            pollOption = pollOption,
            message = comment,
            onError = { title, message, _ -> failed.complete(HostToolResult("$title: $message", isError = true)) },
            // Full progress means the invoices went to the wallet, not that it paid them: a refusal still comes later.
            onProgress = { if (it >= 1f) handedOver.complete(Unit) },
            onPayViaIntent = { failed.complete(HostToolResult(NO_WALLET, isError = true)) },
        )
        val early =
            try {
                withTimeout(PAYMENT_TIMEOUT_MS) {
                    select<HostToolResult?> {
                        failed.onAwait { it }
                        handedOver.onAwait { null }
                    }
                }
            } catch (_: TimeoutCancellationException) {
                return HostToolResult(NO_ANSWER, isError = true)
            }
        if (early != null) return early
        return withTimeoutOrNull(WALLET_REFUSAL_WINDOW_MS) { failed.await() }
            ?: HostToolResult("$done: the wallet raised no error in ${WALLET_REFUSAL_WINDOW_MS / 1000} s. It counts once the zap receipt arrives.")
    }

    private fun describeVote(arguments: JsonObject): String {
        val poll = cachedNote(arguments.string("note"))
        val wanted = arguments.strings("options").map { it.trim() }.filter { it.isNotEmpty() }
        val author = poll?.author?.toBestDisplayName() ?: "someone"
        val question = poll?.event?.content?.let { " “${oneLine(it).take(SNIPPET)}”" } ?: ""
        return when (val event = poll?.event) {
            is ZapPollEvent -> {
                val options =
                    event
                        .pollOptions()
                        .entries
                        .sortedBy { it.key }
                        .map { it.key.toString() to it.value }
                val label = pollChoices(options, wanted, matchCodes = false, single = true).codes?.firstOrNull()?.let { event.pollOptions()[it.toInt()] } ?: wanted.joinToString(", ")
                "Vote “$label” on $author's zap poll$question by zapping ${arguments.long("sats") ?: "?"} sats to $author from your wallet. Zaps are public."
            }
            is PollEvent -> {
                val options = event.options().map { it.code to it.label }
                val codes = pollChoices(options, wanted, matchCodes = true, single = event.pollType() == PollType.SINGLE_CHOICE).codes
                val labels = codes?.let { c -> options.filter { it.first in c }.joinToString(", ") { "“${it.second}”" } } ?: wanted.joinToString(", ")
                "Vote $labels on $author's poll$question. Your vote is public" + if (poll.roomFor(account) != null) " to the poll's room." else "."
            }
            else -> "Vote ${wanted.joinToString(", ")} on a poll."
        }
    }

    /** A NIP-29 group thread (kind 11), the composer's group branch: titled, `h`-scoped, sent only to the group's relay. */
    private suspend fun groupThread(arguments: JsonObject): HostToolResult {
        val ref = groupRefOf(arguments.string("relay"), arguments.string("group")) ?: return HostToolResult("Give the group's relay (wss://…) and its id, or both as relay'id.", isError = true)
        val title = arguments.string("title")?.trim()
        if (title.isNullOrBlank()) return HostToolResult("A group thread needs a title.", isError = true)
        val text = arguments.string("text")?.trim()
        if (text.isNullOrBlank()) return HostToolResult("Give the thread's text.", isError = true)
        val tagger = NewMessageTagger(text, null, null, accountViewModel).also { it.run() }
        val emojis = account.emoji.findEmojiTags(tagger.message)
        val (relay, groupId) = ref
        val template =
            ThreadEvent.build(tagger.message, title) {
                hTag(groupId)
                pTags(tagger.directMentionsUsers.map { it.toPTag() })
                messageTags(tagger.message)
                emojis(emojis)
            }
        val relays = listOf(relay)
        var sent: Event? = null
        account.sendMined(template, PoWReplay.ToRelays(relays)) { ready -> sent = account.signAndSendPrivatelyOrBroadcast(ready) { relays } }
        return HostToolResult(
            sent?.let { "Started the thread in $groupId on ${relay.url}. Its id is ${idOf(it)}. The relay decides whether the user may post there." }
                ?: "Your proof-of-work setting mines the thread first; it goes to ${relay.url} when mining ends.",
        )
    }

    /** A long-form article (kind 30023), as `LongFormPostViewModel` builds a new one. */
    private suspend fun article(arguments: JsonObject): HostToolResult {
        val title = arguments.string("title")?.trim()
        if (title.isNullOrBlank()) return HostToolResult("Give the article's title.", isError = true)
        val body = arguments.string("content")?.trim()
        if (body.isNullOrBlank()) return HostToolResult("Give the article's text (markdown).", isError = true)
        val image = arguments.string("image")?.trim()?.ifBlank { null }
        if (image != null && !isWebUrl(image)) return HostToolResult("The cover image must be an https link, like the one upload_file returns.", isError = true)
        val tagger = NewMessageTagger(body, null, null, accountViewModel).also { it.run() }
        val topics = arguments.strings("hashtags").map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }
        val emojis = account.emoji.findEmojiTags(tagger.message)
        val template =
            LongFormContentEvent.build(
                description = tagger.message,
                title = title,
                summary = arguments.string("summary")?.trim()?.ifBlank { null },
                image = image,
                publishedAt = TimeUtils.now(),
                dTag = RandomInstance.randomChars(16),
            ) {
                hashtags((findHashtags(tagger.message) + topics).distinct())
                references(findURLs(tagger.message))
                quotes(findNostrUris(tagger.message))
                emojis(emojis)
            }
        return broadcast(template, "Published the article")
    }

    /**
     * A picture post (NIP-68, kind 20) of every image, or a video post for one video, from links
     * the user uploaded: [Account.sendAllAsOnePictureEvent] and [Account.sendHeader], the media
     * composer's paths.
     */
    private suspend fun picture(arguments: JsonObject): HostToolResult {
        val urls =
            arguments
                .strings("media")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        if (urls.isEmpty()) return HostToolResult("Give the media links: upload the files with upload_file first.", isError = true)
        urls.firstOrNull { !isWebUrl(it) }?.let { return HostToolResult("$it is not an https link. Upload the file with upload_file first.", isError = true) }
        val caption = arguments.string("caption")?.trim()?.ifBlank { null }
        val warning = arguments.string("content_warning")
        val headers = urls.associateWith { headerOf(it) }
        val unreadable = headers.filterValues { it == null }.keys
        if (unreadable.isNotEmpty()) return HostToolResult("Could not download ${unreadable.joinToString()} to read its size and type. Check the link, or post it in a note.", isError = true)
        val known = headers.mapValues { it.value!! }
        val videos = known.filter { (url, header) -> header.mimeType?.startsWith("video/") == true || RichTextParser.isVideoUrl(url) }
        if (videos.isNotEmpty()) {
            if (known.size > 1) return HostToolResult("A video goes in a post of its own: give one video, or only pictures.", isError = true)
            val (url, header) = known.entries.first()
            if (header.dim == null) return HostToolResult("Could not read the video's size, so it can't be a video post. Post its link in a note instead.", isError = true)
            account.sendHeader(url = url, magnetUri = null, headerInfo = header, alt = caption, contentWarningReason = warning, content = caption)
            return HostToolResult("Posted the video.")
        }
        val notImages = known.filterValues { it.mimeType?.startsWith("image/") != true }.keys.filterNot { RichTextParser.isImageUrl(it) }
        if (notImages.isNotEmpty()) return HostToolResult("${notImages.joinToString()} is not a picture. Post it in a note instead.", isError = true)
        account.sendAllAsOnePictureEvent(urlHeaderInfo = known, caption = caption, contentWarningReason = warning)
        return HostToolResult("Posted ${known.size} picture(s) in one picture post.")
    }

    // --- Comments and highlights ---

    /** A NIP-22 comment (kind 1111) on a web page, a hashtag, a place or a note that takes comments. */
    private suspend fun comment(arguments: JsonObject): HostToolResult {
        val text = arguments.string("text")?.trim()
        if (text.isNullOrBlank()) return HostToolResult("Give the comment's text.", isError = true)
        val tagger = NewMessageTagger(text, null, null, accountViewModel).also { it.run() }
        val mentions = tagger.pTagsWithHints(account.cache.relayHints).orEmpty()

        val noteRef = arguments.string("note")
        if (noteRef != null) {
            val parentNote = note(noteRef) ?: return unknownNote(noteRef)
            val parent = parentNote.event ?: return unknownNote(noteRef)
            if (account.refusesPrivateNote(parentNote, "comment on")) return HostToolResult(AccountToolServer.PRIVATE_REFUSAL, isError = true)
            if (parent is TextNoteEvent && !ReplyActions.repliesAsComment(parent)) {
                return HostToolResult("That is a text note: answer it with reply_to_note.", isError = true)
            }
            // A group's comment goes only to the group's relay, which the composer picks: hand it over.
            if (parent.isGroupScoped()) return HostToolResult("That note is in a relay group: open the composer with open_composer (type comment) instead.", isError = true)
            val signed = ReplyActions.commentOn(EventHintBundle(parent), tagger.message, account.signer, mentions)
            account.broadcaster.refuseIfCitesPrivateNote(signed.tags, signed.content)
            account.cache.justConsumeMyOwnEvent(signed)
            account.client.publish(signed, account.computeRelayListToBroadcast(signed))
            return HostToolResult("Commented. The comment's id is ${idOf(signed)}.")
        }

        val target =
            when (val found = externalIdOf(arguments)) {
                is Target.Problem -> return HostToolResult(found.message, isError = true)
                is Target.External -> found.id
            }
        val emojis = account.emoji.findEmojiTags(tagger.message)
        val template =
            CommentEvent.replyExternalIdentity(msg = tagger.message, extId = target) {
                if (mentions.isNotEmpty()) notify(mentions)
                messageTags(tagger.message)
                emojis(emojis)
            }
        return broadcast(template, "Commented")
    }

    /** A NIP-84 highlight (kind 9802) of a passage of a note or a web page, as `NewHighlightPostViewModel` sends it. */
    private suspend fun highlight(arguments: JsonObject): HostToolResult {
        val quote = arguments.string("quote")?.trim()
        if (quote.isNullOrBlank()) return HostToolResult("Give the passage to highlight.", isError = true)
        val url = arguments.string("url")?.trim()?.ifBlank { null }
        val noteRef = arguments.string("note")
        if (url == null && noteRef == null) return HostToolResult("Give the note or the web page (url) the passage comes from.", isError = true)
        if (url != null && !isWebUrl(url)) return HostToolResult("The url must be an http(s) link.", isError = true)
        val source = noteRef?.let { note(it) ?: return unknownNote(it) }
        if (source != null && account.refusesPrivateNote(source, "highlight")) return HostToolResult(AccountToolServer.PRIVATE_REFUSAL, isError = true)

        val tagger = NewMessageTagger(arguments.string("comment")?.trim().orEmpty(), null, null, accountViewModel).also { it.run() }
        val mentions = tagger.directMentionsUsers.map { it.toPTag() }
        val emojis = account.emoji.findEmojiTags(tagger.message)
        val template =
            HighlightEvent.build(
                quote = quote,
                url = url,
                comment = tagger.message.ifBlank { null },
                address = (source as? AddressableNote)?.address?.toValue(),
                event = source?.takeIf { it !is AddressableNote }?.idHex,
                author = source?.author?.pubkeyHex,
            ) {
                if (mentions.isNotEmpty()) pTags(mentions)
                references(findURLs(tagger.message))
                hashtags(findHashtags(tagger.message))
                quotes(findNostrUris(tagger.message))
                emojis(emojis)
            }
        return broadcast(template, "Published the highlight")
    }

    // --- Drafts ---

    /** The user's drafts (NIP-37 wraps), as the Drafts screen lists them, opened. */
    private suspend fun listDrafts(arguments: JsonObject): HostToolResult {
        val limit = (arguments.long("limit") ?: DEFAULT_LIMIT.toLong()).toInt().coerceIn(1, MAX_LIMIT)
        val wraps =
            DraftEventsFeedFilter(account)
                .feed()
                .mapNotNull { it.event as? DraftWrapEvent }
                .filterNot { it.isDeleted() }
                .take(limit)
        if (wraps.isEmpty()) return HostToolResult("No drafts. The app saves one while the user writes in a composer, if drafts are on.")
        val lines =
            wraps.map { wrap ->
                val inner =
                    try {
                        account.draftsDecryptionCache.cachedDraft(wrap)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not open draft ${wrap.dTag()}", e)
                        null
                    }
                val what = inner?.let { "kind ${it.kind}\n" + oneLine(it.content).take(NOTE_CHARS) } ?: "could not be opened"
                "${wrap.dTag()} · ${agoOf(wrap.createdAt)} · $what"
            }
        return HostToolResult("Drafts, newest first (the first part is the draft's id):\n\n" + lines.joinToString("\n\n"))
    }

    private suspend fun saveDraft(arguments: JsonObject): HostToolResult {
        val options = NoteOptions.of(arguments)
        if (options.text.isBlank()) return HostToolResult("Give the draft's text.", isError = true)
        options.problem()?.let { return HostToolResult(it, isError = true) }
        val relays = account.privateStorageRelayList.flow.value + account.localRelayList.flow.value
        if (relays.isEmpty()) return HostToolResult("Not saved: the user has no private or local relays to keep drafts on. They can add some in Settings › Relays.", isError = true)
        val (template, _) = noteTemplate(options, null)
        val id = UUID.randomUUID().toString()
        account.createAndSendDraftInner(id, template)
        return HostToolResult("Saved the draft $id. It shows in the Drafts screen, where the user can open, finish and post it.")
    }

    private suspend fun deleteDraft(arguments: JsonObject): HostToolResult {
        val id = arguments.string("draft")?.trim()
        if (id.isNullOrEmpty()) return HostToolResult("Give the draft's id, from list_drafts.", isError = true)
        val draft = draftNoteOf(id)
        val wrap = draft?.event as? DraftWrapEvent
        if (draft == null || wrap == null || wrap.isDeleted()) return HostToolResult("There is no draft $id. list_drafts shows them.", isError = true)
        account.deleteDraftInner(draft)
        return HostToolResult("Deleted the draft $id.")
    }

    private fun draftNoteOf(id: String): AddressableNote? = id.trim().takeIf { it.isNotEmpty() }?.let { account.getOrCreateDraftNote(it) }

    // --- Scheduled posts ---

    /**
     * A kind 1 signed now with its created_at at the publish time and parked in the
     * scheduled-post store, which publishes it then, as the composer's Schedule does.
     */
    private suspend fun schedule(arguments: JsonObject): HostToolResult {
        val store = accountViewModel.host.scheduledPostStore ?: return HostToolResult("This app can't schedule posts.", isError = true)
        val at = scheduleTimeOf(arguments) ?: return HostToolResult("Give when to post: `at` as a date and time (2026-12-24T09:00, in the user's time zone unless it has an offset) or `in_minutes`.", isError = true)
        if (at <= TimeUtils.now() + MIN_SCHEDULE_SECONDS) return HostToolResult("That time is not in the future. To post now, use post_note_with_options.", isError = true)
        val options = NoteOptions.of(arguments)
        if (options.text.isBlank()) return HostToolResult("Give the text to post.", isError = true)
        options.problem()?.let { return HostToolResult(it, isError = true) }
        val (built, missing) = noteTemplate(options, null)
        val template = EventTemplate<Event>(createdAt = at, kind = built.kind, tags = built.tags, content = built.content)
        account.broadcaster.refuseIfCitesPrivateNote(template.tags, template.content)
        account.sendMined(template, PoWReplay.Schedule(at)) { ready ->
            val (event, relays, _) = account.createPostEvent(ready)
            store.add(
                ScheduledPost(
                    id = UUID.randomUUID().toString(),
                    accountPubkey = event.pubKey,
                    signedEventJson = event.toJson(),
                    relayUrls = relays.map { it.url },
                    extraEventsJson = emptyList(),
                    publishAtSec = at,
                    createdAtSec = TimeUtils.now(),
                ),
            )
        }
        val pow = if (account.powDifficultyFor(template.kind) != null) " It mines proof of work first (the user's setting), then joins the list." else ""
        val meta = if (missing.isEmpty()) "" else "\nNo image details (imeta) for ${missing.joinToString()}: it could not be downloaded."
        return HostToolResult("Scheduled for ${formatTime(at)}. It shows under Scheduled posts.$pow$meta")
    }

    private suspend fun listScheduled(): HostToolResult {
        val store = accountViewModel.host.scheduledPostStore ?: return HostToolResult("This app can't schedule posts.")
        val posts =
            store
                .listFor(account.signer.pubKey)
                .filter { it.status in ACTIVE_SCHEDULED }
                .sortedBy { it.publishAtSec }
        if (posts.isEmpty()) return HostToolResult("No posts are waiting to go out.")
        return HostToolResult(
            posts.joinToString("\n\n") { post ->
                "${post.id} · ${formatTime(post.publishAtSec)} · ${post.status.name.lowercase()}" +
                    (post.lastError?.let { " ($it)" } ?: "") + "\n" + oneLine(contentOf(post)).take(NOTE_CHARS)
            },
        )
    }

    private suspend fun cancelScheduled(arguments: JsonObject): HostToolResult {
        val store = accountViewModel.host.scheduledPostStore ?: return HostToolResult("This app can't schedule posts.", isError = true)
        val id = arguments.string("id")?.trim()
        if (id.isNullOrEmpty()) return HostToolResult("Give the scheduled post's id, from list_scheduled_posts.", isError = true)
        if (store.listFor(account.signer.pubKey).none { it.id == id }) return HostToolResult("There is no scheduled post $id. list_scheduled_posts shows them.", isError = true)
        return if (store.cancel(id)) {
            HostToolResult("Cancelled. It won't be posted.")
        } else {
            HostToolResult("Not cancelled: it is being sent right now, or was already sent or cancelled.", isError = true)
        }
    }

    private fun contentOf(post: ScheduledPost): String = runCatching { Event.fromJson(post.signedEventJson).content }.getOrDefault("")

    // --- Status ---

    /** The NIP-38 general status the drawer's status box edits: set, replaced, or cleared when blank. */
    private suspend fun setStatus(arguments: JsonObject): HostToolResult {
        val text = arguments.string("text")?.trim().orEmpty()
        val current = account.cache.getOrCreateAddressableNote(Address(UserStatusEvent.KIND, account.signer.pubKey, UserStatusEvent.GENERAL))
        val existing = (current.event as? UserStatusEvent)?.takeIf { it.content.isNotBlank() }
        return when {
            text.isEmpty() && existing == null -> HostToolResult("There is no status to clear.")
            text.isEmpty() -> {
                account.deleteStatus(current)
                HostToolResult("Cleared your status.")
            }
            existing != null -> {
                account.updateStatus(current, text)
                HostToolResult("Status set to: $text")
            }
            else -> {
                account.createStatus(text)
                HostToolResult("Status set to: $text")
            }
        }
    }

    // --- Targets and notes ---

    private sealed interface Target {
        class External(
            val id: ExternalId,
        ) : Target

        class Problem(
            val message: String,
        ) : Target
    }

    private fun externalIdOf(arguments: JsonObject): Target {
        arguments.string("url")?.trim()?.takeIf { it.isNotEmpty() }?.let { url ->
            val scope = UrlId.toScopeOrNull(url) ?: return Target.Problem("$url is not a web link.")
            return Target.External(UrlId(scope))
        }
        arguments.string("hashtag")?.let { normalizeHashtag(it) }?.let { return Target.External(HashtagId(it)) }
        arguments.string("geohash")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { hash ->
            if (!isGeohash(hash)) return Target.Problem("$hash is not a geohash.")
            return Target.External(GeohashId(hash))
        }
        return Target.Problem("Say what to comment on: a note, a url, a hashtag or a geohash.")
    }

    private fun targetOf(arguments: JsonObject): String {
        arguments.string("note")?.let { ref ->
            val note = cachedNote(ref)
            return (note?.author?.toBestDisplayName()?.let { "$it's " } ?: "a ") + "note" +
                (note?.event?.content?.let { " (“${oneLine(it).take(SNIPPET)}”)" } ?: "")
        }
        arguments.string("url")?.let { return "the web page $it" }
        arguments.string("hashtag")?.let { return "the hashtag #${it.trim().removePrefix("#")}" }
        arguments.string("geohash")?.let { return "the place (geohash) $it" }
        return "nothing given"
    }

    /** The note [text] names (`note1…`, `nevent1…`, `naddr1…`, `nostr:` or hex), from the cache or the relays. */
    private suspend fun note(text: String): Note? {
        val bare = text.trim().removePrefix("nostr:")
        val address = (Nip19Parser.uriToRoute(bare)?.entity as? NAddress)
        if (address != null) {
            val note = account.cache.getOrCreateAddressableNote(address.address())
            if (note.event == null) {
                fetchInto(Filter(kinds = listOf(address.kind), authors = listOf(address.author), tags = mapOf("d" to listOf(address.dTag)), limit = 1))
            }
            return note.takeIf { it.event != null }
        }
        val id = decodeEventIdAsHexOrNull(bare) ?: return null
        val cached = account.cache.getNoteIfExists(id)
        cached?.takeIf { it.event != null }?.let { return it }
        // A note only private notes cite is not asked for: its id is private.
        if (cached?.isKnownOnlyPrivately() == true) return null
        fetchInto(Filter(ids = listOf(id)))
        return account.cache.getNoteIfExists(id)?.takeIf { it.event != null }
    }

    private suspend fun fetchInto(filter: Filter) {
        val relays = (account.homeRelays.flow.value + account.defaultGlobalRelays.flow.value).take(MAX_FETCH_RELAYS)
        if (relays.isEmpty()) return
        val found =
            try {
                account.client.fetchFirst(FETCH_ID, relays.associateWith { listOf(filter) }, FETCH_TIMEOUT_MS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Fetching a note failed", e)
                null
            } ?: return
        account.cache.justConsume(found, null, wasVerified = false)
    }

    private fun cachedNote(text: String?): Note? {
        val bare = text?.trim()?.removePrefix("nostr:") ?: return null
        (Nip19Parser.uriToRoute(bare)?.entity as? NAddress)?.let { return account.cache.getOrCreateAddressableNote(it.address()) }
        return decodeEventIdAsHexOrNull(bare)?.let { account.cache.getNoteIfExists(it) }
    }

    private fun unknownNote(text: String) = HostToolResult("Could not find the note $text. Give its note1…, nevent1…, naddr1… or hex id.", isError = true)

    private fun idOf(event: Event): String = NNote.create(event.id)

    private fun agoOf(createdAt: Long): String {
        val seconds = (TimeUtils.now() - createdAt).coerceAtLeast(0)
        return when {
            seconds < HOUR -> "${seconds / 60} min ago"
            seconds < DAY -> "${seconds / HOUR} h ago"
            else -> "${seconds / DAY} d ago"
        }
    }

    /**
     * What post_note_with_options, quote_note, save_draft and schedule_post take beyond the
     * note: the composer's content warning, expiration, location (geohash), topics and files.
     */
    class NoteOptions(
        val text: String,
        val contentWarning: String?,
        val expiresInHours: Long?,
        val geohash: String?,
        val hashtags: List<String>,
        val media: List<String>,
    ) {
        /** The text with each attached file's link at the end, unless the text already has it. */
        fun textWithMedia(): String {
            val missing = media.filter { it !in text }
            return if (missing.isEmpty()) text else (text + "\n" + missing.joinToString("\n")).trim()
        }

        fun problem(): String? {
            media.firstOrNull { !isWebUrl(it) }?.let { return "$it is not an https link. Upload the file with upload_file first and attach the link it returns." }
            if (geohash != null && !isGeohash(geohash)) return "$geohash is not a geohash."
            if (expiresInHours != null && expiresInHours <= 0) return "expires_in_hours must be at least 1."
            return null
        }

        /** The options for the approval card, one per line. */
        fun describeExtras(): String =
            buildString {
                media.filter { it !in text }.forEach { append("\n$it") }
                if (hashtags.isNotEmpty()) append("\nTopics: " + hashtags.joinToString(" ") { "#$it" })
                contentWarning?.let { append("\nMarked sensitive" + if (it.isBlank()) "" else ": $it") }
                expiresInHours?.let { append("\nAsks relays to delete it after $it hours") }
                geohash?.let { append("\nTagged with the place (geohash) $it, visible to anyone") }
            }

        companion object {
            fun of(arguments: JsonObject) =
                NoteOptions(
                    text = arguments.string("text")?.trim().orEmpty(),
                    contentWarning = arguments.string("content_warning")?.trim(),
                    expiresInHours = arguments.long("expires_in_hours"),
                    geohash =
                        arguments
                            .string("geohash")
                            ?.trim()
                            ?.lowercase()
                            ?.ifEmpty { null },
                    hashtags = arguments.strings("hashtags").mapNotNull(::normalizeHashtag).distinct(),
                    media =
                        arguments
                            .strings("media")
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .distinct(),
                )
        }
    }

    companion object {
        const val NAME = "amethyst-posting"
        const val POST_WITH_OPTIONS = "post_note_with_options"
        const val QUOTE = "quote_note"
        const val EDIT = "edit_note"
        const val POLL = "post_poll"
        const val ARTICLE = "post_article"
        const val PICTURE = "post_picture"
        const val COMMENT = "comment"
        const val HIGHLIGHT = "highlight"
        const val LIST_DRAFTS = "list_drafts"
        const val SAVE_DRAFT = "save_draft"
        const val DELETE_DRAFT = "delete_draft"
        const val SCHEDULE = "schedule_post"
        const val LIST_SCHEDULED = "list_scheduled_posts"
        const val CANCEL_SCHEDULED = "cancel_scheduled_post"
        const val SET_STATUS = "set_status"
        const val POST_ZAP_POLL = "post_zap_poll"
        const val VOTE = "vote_in_poll"
        const val GROUP_THREAD = "post_group_thread"
        private const val TAG = "PostingToolServer"

        /** Every call that publishes, pays (a zap vote), or changes the user's drafts or scheduled posts. */
        val ALWAYS_ASK =
            setOf(
                POST_WITH_OPTIONS,
                QUOTE,
                EDIT,
                POLL,
                POST_ZAP_POLL,
                VOTE,
                GROUP_THREAD,
                ARTICLE,
                PICTURE,
                COMMENT,
                HIGHLIGHT,
                SAVE_DRAFT,
                DELETE_DRAFT,
                SCHEDULE,
                CANCEL_SCHEDULED,
                SET_STATUS,
            )

        private const val PAYMENT_TIMEOUT_MS = 90_000L

        /** How long a zap handed to the wallet waits for the wallet to refuse it. */
        private const val WALLET_REFUSAL_WINDOW_MS = 10_000L
        private const val NO_WALLET = "No wallet is connected, so nothing was paid. The user can connect one (Nostr Wallet Connect) in Settings › Zaps."
        private const val NO_ANSWER = "The wallet hasn't answered. The payment may or may not have gone through: check the wallet before trying again."

        /** How post_note_with_options goes out: in public, under a throwaway key, or gift-wrapped to some people. */
        sealed interface PostMode {
            data object Public : PostMode

            data object Anonymous : PostMode

            class Private(
                val recipients: List<String>,
            ) : PostMode

            class Problem(
                val message: String,
            ) : PostMode
        }

        /** The mode `anonymous` and `private_to` ask for; the two can't go together. */
        fun postModeOf(arguments: JsonObject): PostMode {
            val anonymous = arguments.bool("anonymous") == true
            val people = arguments.strings("private_to").map { it.trim() }.filter { it.isNotEmpty() }
            if (people.isEmpty()) return if (anonymous) PostMode.Anonymous else PostMode.Public
            if (anonymous) return PostMode.Problem("A post is either private (private_to) or anonymous, not both: a private note is wrapped with the user's own key.")
            val keys = people.map { decodePublicKeyAsHexOrNull(it.removePrefix("nostr:")) ?: return PostMode.Problem("$it is not a person's key: give npub1…, nprofile1… or hex.") }
            return PostMode.Private(keys.distinct())
        }

        /** The option codes a vote picks, or why it can't. */
        class PollChoice(
            val codes: List<String>? = null,
            val problem: String? = null,
        )

        /**
         * The options [wanted] names among [options] (code to label): each by its number in the list
         * (from 1), its label (any case), or, with [matchCodes], its code. [single] takes exactly one.
         */
        fun pollChoices(
            options: List<Pair<String, String>>,
            wanted: List<String>,
            matchCodes: Boolean,
            single: Boolean,
        ): PollChoice {
            if (wanted.isEmpty()) return PollChoice(problem = "Give the option to vote for.")
            val list = options.mapIndexed { i, option -> "${i + 1}. ${option.second}" }.joinToString("; ")
            val codes =
                wanted
                    .map { text ->
                        val value = text.trim()
                        val number = value.removeSuffix(".").toIntOrNull()
                        val byLabel = options.firstOrNull { it.second.trim().equals(value, ignoreCase = true) }
                        val byCode = if (matchCodes) options.firstOrNull { it.first == value } else null
                        val byNumber = number?.let { options.getOrNull(it - 1) }
                        (byLabel ?: byCode ?: byNumber)?.first ?: return PollChoice(problem = "The poll has no option “$value”. Its options: $list.")
                    }.distinct()
            if (single && codes.size > 1) return PollChoice(problem = "This poll takes one answer: pick one of $list.")
            return PollChoice(codes)
        }

        /** Why a zap poll's sats range or consensus can't be, or null when they can. */
        fun zapPollProblem(
            minSats: Long?,
            maxSats: Long?,
            consensusPercent: Long?,
        ): String? =
            when {
                minSats != null && minSats <= 0 -> "min_sats must be at least 1."
                maxSats != null && maxSats <= 0 -> "max_sats must be at least 1."
                minSats != null && maxSats != null && minSats > maxSats -> "min_sats is above max_sats."
                consensusPercent != null && consensusPercent !in 1..100 -> "consensus_percent is between 1 and 100."
                else -> null
            }

        /**
         * Whether a zap poll whose `closed_at` is [closedAt] has closed by [now]. The composer writes a
         * timestamp; the zap poll card reads small values as days after [createdAt], so both are read.
         */
        fun zapPollClosed(
            closedAt: Long,
            createdAt: Long,
            now: Long,
        ): Boolean = if (closedAt > TIMESTAMP_FLOOR) closedAt < now else createdAt + closedAt * (DAY + ZAP_LEEWAY) < now

        private const val TIMESTAMP_FLOOR = 1_000_000_000L
        private const val ZAP_LEEWAY = 120L

        /** A NIP-29 group as the tools take it: [relay] and [group], or `relay'id` in [group]. */
        fun groupRefOf(
            relay: String?,
            group: String?,
        ): Pair<NormalizedRelayUrl, String>? {
            val text = group?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val (host, id) =
                if ('\'' in text) {
                    text.substringBeforeLast('\'') to text.substringAfterLast('\'')
                } else {
                    (relay ?: return null) to text
                }
            val url = RelayUrlNormalizer.normalizeOrNull(host.trim()) ?: return null
            return id.trim().takeIf { it.isNotEmpty() }?.let { url to it }
        }

        /** The ones that only read: they run without asking. */
        val READ_ONLY_TOOLS = listOf(LIST_DRAFTS, LIST_SCHEDULED)

        private val ACTIVE_SCHEDULED = setOf(ScheduledPostStatus.PENDING, ScheduledPostStatus.PUBLISHING, ScheduledPostStatus.FAILED)

        private const val DEFAULT_LIMIT = 20
        private const val MAX_LIMIT = 50
        private const val NOTE_CHARS = 500
        private const val SNIPPET = 80
        private const val HOUR = 3_600L
        private const val DAY = 86_400L
        private const val MIN_SCHEDULE_SECONDS = 30L
        private const val MAX_FETCH_RELAYS = 20
        private const val FETCH_ID = "assistant-posting-note"
        private const val FETCH_TIMEOUT_MS = 8_000L
        private const val MEDIA_TIMEOUT_MS = 30_000L
        const val MIN_POLL_OPTIONS = 2
        const val MAX_POLL_OPTIONS = 20
        private const val READ_ONLY = "This account can't sign: it was opened with a public key only. Nothing was sent."

        private val GEOHASH = Regex("^[0123456789bcdefghjkmnpqrstuvwxyz]{1,12}$")

        fun isGeohash(text: String) = GEOHASH.matches(text)

        fun isWebUrl(text: String) = text.startsWith("https://") || text.startsWith("http://")

        /** `#Nostr ` → `Nostr`; null when nothing is left or it has spaces. */
        fun normalizeHashtag(text: String): String? = text.trim().removePrefix("#").takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }

        /** Why [labels] can't be a poll's options, or null when they can. */
        fun pollProblem(labels: List<String>): String? =
            when {
                labels.size < MIN_POLL_OPTIONS -> "A poll needs at least $MIN_POLL_OPTIONS options."
                labels.size > MAX_POLL_OPTIONS -> "A poll takes at most $MAX_POLL_OPTIONS options."
                labels.map { it.lowercase() }.toSet().size < labels.size -> "Two options are the same: make each one different."
                else -> null
            }

        /** When schedule_post should post: `in_minutes` from now, or `at`. */
        fun scheduleTimeOf(
            arguments: JsonObject,
            now: Long = TimeUtils.now(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): Long? {
            arguments.long("in_minutes")?.let { return now + it * 60 }
            return arguments.string("at")?.let { parseTime(it, zone) } ?: (arguments["at"] as? JsonPrimitive)?.content?.toLongOrNull()
        }

        /**
         * A moment as epoch seconds from what a model writes: epoch seconds, an ISO-8601 instant or
         * date-time with an offset, or a local date-time (`2026-12-24T09:00`, `2026-12-24 09:00`) or
         * date in [zone].
         */
        fun parseTime(
            text: String,
            zone: ZoneId,
        ): Long? {
            val value = text.trim()
            if (value.isEmpty()) return null
            value.toLongOrNull()?.let { return if (it > 100_000_000_000L) it / 1000 else it }
            val iso = value.replace(' ', 'T')
            return try {
                OffsetDateTime.parse(iso).toEpochSecond()
            } catch (_: DateTimeParseException) {
                try {
                    Instant.parse(iso).epochSecond
                } catch (_: DateTimeParseException) {
                    try {
                        LocalDateTime.parse(iso).atZone(zone).toEpochSecond()
                    } catch (_: DateTimeParseException) {
                        try {
                            LocalDate.parse(iso).atStartOfDay(zone).toEpochSecond()
                        } catch (_: DateTimeParseException) {
                            null
                        }
                    }
                }
            }
        }

        private val TIME_FORMAT = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm z")

        fun formatTime(
            epochSeconds: Long,
            zone: ZoneId = ZoneId.systemDefault(),
        ): String = TIME_FORMAT.format(Instant.ofEpochSecond(epochSeconds).atZone(zone))

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val NOTE_ARG = """"note":{"type":"string","description":"The note's id: note1…, nevent1…, naddr1…, nostr:… or hex"}"""

        private const val OPTION_ARGS =
            """"content_warning":{"type":"string","description":"Marks it sensitive, with this reason (empty for none)"},""" +
                """"expires_in_hours":{"type":"integer","minimum":1,"description":"Asks relays to delete it after this many hours (NIP-40)"},""" +
                """"geohash":{"type":"string","description":"Tags a place, as a geohash; anyone can see it"},""" +
                """"hashtags":{"type":"array","items":{"type":"string"},"description":"Topics to tag beyond the #hashtags in the text"},""" +
                """"media":{"type":"array","items":{"type":"string"},"description":"Links from upload_file to attach; each gets its imeta"}"""

        val TOOLS =
            listOf(
                HostTool(
                    POST_WITH_OPTIONS,
                    "Publishes a note (kind 1) with the composer's options: a content warning, an expiration, a place, extra topics, attached files (links " +
                        "from upload_file) and a quoted note. Public by default; `anonymous` signs it with a throwaway key, `private_to` gift-wraps it so only " +
                        "those people can read it. The user approves each post; show the full post first.",
                    schema(
                        """{"type":"object","properties":{"text":{"type":"string"},"quote":{"type":"string","description":"A note to quote: note1…, nevent1…, naddr1… or hex"},""" +
                            """"anonymous":{"type":"boolean","description":"Sign with a new throwaway key instead of the user's; no files"},""" +
                            """"private_to":{"type":"array","items":{"type":"string"},"description":"npubs: send it privately, gift-wrapped to these people only"},$OPTION_ARGS},"required":["text"]}""",
                    ),
                ),
                HostTool(
                    QUOTE,
                    "Quotes a note: a public note with the user's comment and a link to the quoted note, which shows embedded. The user approves it.",
                    schema("""{"type":"object","properties":{$NOTE_ARG,"text":{"type":"string","description":"The user's comment"},$OPTION_ARGS},"required":["note","text"]}"""),
                ),
                HostTool(
                    EDIT,
                    "Publishes an edit (NIP-41, kind 1010) of one of the user's own text notes, with its whole new text. Apps that support edits show the new text. The user approves it.",
                    schema("""{"type":"object","properties":{$NOTE_ARG,"text":{"type":"string","description":"The note's whole new text"},"summary":{"type":"string","description":"What changed, in a few words"}},"required":["note","text"]}"""),
                ),
                HostTool(
                    POLL,
                    "Publishes a poll (NIP-88, kind 1068) as the app's poll composer makes it: a question and 2 to 20 options, single or multiple choice, optionally closing after some hours. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"question":{"type":"string"},"options":{"type":"array","items":{"type":"string"},"minItems":2,"maxItems":20},"multiple_choice":{"type":"boolean"},"closes_in_hours":{"type":"integer","minimum":1}},"required":["question","options"]}""",
                    ),
                ),
                HostTool(
                    POST_ZAP_POLL,
                    "Publishes a zap poll (NIP-69, kind 6969) as the poll composer's zap option makes it: people vote by zapping the user, optionally within a sats " +
                        "range, with a consensus threshold and a closing time. Needs a Lightning address on the user's profile. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"question":{"type":"string"},"options":{"type":"array","items":{"type":"string"},"minItems":2,"maxItems":20},""" +
                            """"min_sats":{"type":"integer","minimum":1},"max_sats":{"type":"integer","minimum":1},"consensus_percent":{"type":"integer","minimum":1,"maximum":100},""" +
                            """"closes_in_hours":{"type":"integer","minimum":1}},"required":["question","options"]}""",
                    ),
                ),
                HostTool(
                    VOTE,
                    "Votes on a poll: a public NIP-88 response (one option, or several on a multiple-choice poll), or on a zap poll a zap of `sats` to its author " +
                        "carrying the option. Name options by their text or number. The user approves it.",
                    schema(
                        """{"type":"object","properties":{$NOTE_ARG,"options":{"type":"array","items":{"type":"string"},"description":"The options' text or numbers (from 1)"},""" +
                            """"sats":{"type":"integer","minimum":1,"description":"Zap polls only: the vote's amount"},"comment":{"type":"string","description":"Zap polls only: the zap's comment"}},"required":["note","options"]}""",
                    ),
                ),
                HostTool(
                    GROUP_THREAD,
                    "Starts a thread (kind 11) in a NIP-29 relay group, as the group's New thread does: a title and text, sent only to the group's relay. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"relay":{"type":"string","description":"The group's relay, wss://…"},"group":{"type":"string","description":"The group's id (or relay'id)"},""" +
                            """"title":{"type":"string"},"text":{"type":"string"}},"required":["group","title","text"]}""",
                    ),
                ),
                HostTool(
                    ARTICLE,
                    "Publishes a long-form article (kind 30023): title, markdown body, and optionally a summary, a cover image link (from upload_file) and topics. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"title":{"type":"string"},"content":{"type":"string","description":"The article in markdown"},"summary":{"type":"string"},"image":{"type":"string","description":"Cover image link"},"hashtags":{"type":"array","items":{"type":"string"}}},"required":["title","content"]}""",
                    ),
                ),
                HostTool(
                    PICTURE,
                    "Publishes a picture post (NIP-68, kind 20) of one or more images, or a video post of one video, from links upload_file returned, with a caption. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"media":{"type":"array","items":{"type":"string"},"minItems":1},"caption":{"type":"string"},"content_warning":{"type":"string","description":"Marks it sensitive, with this reason"}},"required":["media"]}""",
                    ),
                ),
                HostTool(
                    COMMENT,
                    "Publishes a public comment (NIP-22, kind 1111) on a web page (url), a hashtag, a place (geohash), or a note that isn't a text note " +
                        "(an article, a picture, a video…). Give exactly one target. Text notes take reply_to_note. The user approves it.",
                    schema("""{"type":"object","properties":{"text":{"type":"string"},$NOTE_ARG,"url":{"type":"string"},"hashtag":{"type":"string"},"geohash":{"type":"string"}},"required":["text"]}"""),
                ),
                HostTool(
                    HIGHLIGHT,
                    "Publishes a highlight (NIP-84, kind 9802): a passage quoted from a note or a web page, with an optional comment. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"quote":{"type":"string","description":"The passage, word for word"},$NOTE_ARG,"url":{"type":"string","description":"The web page it comes from"},"comment":{"type":"string"}},"required":["quote"]}""",
                    ),
                ),
                HostTool(
                    LIST_DRAFTS,
                    "Lists the user's saved drafts, newest first: each one's id, age, kind and text.",
                    schema("""{"type":"object","properties":{"limit":{"type":"integer","minimum":1,"maximum":50,"description":"At most this many (20 by default)"}}}"""),
                ),
                HostTool(
                    SAVE_DRAFT,
                    "Saves a note as a draft (encrypted, on the user's private relays) without posting it; it shows in the Drafts screen for the user to finish. Takes post_note_with_options' options. The user approves it.",
                    schema("""{"type":"object","properties":{"text":{"type":"string"},$OPTION_ARGS},"required":["text"]}"""),
                ),
                HostTool(DELETE_DRAFT, "Deletes one of the user's drafts by its id from list_drafts. The user approves it.", schema("""{"type":"object","properties":{"draft":{"type":"string"}},"required":["draft"]}""")),
                HostTool(
                    SCHEDULE,
                    "Schedules a public note to go out later: at a date and time, or in some minutes. Takes post_note_with_options' options. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"text":{"type":"string"},"at":{"type":"string","description":"When, as 2026-12-24T09:00 (the user's time zone unless an offset is given)"},"in_minutes":{"type":"integer","minimum":1},$OPTION_ARGS},"required":["text"]}""",
                    ),
                ),
                HostTool(LIST_SCHEDULED, "Lists the user's scheduled posts still to go out (or that failed): id, when, status and text.", schema("""{"type":"object","properties":{}}""")),
                HostTool(CANCEL_SCHEDULED, "Cancels a scheduled post by its id from list_scheduled_posts. The user approves it.", schema("""{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}""")),
                HostTool(
                    SET_STATUS,
                    "Sets the user's public status (NIP-38), the short line shown under their name; empty text clears it. The user approves it.",
                    schema("""{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}"""),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "amethyst-posting publishes what the app's composers make: notes with options and files (also anonymous, or private to some people), " +
                        "quotes, edits, polls and zap polls and votes on them, group threads, articles, picture posts, comments, highlights, drafts, " +
                        "scheduled posts and the user's status. Show the full post (text, title, " +
                        "options and where it goes) before calling, since the user approves each one; never quote, comment on or highlight a " +
                        "note marked PRIVATE. When the user wants to polish a post themselves, open it with open_composer instead.",
            )
    }
}

/** The `imeta` a linked file gets, as `IMetaAttachments` builds it from a [FileHeader]. */
private fun FileHeader.toIMeta(url: String): IMetaTag {
    val header = this
    return imetaTagBuilder(url) {
        hash(header.hash)
        size(header.size)
        header.mimeType?.let { mimeType(it) }
        header.dim?.takeIf { it.hasSize() }?.let { dims(it) }
        header.blurHash?.let { blurhash(it.blurhash) }
        header.thumbHash?.let { thumbhash(it.thumbhash) }
    }
}

private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()

private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()

/** A list argument, also when the model sends one string (split on new lines). */
private fun JsonObject.strings(key: String): List<String> =
    when (val value = this[key]) {
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.content }
        is JsonPrimitive -> if (value.isString) value.content.split('\n').filter { it.isNotBlank() } else emptyList()
        else -> emptyList()
    }

private fun oneLine(text: String): String = text.replace(Regex("\\s+"), " ").trim()
