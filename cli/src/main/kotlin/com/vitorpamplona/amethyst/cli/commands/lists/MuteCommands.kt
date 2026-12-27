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
package com.vitorpamplona.amethyst.cli.commands.lists

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.commands.ActionSupport
import com.vitorpamplona.amethyst.cli.commands.GitSupport
import com.vitorpamplona.amethyst.cli.commands.PrivateNotes
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import com.vitorpamplona.amethyst.cli.commands.route
import com.vitorpamplona.amethyst.commons.lists.actions.MuteListActions
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.Tag
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip10Notes.threadRootIdOrSelf
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent

/**
 * `amy mute …` / `amy unmute …`: the people, words, hashtags and threads the user hides, in the
 * kind-10000 mute list. Built by commons' [MuteListActions]: new entries are encrypted, as the app
 * writes them, and unmuting also covers the legacy kind-30000 block list, which the app still obeys.
 */
object MuteCommands {
    val USAGE: String =
        """
        |amy mute / unmute — whom and what you hide (NIP-51 kind 10000)
        |
        |  mute list [USER]                           people, words, hashtags and threads, each marked
        |                                              private or public (USER's: the public ones)
        |  mute user USER…                            hide people everywhere
        |  mute word WORD[,WORD…]                     hide notes with a word or phrase
        |  mute hashtag TAG…                          hide notes with a hashtag
        |  mute thread EVENT…                         hide a thread; a reply names its root (a comment only itself)
        |  unmute user|word|hashtag|thread …          the same words, taken off (also from the old
        |                                              block list, kind 30000 `mute`)
        |
        |New entries are encrypted, as the app writes them. One already muted changes nothing.
        |Every verb takes --relay URL[,URL] and --timeout SECS (default 8). An edit reads your newest list
        |first and fails with no_relays when no relay answers. Shareable word sets: amy muteset.
        """.trimMargin()

    private enum class Kind(
        val word: String,
        val tag: String,
        val listKey: String,
        val valueKey: String,
    ) {
        USER("user", "p", "users", "pubkey"),
        WORD("word", "word", "words", "word"),
        HASHTAG("hashtag", "t", "hashtags", "hashtag"),
        THREAD("thread", "e", "threads", "event_id"),
    }

    suspend fun mute(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "mute",
            tail,
            "mute <list|user|word|hashtag|thread>",
            mapOf<String, suspend (Array<String>) -> Int>("list" to { rest -> list(dataDir, rest) }) + edits(dataDir, muting = true),
            help = USAGE,
        )

    suspend fun unmute(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = route("unmute", tail, "unmute <user|word|hashtag|thread>", edits(dataDir, muting = false), help = USAGE)

    private fun edits(
        dataDir: DataDir,
        muting: Boolean,
    ): Map<String, suspend (Array<String>) -> Int> = Kind.entries.associate { kind -> kind.word to { rest -> edit(dataDir, rest, kind, muting) } }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val userArg = args.positionalOrNull(0)
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val me = ctx.identity.pubKeyHex
            val author = userArg?.let { ctx.requireUserHex(it) } ?: me
            val events = ListSupport.read(ctx, author, listOf(MuteListEvent.KIND, FollowSetEvent.KIND), relays, timeoutMs)
            val muteList = events.firstOrNull { it.kind == MuteListEvent.KIND }
            val blockList = events.firstOrNull { it is FollowSetEvent && it.dTag() == FollowSetEvent.BLOCK_LIST_D_TAG }
            val shown = ListSupport.shown(ctx, muteList)
            val legacy = ListSupport.shown(ctx, blockList)

            fun rows(kind: Kind): List<Map<String, Any?>> =
                (rowsOf(shown.public, kind, private = false, legacy = false) + rowsOf(shown.private, kind, private = true, legacy = false)) +
                    rowsOf(legacy.public, kind, private = false, legacy = true) + rowsOf(legacy.private, kind, private = true, legacy = true)
            val byKind = Kind.entries.associate { it.listKey to rows(it) }
            Output.emit(
                mapOf("pubkey" to author, "count" to byKind.values.sumOf { it.size }) + byKind +
                    mapOf("event_id" to muteList?.id, "created_at" to muteList?.createdAt, "block_list_event_id" to blockList?.id) +
                    (if (shown.privateUnreadable || legacy.privateUnreadable) mapOf("private_unreadable" to true) else emptyMap()),
            )
            0
        }
    }

    private fun rowsOf(
        tags: List<Tag>,
        kind: Kind,
        private: Boolean,
        legacy: Boolean,
    ): List<Map<String, Any?>> =
        tags.filter { it.size > 1 && it[0] == kind.tag && it[1].isNotEmpty() }.map { tag ->
            val npub = if (kind == Kind.USER && tag[1].length == 64) mapOf("npub" to runCatching { tag[1].hexToByteArray().toNpub() }.getOrNull()) else emptyMap()
            mapOf<String, Any?>(kind.valueKey to tag[1]) + npub + mapOf("private" to private, "block_list" to legacy)
        }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
        kind: Kind,
        muting: Boolean,
    ): Int {
        val args = ListSupport.args(rest)
        val refs = ListSupport.words(args)
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(refs.isNotEmpty()) { "name at least one ${kind.word.uppercase()}" }
        val local = refs.map { localTag(kind, it) }
        return ListSupport.editing(dataDir) { ctx ->
            val entries =
                refs
                    .zip(local)
                    .flatMap { (ref, tag) -> if (tag != null) listOf(tag) else lookedUp(ctx, args, kind, ref, muting, timeoutMs) }
                    .distinctBy { it[1] }
            val current = ListSupport.ownList(ctx, args, MuteListEvent.KIND, timeoutMs) as? MuteListEvent
            // Read in full before any edit is signed: neither list may lose a private half it could not show.
            val draft = ListSupport.draft(ctx, current)
            if (muting) {
                val edit = MuteListActions.mute(draft, entries, ctx.signer)
                send(ctx, relays, kind, entries, edit.changed, current, edit.event, null, muting)
            } else {
                val blockList = ListSupport.ownSet(ctx, args, FollowSetEvent.KIND, FollowSetEvent.BLOCK_LIST_D_TAG, timeoutMs) as? FollowSetEvent
                val blocked = blockList?.let { ListSupport.draft(ctx, it) }
                val unblocked = blocked?.let { MuteListActions.unblock(it, entries, ctx.signer) } ?: MuteListActions.Edit(null, emptyList())
                val unmuted = if (current != null) MuteListActions.unmute(draft, entries, ctx.signer) else MuteListActions.Edit(null, emptyList())
                send(ctx, relays, kind, entries, (unblocked.changed + unmuted.changed).distinctBy { it[1] }, current, unmuted.event, unblocked.event, muting)
            }
        }
    }

    /** What needs no account or relay, so a bad one is refused before either is touched; null for the rest. */
    private fun localTag(
        kind: Kind,
        ref: String,
    ): Tag? =
        when (kind) {
            Kind.WORD -> {
                requireNotNull(MuteListActions.word(ref)) { "a blank word" }
            }

            Kind.HASHTAG -> {
                requireNotNull(MuteListActions.hashtag(ref)) { "not a hashtag: '$ref'" }
            }

            Kind.USER -> {
                null
            }

            Kind.THREAD -> {
                requireNotNull(GitSupport.resolveEventId(ref)) { "not a note: '$ref' (a 64-hex id, note1… or nevent1…)" }
                null
            }
        }

    private suspend fun lookedUp(
        ctx: Context,
        args: Args,
        kind: Kind,
        ref: String,
        muting: Boolean,
        timeoutMs: Long,
    ): List<Tag> {
        if (kind == Kind.USER) {
            val user = ctx.requireUserHex(ref)
            require(!muting || user != ctx.identity.pubKeyHex) { "cannot mute yourself" }
            return listOf(MuteListActions.user(user))
        }
        // A private note's thread can be muted too (the entry is encrypted), but no relay is asked for it.
        val event = GitSupport.resolveEventId(ref)?.let { PrivateNotes.held(ctx, it) } ?: ListSupport.locate(ctx, args, ref, timeoutMs)?.event
        // The root it names is what is muted. To unmute, the id as typed counts too: another client may
        // have listed a reply's own id, and one that is gone has no root to find.
        val ids = listOfNotNull(event?.threadRootIdOrSelf(), GitSupport.resolveEventId(ref)?.takeIf { !muting }).distinct()
        if (ids.isEmpty()) throw CliFailure("not_found", "event $ref: its thread is not known")
        return ids.map(MuteListActions::thread)
    }

    /** A mute signed but not sent yet, so a caller can fail before it publishes anything of its own. */
    class PendingMute(
        private val ctx: Context,
        private val user: HexKey,
        private val event: MuteListEvent?,
    ) {
        /** Sends it, if the user was not muted already, and says so for the caller's output. */
        suspend fun publish(relays: Set<NormalizedRelayUrl>): Map<String, Any?> {
            if (event == null) return mapOf("blocked" to user, "block_changed" to false)
            val ack = ctx.publish(event, relays.ifEmpty { ActionSupport.accountOutbox(ctx) })
            return mapOf("blocked" to user, "block_changed" to true, "block_event_id" to event.id, "block_accepted" to ack.values.any { it.accepted })
        }
    }

    /** `mute user` for `report --block`. */
    suspend fun muteOf(
        ctx: Context,
        args: Args,
        user: HexKey,
        timeoutMs: Long,
    ): PendingMute {
        require(user != ctx.identity.pubKeyHex) { "cannot mute yourself" }
        val current = ListSupport.ownList(ctx, args, MuteListEvent.KIND, timeoutMs) as? MuteListEvent
        val draft = ListSupport.draft(ctx, current)
        return PendingMute(ctx, user, MuteListActions.mute(draft, listOf(MuteListActions.user(user)), ctx.signer).event)
    }

    private suspend fun send(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        kind: Kind,
        entries: List<Tag>,
        changed: List<Tag>,
        current: MuteListEvent?,
        list: MuteListEvent?,
        blockList: FollowSetEvent?,
        muting: Boolean,
    ): Int {
        val changedValues = changed.mapTo(HashSet<HexKey>()) { it[1] }
        val fields =
            mapOf(
                "op" to if (muting) "mute" else "unmute",
                "type" to kind.word,
                kind.listKey to entries.map { it[1] },
                "changed_${kind.listKey}" to entries.map { it[1] }.filter { it in changedValues },
                "unchanged_${kind.listKey}" to entries.map { it[1] }.filterNot { it in changedValues },
                "changed" to (list != null || blockList != null),
                "based_on" to current?.id,
            )
        if (list == null && blockList == null) {
            Output.emit(fields + mapOf("event_id" to current?.id))
            return 0
        }
        val targets = relays.ifEmpty { ActionSupport.accountOutbox(ctx) }
        if (targets.isEmpty()) return RawEventSupport.noRelays()
        // The old block list first, as the app does.
        val blockFields =
            blockList?.let { event ->
                val ack = ctx.publish(event, targets)
                RawEventSupport.publishGuard(ack, event.id)?.let { return it }
                mapOf("block_list_event_id" to event.id, "block_list_address" to Address(event.kind, event.pubKey, (event as AddressableEvent).dTag()).toValue()) to ack
            }
        if (list == null) {
            Output.emit(fields + blockFields!!.first + mapOf("event_id" to current?.id) + RawEventSupport.ackFields(blockFields.second))
            return 0
        }
        return RawEventSupport.publishAndEmit(ctx, list, targets, fields + blockFields?.first.orEmpty())
    }
}
