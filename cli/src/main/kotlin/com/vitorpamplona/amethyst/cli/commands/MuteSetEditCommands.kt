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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.MuteSetActions
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEditResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEntries
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordCheck
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.EventTag
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent

/**
 * The `amy muteset` verbs that write a set: create, edit, add, remove, delete. Each outcome
 * (a blank title, a refused word, nothing to change) is decided by commons `MuteSetActions`.
 */
internal object MuteSetEditCommands {
    suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest, positionals = 0)
        val title = args.requireFlag("title")
        val description = args.flag("description")
        val words = args.flag("words")?.let(MuteSetSupport::commaList).orEmpty()
        val dTag = args.flag("d")
        val subscribe = args.bool("subscribe")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (dTag != null && dTag.isBlank()) return Output.error("bad_args", "--d cannot be blank")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val outbox = RawEventSupport.requireOutbox(ctx) ?: return RawEventSupport.noRelays()
            if (dTag != null) {
                val existing = MuteSetSupport.own(MuteSetEvent.createAddress(ctx.identity.pubKeyHex, dTag))
                if (newestOwn(ctx, existing.address, timeoutMs) != null) return Output.error("exists", "you already have a mute set with d tag '$dTag'")
            }
            val event =
                when (val result = MuteSetActions.create(ctx.signer, title, description, atThreadRoots(ctx, words, timeoutMs), dTag)) {
                    is MuteSetEditResult.Signed -> result.event
                    MuteSetEditResult.BlankTitle -> return blankTitle()
                    MuteSetEditResult.NotFound, MuteSetEditResult.Unchanged, is MuteSetEditResult.WordRefused -> error("create cannot return $result")
                }
            val set = OwnedMuteSet.of(event)
            return RawEventSupport.publishAndEmit(ctx, event, outbox, MuteSetSupport.summary(event, set) + mapOf("words" to set.words) + MuteSetSupport.entries(set)) {
                // Creating a set and subscribing to it are two writes: a failed second one leaves
                // the set published, as the app does, and the output says why. The hint is where
                // the set was just sent.
                if (!subscribe) return@publishAndEmit emptyMap()
                val subscription = MuteSetSubscriptionCommands.subscribeTo(ctx, MuteSetSupport.own(event.address()), outbox.firstOrNull(), outbox, timeoutMs)
                mapOf("subscription" to subscription)
            }
        }
    }

    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest, positionals = 1)
        val setArg = args.positional(0, "set")
        val title = args.flag("title")
        val description = args.flag("description")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (title == null && description == null) return Output.error("bad_args", "muteset edit needs --title or --description")

        return withOwnSet(dataDir, setArg, timeoutMs) { ctx, set, outbox ->
            val currentTitle = set.title()
            if (title == null && currentTitle == null) return@withOwnSet Output.error("bad_args", "this set has no title: give --title too")
            val result = MuteSetActions.rename(ctx.signer, set, title ?: currentTitle.orEmpty(), description ?: set.description())
            val fields = mapOf("based_on" to set.id)
            when (result) {
                is MuteSetEditResult.Signed -> RawEventSupport.publishAndEmit(ctx, result.event, outbox, MuteSetSupport.summary(result.event) + fields + mapOf("changed" to true))
                MuteSetEditResult.Unchanged -> emit(MuteSetSupport.summary(set) + fields + mapOf("changed" to false))
                MuteSetEditResult.BlankTitle -> blankTitle()
                MuteSetEditResult.NotFound, is MuteSetEditResult.WordRefused -> error("rename cannot return $result")
            }
        }
    }

    suspend fun add(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest, positionals = 2)
        val setArg = args.positional(0, "set")
        val words = MuteSetSupport.commaList(args.positional(1, "word"))
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (words.isEmpty()) return Output.error("bad_args", "no word given")

        return withOwnSet(dataDir, setArg, timeoutMs) { ctx, set, outbox ->
            val result = MuteSetActions.addWords(ctx.signer, set, atThreadRoots(ctx, words, timeoutMs))
            wordEdit(ctx, set, result.event, outbox, "added" to result.added, "refused" to result.refused.map { (word, reason) -> mapOf("word" to word, "reason" to reasonCode(reason)) })
        }
    }

    /**
     * [words] with each reply among them turned into its thread's root, the only id that hides
     * anything ([MuteSetEntries.atThreadRoot]). Looks in the store, then on the user's and the hinted relays.
     * An id in [held] stays as it is: a set may hold a reply's own id, written by another client.
     */
    private suspend fun atThreadRoots(
        ctx: Context,
        words: List<String>,
        timeoutMs: Long,
        held: Set<HexKey> = emptySet(),
    ): List<String> {
        val threads = words.mapNotNull { MuteSetEntries.parse(it) as? EventTag }.filter { it.eventId !in held }
        if (threads.isEmpty()) return words

        suspend fun stored() = ctx.store.query<Event>(Filter(ids = threads.map { it.eventId })).associateBy { it.id }
        var events = stored()
        if (threads.any { it.eventId !in events }) {
            val relays = ctx.readRelaysOf(ctx.identity.pubKeyHex) + threads.mapNotNull { it.relayHint }
            ctx.drain(relays.associateWith { listOf(Filter(ids = threads.map { it.eventId })) }, timeoutMs)
            events = stored()
        }
        return words.map { word -> MuteSetEntries.atThreadRoot(word) { id -> if (id in held) null else events[id] } }
    }

    suspend fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest, positionals = 2)
        val setArg = args.positional(0, "set")
        val words = MuteSetSupport.commaList(args.positional(1, "word"))
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (words.isEmpty()) return Output.error("bad_args", "no word given")

        return withOwnSet(dataDir, setArg, timeoutMs) { ctx, set, outbox ->
            val result = MuteSetActions.removeWords(ctx.signer, set, atThreadRoots(ctx, words, timeoutMs, held = MuteSetEntries.of(set).threads))
            wordEdit(ctx, set, result.event, outbox, "removed" to result.removed, "missing" to result.missing)
        }
    }

    suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest, positionals = 1)
        val setArg = args.positional(0, "set")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        return withOwnSet(dataDir, setArg, timeoutMs) { ctx, set, outbox ->
            val deletion = MuteSetActions.delete(ctx.signer, set)
            // Deleting only deletes: a subscription to the set stays, and the output says so.
            val stillSubscribed = MuteSetSubscriptionCommands.isSubscribed(ctx, set.address(), timeoutMs)
            RawEventSupport.publishAndEmit(
                ctx,
                deletion,
                outbox,
                mapOf("d_tag" to set.dTag(), "address" to set.address().toValue(), "deleted_event_id" to set.id, "still_subscribed" to stillSubscribed),
            )
        }
    }

    /**
     * Opens a context, resolves [setArg] to one of the user's own sets at its newest version, and
     * runs [block] with it. `bad_args` for someone else's set, `not_found` when there is none.
     */
    private suspend fun withOwnSet(
        dataDir: DataDir,
        setArg: String,
        timeoutMs: Long,
        block: suspend (Context, MuteSetEvent, Set<NormalizedRelayUrl>) -> Int,
    ): Int {
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val outbox = RawEventSupport.requireOutbox(ctx) ?: return RawEventSupport.noRelays()
            val ref = MuteSetSupport.resolve(ctx, setArg) ?: return MuteSetSupport.badSet(setArg)
            if (ref.address.pubKeyHex != ctx.identity.pubKeyHex) return Output.error("bad_args", "${ref.address.toValue()} is not your mute set")
            val set = newestOwn(ctx, ref.address, timeoutMs) ?: return MuteSetSupport.notFound(ref.address)
            return block(ctx, set, outbox)
        }
    }

    /** The user's own set at [address], for an edit: fails with `no_relays` when no relay could say what its newest version is. */
    private suspend fun newestOwn(
        ctx: Context,
        address: Address,
        timeoutMs: Long,
    ): MuteSetEvent? = ActionSupport.newestOwn(ctx, Filter(kinds = listOf(address.kind), tags = mapOf("d" to listOf(address.dTag)), limit = 1), timeoutMs = timeoutMs) as? MuteSetEvent

    /** The output of `add` and `remove`: [next] published, or nothing to publish when no word changed. */
    private suspend fun wordEdit(
        ctx: Context,
        set: MuteSetEvent,
        next: MuteSetEvent?,
        outbox: Set<NormalizedRelayUrl>,
        vararg outcome: Pair<String, Any?>,
    ): Int {
        val fields =
            mapOf("d_tag" to set.dTag(), "changed" to (next != null)) +
                outcome +
                OwnedMuteSet.of(next ?: set).let { mapOf("word_count" to it.distinctWords.size, "entry_count" to it.entries.size) } +
                mapOf("based_on" to set.id)
        return if (next == null) emit(fields) else RawEventSupport.publishAndEmit(ctx, next, outbox, fields)
    }

    private fun emit(fields: Map<String, Any?>): Int {
        Output.emit(fields)
        return 0
    }

    private fun blankTitle() = Output.error("bad_args", "a mute set needs a title: --title cannot be blank")

    private fun reasonCode(reason: MuteSetWordCheck.Refused) =
        when (reason) {
            MuteSetWordCheck.TooShort -> "too_short"
            MuteSetWordCheck.AlreadyThere -> "already_there"
            MuteSetWordCheck.ListFull -> "list_full"
        }
}
