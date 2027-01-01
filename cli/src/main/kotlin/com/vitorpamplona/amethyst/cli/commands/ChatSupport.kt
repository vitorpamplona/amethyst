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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.chats.publicChannels.channelMessageTemplate
import com.vitorpamplona.amethyst.commons.chats.publicChannels.tagChannelMessage
import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayReadFailure
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.EmojiPackState
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.selectedPackEmojis
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLoader
import com.vitorpamplona.amethyst.commons.rendering.EventRendererRegistry
import com.vitorpamplona.amethyst.commons.rendering.RenderContext
import com.vitorpamplona.amethyst.commons.rendering.json.JsonEventFormatter
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip19Bech32.decodeEventIdAsHexOrNull
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.selection.EmojiListEvent
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarningReason
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * What amy's chat verbs (`chat`, `relaygroup message|messages`) share: loading a channel's recent
 * messages into the app's own [Channel] model, and composing a message the way the app's chat
 * composer does ([tagChannelMessage] → custom emoji → [channelMessageTemplate]).
 */
internal object ChatSupport {
    /**
     * Drains [filters] (the app's own channel filters) and loads what arrives into [notes], each
     * event from the relay that served it, so the [Channel] the cache keeps for it fills up the way
     * the app's does. Deletions the store holds are applied first ([OneShotNoteCache.addAll]).
     */
    suspend fun load(
        ctx: Context,
        notes: OneShotNoteCache,
        filters: List<RelayBasedFilter>,
        timeoutMs: Long,
    ) {
        if (filters.isEmpty()) return
        val byRelay = filters.groupBy({ it.relay }, { it.filter })
        notes.addAll(ctx.drain(byRelay, timeoutMs))
    }

    /**
     * [load], but each relay is paged past its per-REQ cap (quartz's `fetchAllPages`, through
     * [Context.drainAllPages]) until a filter's `limit` is reached, so `--limit 2000` returns 2000
     * messages from a relay that answers 500 at a time. A filter whose `limit` is below [atLeast]
     * (the app's 200-message window) is raised to it. Returns the relays that ended their walk
     * early, with why: what they gave before that is loaded, and there may be more.
     */
    suspend fun loadAllPages(
        ctx: Context,
        notes: OneShotNoteCache,
        filters: List<RelayBasedFilter>,
        timeoutMs: Long,
        atLeast: Int? = null,
    ): Map<NormalizedRelayUrl, RelayReadFailure> {
        if (filters.isEmpty()) return emptyMap()
        val byRelay =
            filters.groupBy({ it.relay }) { relayFilter ->
                val filter = relayFilter.filter
                val limit = filter.limit
                if (atLeast != null && limit != null && limit < atLeast) filter.copy(limit = atLeast) else filter
            }
        val ends = ConcurrentHashMap<NormalizedRelayUrl, PagedFetchResult>()
        notes.addAll(ctx.drainAllPages(byRelay, idleTimeoutMs = timeoutMs, onRelayResult = { relay, result -> ends[relay] = result }))
        return byRelay.keys
            .mapNotNull { relay ->
                val end = ends[relay]
                (if (end == null) RelayReadFailure.NOT_DIALED else RelayReadFailure.of(end))?.let { relay to it }
            }.toMap()
    }

    /** The newest [limit] messages [channel] holds, oldest first. */
    fun messages(
        channel: Channel,
        limit: Int,
    ): List<Note> =
        channel.notes
            .mapNotNull { _, note -> note.takeIf { it.event != null } }
            .sortedBy { it.createdAt() ?: 0 }
            .takeLast(limit)

    /**
     * The custom emoji of the account's selected packs (kind:10030 → its kind:30030s, the private
     * ones of our own packs decrypted), resolved as the app's [EmojiPackState] resolves them.
     */
    suspend fun selectedEmojis(
        ctx: Context,
        timeoutMs: Long,
    ): List<EmojiPackState.EmojiMedia> {
        val me = ctx.identity.pubKeyHex
        val listFilter = Filter(kinds = listOf(EmojiListEvent.KIND), authors = listOf(me), limit = 1)
        val outbox = ctx.outboxRelays()
        if (outbox.isNotEmpty()) ctx.drain(outbox.associateWith { listOf(listFilter) }, timeoutMs)
        val list = ctx.latestReplaceable(me, EmojiListEvent.KIND) as? EmojiListEvent ?: return emptyList()
        val loose = EmojiPackState.looseEmojisOf(list)
        val addresses = list.emojiPacks()
        if (addresses.isEmpty()) return loose

        fun filterOf(
            kind: Int,
            author: HexKey,
            dTag: String,
        ) = Filter(kinds = listOf(kind), authors = listOf(author), tags = mapOf("d" to listOf(dTag)), limit = 1)
        val missing = addresses.filter { ctx.store.query<EmojiPackEvent>(filterOf(it.kind, it.pubKeyHex, it.dTag)).isEmpty() }
        if (missing.isNotEmpty()) {
            val requests =
                missing
                    .flatMap { address -> ctx.readRelaysOf(address.pubKeyHex).map { it to filterOf(address.kind, address.pubKeyHex, address.dTag) } }
                    .groupBy({ it.first }, { it.second })
            if (requests.isNotEmpty()) ctx.drain(requests, timeoutMs)
        }
        val packs = addresses.mapNotNull { a -> ctx.store.query<EmojiPackEvent>(filterOf(a.kind, a.pubKeyHex, a.dTag)).maxByOrNull { it.createdAt } }
        return selectedPackEmojis(packs, ctx.signer, loose)
    }

    /**
     * [text] as the app's chat composer sends it into [channel]: tagged ([tagChannelMessage]; the
     * people and notes it cites are loaded from the store first so their hints are the app's), with
     * the `emoji` tags of the account's packs, as an answer to [reply] when given. Null for a channel
     * that isn't a public chat.
     */
    suspend fun compose(
        ctx: Context,
        notes: OneShotNoteCache,
        channel: Channel,
        text: String,
        reply: Note?,
        warning: String? = null,
        expiresAt: Long? = null,
        nickname: String? = null,
        teleported: Boolean = false,
        geohash: String? = null,
        attachments: List<IMetaTag> = emptyList(),
        timeoutMs: Long = 8_000,
    ): EventTemplate<out Event>? {
        notes.tag(text)
        reply?.author?.let { notes.addUsers(listOf(it.pubkeyHex), fetchMissing = true) }
        val tagger = tagChannelMessage(text, reply, notes.cache)
        val emojis = customEmojiTagsIn(text, selectedEmojis(ctx, timeoutMs))
        return channelMessageTemplate(
            channel = channel,
            message = tagger.message,
            mentions = tagger.pTags.orEmpty(),
            reply = reply,
            emojis = emojis,
            me = ctx.identity.pubKeyHex,
            warning = warning,
            expiresAt = expiresAt,
            geohash = geohash,
            attachments = attachments,
            nickname = nickname,
            teleported = teleported,
        )
    }

    /**
     * [template] signed as the app's chat composer sends it (`Account.sendMined`): mined first when
     * the account's PoW settings mine its kind (public chat: kinds 42 and 1311), or at `--pow` when
     * given ([pow], 0 not at all). Null, after reporting `timeout`, when `--pow-timeout` ran out:
     * nothing may be published then.
     */
    suspend fun <T : Event> signMined(
        ctx: Context,
        template: EventTemplate<T>,
        pow: NotePostFlags.Pow?,
    ): Event? {
        val account = ctx.account()
        val signer = NotePostFlags.powSigner(ctx.signer, pow, template.kind) { account.powDifficultyFor(template.kind) }
        if (signer === ctx.signer) return ctx.signer.sign(template)
        return try {
            withContext(Dispatchers.Default) { signer.sign(template) }
        } catch (e: CancellationException) {
            Output.error("timeout", "pow: did not reach the target within ${pow?.timeoutSec}s; nothing was published")
            null
        }
    }

    /** A `note1…`/`nevent1…`/hex event id, or null. */
    fun eventId(input: String): HexKey? = decodeEventIdAsHexOrNull(input.trim().removePrefix("nostr:"))

    /**
     * The message [id] from [notes] (a channel's loaded window), else fetched by id from [relays]
     * (the channel's own): the target of a `--reply-to`. Null when no relay has it.
     */
    suspend fun findInChannel(
        ctx: Context,
        notes: OneShotNoteCache,
        id: HexKey,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Note? {
        notes.cache
            .getNoteIfExists(id)
            ?.takeIf { it.event != null }
            ?.let { return it }
        val filter = Filter(ids = listOf(id))
        val stored = ctx.store.query<Event>(filter)
        val found = stored.ifEmpty { ctx.drain(relays.associateWith { listOf(filter) }, timeoutMs).map { it.second } }
        found.firstOrNull { it.id == id }?.let { event -> notes.add(event, relays.take(1)) }
        return notes.cache.getNoteIfExists(id)?.takeIf { it.event != null }
    }

    /** The `--imeta` files of a message, as `notes post` takes them. */
    fun attachments(args: Args): List<IMetaTag> =
        args
            .flagAll("imeta")
            .flatMap { it.split('|') }
            .map(NotePostFlags::parseImeta)

    /** [text] naming every one of [attachments]: the app's composer puts an uploaded file's URL in the message. */
    fun withAttachmentUrls(
        text: String,
        attachments: List<IMetaTag>,
    ): String = (listOf(text) + attachments.map { it.url }.filter { it !in text }).filter { it.isNotBlank() }.joinToString("\n")

    /** [input] as a geohash, or null when it isn't one. */
    fun geohash(input: String): String? = input.trim().lowercase().takeIf { it.isNotEmpty() && it.length <= 12 && it.all { char -> char in GEOHASH_ALPHABET } }

    /**
     * What the account hides, as the app's screens see it: its mute and block lists, the mute sets
     * it subscribes to and its content settings. Null without an account.
     */
    suspend fun hiddenUsers(
        ctx: Context,
        timeoutMs: Long,
    ): LiveHiddenUsers? {
        if (ctx.anonymous) return null
        val account = ctx.account()
        AccountSync.refreshHomeLists(ctx, account, timeoutMs)
        return account.hiddenUsers.flow.settled()
    }

    /** The authors' names for [messageJson], from the store only: a list stays one relay round-trip. */
    suspend fun renderContext(
        ctx: Context,
        messages: List<Note>,
        timeoutMs: Long,
    ): RenderContext = ProfileLoader.renderContext(NoteSupport.access(ctx), messages.mapNotNull { it.event?.pubKey }, fetchMissing = false, timeoutMs = timeoutMs)

    /** One message, as `chat list` and `relaygroup messages` print it. */
    fun messageJson(
        note: Note,
        renderCtx: RenderContext,
    ): Map<String, Any?> {
        val event = note.event ?: return mapOf("event_id" to note.idHex)
        val rendered = EventRendererRegistry.render(event, renderCtx)
        val details = JsonEventFormatter.toMap(rendered, false)["details"]
        return mapOf(
            "event_id" to event.id,
            "kind" to event.kind,
            "author" to event.pubKey,
            "content" to event.content,
            "created_at" to event.createdAt,
            "reply_to" to note.replyTo?.map { it.idHex }.orEmpty(),
            "content_warning" to event.tags.contentWarningReason(),
            "expiration" to event.tags.expiration(),
            "relays" to note.relays.map { it.url },
            "author_name" to (rendered.author.displayName ?: rendered.author.name),
            "mentions" to rendered.mentions,
            "media" to rendered.media.map(JsonEventFormatter::media),
            "reactions" to note.reactions.mapValues { it.value.size },
        ) + (details?.let { mapOf("details" to it) } ?: emptyMap())
    }

    private const val GEOHASH_ALPHABET = "0123456789bcdefghjkmnpqrstuvwxyz"
}
