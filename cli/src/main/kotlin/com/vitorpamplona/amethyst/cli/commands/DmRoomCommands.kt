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
import com.vitorpamplona.amethyst.commons.chats.privateDM.history.DmInboxReader
import com.vitorpamplona.amethyst.commons.chats.privateDM.rooms.DmRoom
import com.vitorpamplona.amethyst.commons.chats.privateDM.rooms.dmRooms
import com.vitorpamplona.amethyst.commons.chats.privateDM.rooms.markDmRoomAsRead
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLoader
import com.vitorpamplona.amethyst.commons.rendering.RenderSupport
import com.vitorpamplona.amethyst.commons.rendering.json.JsonEventFormatter
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent

/** The `dm` verbs about whole conversations: the Messages list, its pins and its read markers. */
object DmRoomCommands {
    /** `--known` or `--requests`: true, false, or null for both. */
    private fun knownFlag(args: Args): Boolean? {
        val known = args.bool("known")
        val requests = args.bool("requests")
        require(!known || !requests) { "--known and --requests are the two halves of the list; give one of them" }
        return if (known) true else false.takeIf { requests }
    }

    private suspend fun load(
        ctx: Context,
        withNip04: Boolean,
        timeoutMs: Long,
    ): Pair<List<DmRoom>, DmInbox.Sync> {
        val synced = DmInbox.sync(ctx, DmInbox.relays(ctx), timeoutMs)
        synced.warnIfStale()
        val account = ctx.account()
        // Known or request depends on who is followed, hidden and pinned.
        AccountSync.refreshHomeLists(ctx, account, timeoutMs)
        val nip17 = DmInboxReader(ctx.signer).newest(DmInbox.storedWraps(ctx)).map { it.rumor }
        val nip04 = if (withNip04) DmInbox.nip04Events(ctx, null, null, null, timeoutMs) else emptyList()
        return account.dmRooms(nip17 + nip04) to synced
    }

    suspend fun rooms(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = DmCommands.BOOLEAN_FLAGS)
        val known = knownFlag(args)
        val unread = args.bool("unread")
        val withNip04 = args.bool("nip04")
        val limit = args.intFlag("limit", 50)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (limit < 1) return Output.error("bad_args", "--limit must be > 0")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            if (DmInbox.relays(ctx).isEmpty()) return Output.error("no_inbox_relays", "configure relays or bootstrap defaults first")
            val (all, synced) = load(ctx, withNip04, timeoutMs)
            val matching = all.filter { (known == null || it.known == known) && (!unread || it.unread > 0) }
            val shown = matching.take(limit)
            val names = ProfileLoader.renderContext(NoteSupport.access(ctx), shown.flatMap { it.key.users }, fetchMissing = true, timeoutMs = timeoutMs)
            Output.emit(
                mapOf(
                    "count" to shown.size,
                    "total" to matching.size,
                    "rooms" to
                        shown.map { room ->
                            mapOf(
                                "room" to room.key.users.sorted(),
                                "members" to
                                    room.key.users
                                        .sorted()
                                        .map { JsonEventFormatter.author(RenderSupport.authorRef(it, names)) },
                                "subject" to room.subject,
                                "known" to room.known,
                                "pinned" to room.pinned,
                                "unread" to room.unread,
                                "messages" to room.messages,
                                "last_read_at" to room.lastReadAt.takeIf { it > 0 },
                                "last_message" to lastMessage(ctx, room),
                            )
                        },
                ) + synced.fields(),
            )
            return 0
        }
    }

    private suspend fun lastMessage(
        ctx: Context,
        room: DmRoom,
    ): Map<String, Any?>? {
        val row =
            when (val newest = room.newest) {
                is BaseDMGroupEvent -> decryptedRow(newest, "", "", ctx.signer.pubKey)
                is EncryptedDmEvent -> DmInbox.nip04Row(ctx, newest, "")
                else -> null
            }
        return row?.toJson()?.minus(setOf("wrap_id", "relay", "room"))
    }

    suspend fun pin(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        val roomInput = args.positional(0, "recipient")
        val pinned =
            when (val state = args.positionalOrNull(1)?.lowercase()) {
                null, "on" -> true
                "off" -> false
                else -> return Output.error("bad_args", "dm pin R[,R…] [on|off], not '$state'")
            }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val room = DmCommands.parseRoom(ctx, roomInput)
            return SyncedSettingsSupport.edit(ctx, timeoutMs, mapOf("room" to room.users.sorted(), "pinned" to pinned)) { account ->
                account.settings.setChatroomPin(room, pinned)
            }
        }
    }

    suspend fun markRead(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = DmCommands.BOOLEAN_FLAGS)
        val known = knownFlag(args)
        val all = args.bool("all")
        val withNip04 = args.bool("nip04")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val roomInput = args.positionalOrNull(0)
        if (listOf(roomInput != null, all, known != null).count { it } != 1) {
            return Output.error("bad_args", "dm mark-read R[,R…]|--all|--known|--requests: give exactly one")
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val key = roomInput?.let { DmCommands.parseRoom(ctx, it) }
            val rooms = load(ctx, withNip04, timeoutMs).first.filter { (key == null || it.key == key) && (known == null || it.known == known) }
            if (key != null && rooms.isEmpty()) return Output.error("not_found", "you have no conversation with ${key.users.sorted().joinToString(",")}")
            val account = ctx.account()
            val marked = rooms.filter { it.unread > 0 }
            marked.forEach { account.markDmRoomAsRead(it) }
            if (marked.isNotEmpty()) ctx.graph.platform.saveAccountSettings(account.settings)
            Output.emit(
                mapOf(
                    "marked" to marked.size,
                    "messages" to marked.sumOf { it.unread },
                    "rooms" to marked.map { it.key.users.sorted() },
                ),
            )
            return 0
        }
    }
}
