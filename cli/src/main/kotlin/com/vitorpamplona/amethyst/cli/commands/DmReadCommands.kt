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
import com.vitorpamplona.amethyst.cli.AwaitTimeout
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.chats.privateDM.files.OpenedDmFile
import com.vitorpamplona.amethyst.commons.chats.privateDM.files.openBlob
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** The `dm` verbs that read the inbox: list, show, watch, await and get-file. */
object DmReadCommands {
    private val TYPES = setOf("text", "file", "reaction", "nip04")

    /** `--type T[,T]`: the row types to keep; none keeps all. */
    private fun types(args: Args): Set<String> {
        val asked =
            args
                .flag("type")
                ?.split(',')
                ?.map { it.trim().lowercase() }
                ?.toSet()
                .orEmpty()
        val unknown = asked - TYPES
        require(unknown.isEmpty()) { "unknown --type '${unknown.first()}' (${TYPES.joinToString(",")})" }
        return asked
    }

    /** Unix seconds, or a span back from now: `90m`, `12h`, `7d`. */
    internal fun pastTime(
        raw: String,
        flag: String,
    ): Long {
        raw.trim().toLongOrNull()?.let { return it }
        val now = TimeUtils.now()
        return now - (NotePostFlags.parseWhen(raw, flag) - now)
    }

    /** `--peer` wins over the positional USER; neither goes with `--room`. */
    private fun peer(
        args: Args,
        room: String?,
    ): String? {
        val peer = args.flag("peer") ?: args.positionalOrNull(0)
        require(room == null || peer == null) { "--room names one conversation and USER every one that person is in; give one of them" }
        return peer
    }

    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = DmCommands.BOOLEAN_FLAGS)
        val roomInput = args.flag("room")
        val peerInput = peer(args, roomInput)
        val since = args.flag("since")?.let { pastTime(it, "--since") }
        val until = args.flag("until")?.let { pastTime(it, "--until") }
        val search = args.flag("search")
        val types = types(args)
        val limit = args.intFlag("limit", 50)
        val timeoutMs = args.timeoutMs(8)
        val withNip04 = args.bool("nip04") || "nip04" in types
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        if (limit < 1) return Output.error("bad_args", "--limit must be > 0")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val peer = peerInput?.let { ctx.requireUserHex(it) }
            val room = roomInput?.let { DmCommands.parseRoom(ctx, it) }

            val inbox = DmInbox.relays(ctx)
            if (inbox.isEmpty()) return Output.error("no_inbox_relays", "configure relays or bootstrap defaults first")

            val synced = DmInbox.sync(ctx, inbox, timeoutMs)
            synced.warnIfStale()
            val selection = DmInbox.Selection(peer, room, since, until, search, types, limit)
            val nip17 = DmInbox.messages(ctx, DmInbox.storedWraps(ctx), selection, synced.relayOf)
            val nip04 = if (withNip04) DmInbox.nip04(ctx, selection, timeoutMs) else emptyList()
            val shown = (nip17 + nip04).sortedBy { it.createdAt }.takeLast(limit)
            Output.emit(
                mapOf(
                    "peer" to peer,
                    "room" to room?.users?.sorted(),
                    "count" to shown.size,
                    "messages" to shown.map { it.toJson() },
                ) + synced.fields(),
            )
            return 0
        }
    }

    suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutSecs = args.longFlag("timeout", 8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val id = args.positional(0, "event_id")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val inbox = DmInbox.relays(ctx)
            if (inbox.isEmpty()) return Output.error("no_inbox_relays", "configure relays or bootstrap defaults first")
            val synced = DmInbox.sync(ctx, inbox, timeoutSecs * 1000)
            synced.warnIfStale()
            val message = DmCommands.findRumor(ctx, id, timeoutSecs) ?: return Output.error("not_found", "no DM $id in your inbox")
            val row =
                (message as? BaseDMGroupEvent)?.let { decryptedRow(it, "", "", ctx.signer.pubKey) }
                    ?: return Output.error("bad_args", "$id is not a DM (kind ${message.kind})")
            val reactions = DmCommands.reactionsTo(ctx, message)
            Output.emit(
                row.toJson() - setOf("wrap_id", "relay") +
                    mapOf(
                        "reactions" to
                            reactions.map {
                                mapOf("event_id" to it.rumor.id, "author" to it.rumor.pubKey, "content" to it.rumor.content, "created_at" to it.rumor.createdAt)
                            },
                        "event" to CliJson.parse(message.toJson()),
                    ),
            )
            return 0
        }
    }

    suspend fun await(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = DmCommands.BOOLEAN_FLAGS)
        // `--peer` wins over the optional positional USER when both are given.
        val peerInput = args.flag("peer") ?: args.positionalOrNull(0)
        val fromInput = args.flag("from")
        val match = args.flag("match")
        val types = types(args)
        val withNip04 = args.bool("nip04") || "nip04" in types
        val asksNew = args.bool("new")
        val timeoutSecs = args.longFlag("timeout", 30)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        if (peerInput == null && fromInput == null && match == null && types.isEmpty() && !asksNew) {
            return Output.error("bad_args", "dm await [USER] [--match TEXT] [--from USER] [--type T] [--new]: say what to wait for")
        }
        // Without a text to look for, anything already here would end the wait at once.
        val onlyNew = asksNew || match == null

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.signer.pubKey
            val peer = peerInput?.let { ctx.requireUserHex(it) }
            val from = fromInput?.let { ctx.requireUserHex(it) }

            val inbox = DmInbox.relays(ctx)
            if (inbox.isEmpty()) return Output.error("no_inbox_relays", "configure relays or bootstrap defaults first")

            // What came since the last look counts, as does what a sender's slow clock dated before it.
            val lastLook = inbox.map { ctx.state.dmSince[it.url] }.let { seen -> if (seen.any { it == null }) null else seen.filterNotNull().min() }
            val selection = DmInbox.Selection(peer = peer, types = types, since = lastLook?.minus(TimeUtils.twoDays()))

            fun wanted(row: DecryptedDm) =
                (match == null || match in row.searchText) &&
                    (from == null || row.from == from) &&
                    (!onlyNew || from != null || row.from != me)

            val hit =
                withTimeoutOrNull(timeoutSecs * 1000) {
                    val startedAt = TimeUtils.now()
                    val synced = DmInbox.sync(ctx, inbox, idleTimeoutMs = 3_000)
                    synced.warnIfStale()
                    val held = DmInbox.storedWraps(ctx)
                    val legacy = if (withNip04) DmInbox.nip04Events(ctx, peer, selection.since, null, 3_000) else emptyList()
                    val here =
                        if (onlyNew) {
                            emptyList()
                        } else {
                            DmInbox.messages(ctx, held, selection, synced.relayOf) + legacy.mapNotNull { DmInbox.nip04Row(ctx, it, "") }.filter(selection::takesNip04)
                        }
                    here.firstOrNull(::wanted)
                        ?: arrivals(ctx, inbox, selection, startedAt, withNip04, (held + legacy).mapTo(HashSet()) { it.id }) { it.takeIf(::wanted) }
                }
            if (hit != null) {
                Output.emit(hit.toJson())
                return 0
            }
            val what = listOfNotNull(match?.let { "matching '$it'" }, (from ?: peer)?.let { "from $it" }).joinToString(" ")
            throw AwaitTimeout("no DM $what within ${timeoutSecs}s")
        }
    }

    /** `dm watch`: every message as it arrives, until `--timeout` or the process is stopped. */
    suspend fun watch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = DmCommands.BOOLEAN_FLAGS)
        val roomInput = args.flag("room")
        val peerInput = peer(args, roomInput)
        val types = types(args)
        val withNip04 = args.bool("nip04") || "nip04" in types
        val timeoutMs = args.timeoutMsOrNull()
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val selection =
                DmInbox.Selection(
                    peer = peerInput?.let { ctx.requireUserHex(it) },
                    room = roomInput?.let { DmCommands.parseRoom(ctx, it) },
                    types = types,
                )
            val inbox = DmInbox.relays(ctx)
            if (inbox.isEmpty()) return Output.error("no_inbox_relays", "configure relays or bootstrap defaults first")

            // What is already here is not news.
            DmInbox.sync(ctx, inbox, idleTimeoutMs = 8_000).warnIfStale()
            val seen = DmInbox.storedWraps(ctx).mapTo(HashSet()) { it.id }
            val startedAt = TimeUtils.now()
            if (withNip04) DmInbox.nip04Events(ctx, selection.peer, startedAt, null, 3_000).mapTo(seen) { it.id }

            suspend fun print() =
                arrivals<Unit>(ctx, inbox, selection, startedAt, withNip04, seen) { row ->
                    Output.emit(row.toJson())
                    null
                }
            if (timeoutMs != null) withTimeoutOrNull(timeoutMs) { print() } else print()
            return 0
        }
    }

    /**
     * Hands [take] each message [selection] takes as the relays deliver it, until it returns
     * something, which this returns. [seen] holds the ids that are no news. The subscription asks two
     * days before [startedAt] (a wrap's date is drawn from there), so a message that lands between the
     * caller's read and it still comes.
     */
    private suspend fun <T : Any> arrivals(
        ctx: Context,
        inbox: Set<NormalizedRelayUrl>,
        selection: DmInbox.Selection,
        startedAt: Long,
        withNip04: Boolean,
        seen: MutableSet<HexKey>,
        take: suspend (DecryptedDm) -> T?,
    ): T? {
        val me = ctx.signer.pubKey
        val requests = DmCommands.giftWrapReqs(inbox, me, startedAt).toMutableList()
        if (withNip04) {
            requests +=
                (ctx.nip65ReadRelays() + ctx.outboxRelays()).associateWith {
                    listOf(
                        Filter(kinds = listOf(EncryptedDmEvent.KIND), tags = mapOf("p" to listOf(me)), since = startedAt),
                        Filter(kinds = listOf(EncryptedDmEvent.KIND), authors = listOf(me), since = startedAt),
                    )
                }
        }

        // Several relays deliver at once; one reader opens them, in arrival order.
        val arrivals = Channel<Pair<NormalizedRelayUrl, Event>>(Channel.UNLIMITED)
        val listener =
            object : SubscriptionListener {
                override suspend fun onEvent(
                    event: Event,
                    isLive: Boolean,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    arrivals.send(relay to event)
                }
            }

        val rooms = HashMap<HexKey, List<HexKey>>()
        val subscriptions = requests.map { newSubId() to ctx.dialable(it) }.filter { it.second.isNotEmpty() }
        subscriptions.forEach { (id, filters) -> ctx.client.subscribe(id, filters, listener) }
        try {
            for ((relay, event) in arrivals) {
                if (event.id in seen || !ctx.verifyAndStore(event)) continue
                seen.add(event.id)
                val row =
                    when (event) {
                        is GiftWrapEvent -> DmInbox.arrived(ctx, event, selection, relay.url, rooms)
                        is EncryptedDmEvent -> DmInbox.nip04Row(ctx, event, relay.url)?.takeIf { selection.takesNip04(it) }
                        else -> null
                    }
                row?.let { take(it) }?.let { return it }
            }
            return null
        } finally {
            subscriptions.forEach { (id, _) -> ctx.client.unsubscribe(id) }
        }
    }

    /** `dm get-file EVENT_ID --out PATH`: what the app does to show or save a file message. */
    suspend fun getFile(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val out = File(args.requireFlag("out"))
        val timeoutSecs = args.longFlag("timeout", 8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val id = args.positional(0, "event_id")
        if (out.isDirectory) return Output.error("bad_args", "--out is a directory; name the file to write")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val message = DmCommands.findRumor(ctx, id, timeoutSecs) ?: return Output.error("not_found", "no DM $id in your inbox")
            val file = message as? ChatMessageEncryptedFileHeaderEvent ?: return Output.error("bad_args", "$id is not a file message (kind ${message.kind})")
            val blob = ctx.blossom.download(file.url()) ?: return Output.error("not_found", "the server has no file at ${file.url()}")
            return when (val opened = file.openBlob(blob)) {
                is OpenedDmFile.Opened -> {
                    out.writeBytes(opened.bytes)
                    Output.emit(
                        mapOf(
                            "event_id" to id,
                            "out" to out.absolutePath,
                            "size_bytes" to opened.bytes.size,
                            "mime_type" to file.mimeType(),
                            "url" to file.url(),
                            "original_hash" to file.originalHash(),
                        ),
                    )
                    0
                }

                is OpenedDmFile.WrongFile -> {
                    Output.error("hash_mismatch", "the file is not the one the message names: expected ${opened.expected}, got ${opened.actual}")
                }

                OpenedDmFile.Unreadable -> {
                    Output.error("decrypt_failed", "the message's key does not open this file")
                }
            }
        }
    }
}
