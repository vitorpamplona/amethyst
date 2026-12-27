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
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLoader
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag

/** What `article`, `wiki` and `highlight` share: naming what was published, listing an author's and deleting yours. */
object LongformSupport {
    /** `address` and `naddr` of [address], the form other apps open. */
    suspend fun naddr(
        ctx: Context,
        address: Address,
    ): Map<String, Any?> {
        val relays = ctx.outboxRelays().take(NADDR_RELAYS)
        return mapOf("address" to address.toValue(), "naddr" to NAddress.createOrNull(address.kind, address.pubKeyHex, address.dTag, relays))
    }

    /** The `emoji` tags of the account's packs for the `:code:`s in [text], as every composer adds them. */
    suspend fun packEmojis(
        ctx: Context,
        text: String,
    ): List<EmojiUrlTag> = if (NoteDelivery.emojiCodes(listOf(text)).isEmpty()) emptyList() else customEmojiTagsIn(text, ChatSupport.selectedEmojis(ctx, EMOJI_TIMEOUT_MS))

    /** `<group> list [USER] [--limit N]`: the newest events of [kinds] by USER, or by you. */
    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
        name: String,
        kinds: List<Int>,
        /** What the events are about, read from the verb's own flags: then everyone's are listed, unless USER is named. */
        about: (Args) -> Map<String, List<String>>? = { null },
    ): Int {
        val args = Args(rest)
        val tags = about(args)
        val userArg = args.positionalOrNull(0)
        val limit = args.intFlag("limit", 50)
        require(limit > 0) { "--limit must be > 0" }
        val timeoutMs = args.timeoutMs(8)
        val chosen = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (userArg == null && tags == null && ctx.anonymous) return@use Output.error("bad_args", "$name list USER")
            val user =
                when {
                    userArg != null -> ctx.requireUserHex(userArg)
                    tags != null -> null
                    else -> ctx.identity.pubKeyHex
                }
            val access = NoteSupport.access(ctx)
            val filter = Filter(kinds = kinds, authors = user?.let { listOf(it) }, tags = tags, limit = limit)
            val relays = chosen.ifEmpty { user?.let { EventLocator.authorOutboxRelays(access, it, timeoutMs) }.orEmpty() + ctx.outboxRelays() + ctx.bootstrapRelays() }
            val events = NoteSupport.read(ctx, filter, relays, timeoutMs).sortedByDescending { it.createdAt }
            Output.emit(mapOf("author" to user, "count" to events.size, "${name}s" to rows(ctx, events, timeoutMs), "queried_relays" to relays.map { it.url }))
            0
        }
    }

    /** [events] as `notes show` renders them, without the body, each with its address. */
    suspend fun rows(
        ctx: Context,
        events: List<Event>,
        timeoutMs: Long,
    ): List<Map<String, Any?>> {
        val render = ProfileLoader.renderContext(NoteSupport.access(ctx), events.map { it.pubKey }, fetchMissing = false, timeoutMs = timeoutMs)
        return events.map { event ->
            val address = (event as? AddressableEvent)?.address()?.toValue()
            mapOf("address" to address) + NoteSupport.render(event, render, includeBody = false)
        }
    }

    /** `<group> delete REF… --yes`: a NIP-09 deletion of your own event of [kind], named by its `d`, address or id. */
    suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
        name: String,
        kind: Int,
        normalize: (String) -> String = { it },
    ): Int {
        val args = Args(rest)
        val inputs = args.positional.distinct()
        if (inputs.isEmpty()) return Output.error("bad_args", "$name delete ${name.uppercase()}… --yes")
        val yes = args.bool("yes")
        val extra = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        if (!yes) return Output.error("bad_args", "this asks every relay to delete it for good; pass --yes")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val events =
                inputs.map { input ->
                    val byId = GitSupport.resolveEventId(input) != null
                    val named = if (byId || kind < 30_000) null else RawEventSupport.resolveAddress(if (':' in input || input.startsWith("naddr1")) input else normalize(input), kind, me)
                    val event = if (named != null) ActionSupport.load(ctx, named, args) else ActionSupport.event(ctx, args, input)
                    if (event == null || event.kind != kind) return@use Output.error("not_found", "no $name $input")
                    if (event.pubKey != me) return@use Output.error("forbidden", "$input is by ${event.pubKey}; only its author can delete it")
                    event
                }
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            events.forEach { notes.add(it) }
            DeleteCommand.deleteEvents(ctx, notes, events, extra)
        }
    }

    private const val NADDR_RELAYS = 3
    private const val EMOJI_TIMEOUT_MS = 8_000L
}
