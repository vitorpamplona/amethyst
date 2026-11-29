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
import com.vitorpamplona.amethyst.cli.commands.MuteSetSupport.SetRef
import com.vitorpamplona.amethyst.commons.actions.MuteSetActions
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEditResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordCheck
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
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
        val args = MuteSetSupport.args(rest)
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
            val outbox = MuteSetSupport.requireOutbox(ctx) ?: return MuteSetSupport.noRelays()
            if (dTag != null) {
                val ref = SetRef(MuteSetEvent.createAddress(ctx.identity.pubKeyHex, dTag), emptySet())
                if (MuteSetSupport.fetchSet(ctx, ref, timeoutMs) != null) return Output.error("exists", "you already have a mute set with d tag '$dTag'")
            }
            val event =
                when (val result = MuteSetActions.create(ctx.signer, title, description, words, dTag)) {
                    is MuteSetEditResult.Signed -> result.event
                    else -> return refusal(result)
                }
            val fields = MuteSetSupport.summary(event) + mapOf("words" to event.words())
            if (!subscribe) return MuteSetSupport.publish(ctx, event, outbox, fields)

            val ack = ctx.publish(event, outbox)
            RawEventSupport.publishGuard(ack, event.id)?.let { return it }
            // Creating a set and subscribing to it are two writes: a failed second one leaves the
            // set published, as the app does, and the output says why.
            val subscription = MuteSetSubscriptionCommands.subscribeTo(ctx, SetRef(event.address(), emptySet()), relayHint = null, outbox, timeoutMs)
            Output.emit(fields + RawEventSupport.ackFields(ack) + mapOf("subscription" to subscription))
            return 0
        }
    }

    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest)
        val setArg = args.positional(0, "set")
        val title = args.flag("title")
        val description = args.flag("description")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (title == null && description == null) return Output.error("bad_args", "muteset edit needs --title or --description")

        return withOwnSet(dataDir, setArg, timeoutMs) { ctx, set, outbox ->
            val result = MuteSetActions.rename(ctx.signer, set, title ?: set.title().orEmpty(), description ?: set.description())
            val fields = mapOf("based_on" to set.id)
            when (result) {
                is MuteSetEditResult.Signed -> MuteSetSupport.publish(ctx, result.event, outbox, MuteSetSupport.summary(result.event) + fields + mapOf("changed" to true))
                MuteSetEditResult.Unchanged -> emit(MuteSetSupport.summary(set) + fields + mapOf("changed" to false))
                else -> refusal(result)
            }
        }
    }

    suspend fun add(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest)
        val setArg = args.positional(0, "set")
        val words = MuteSetSupport.commaList(args.positional(1, "word"))
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (words.isEmpty()) return Output.error("bad_args", "no word given")

        return withOwnSet(dataDir, setArg, timeoutMs) { ctx, set, outbox ->
            val result = MuteSetActions.addWords(ctx.signer, set, words)
            val next = result.event
            val fields =
                mapOf(
                    "d_tag" to set.dTag(),
                    "changed" to (next != null),
                    "added" to result.added,
                    "refused" to result.refused.map { (word, reason) -> mapOf("word" to word, "reason" to reasonCode(reason)) },
                    "word_count" to OwnedMuteSet.of(next ?: set).distinctWords.size,
                    "based_on" to set.id,
                )
            if (next == null) emit(fields) else MuteSetSupport.publish(ctx, next, outbox, fields)
        }
    }

    suspend fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest)
        val setArg = args.positional(0, "set")
        val words = MuteSetSupport.commaList(args.positional(1, "word"))
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (words.isEmpty()) return Output.error("bad_args", "no word given")

        return withOwnSet(dataDir, setArg, timeoutMs) { ctx, set, outbox ->
            val result = MuteSetActions.removeWords(ctx.signer, set, words)
            val next = result.event
            val fields =
                mapOf(
                    "d_tag" to set.dTag(),
                    "changed" to (next != null),
                    "removed" to result.removed,
                    "missing" to result.missing,
                    "word_count" to OwnedMuteSet.of(next ?: set).distinctWords.size,
                    "based_on" to set.id,
                )
            if (next == null) emit(fields) else MuteSetSupport.publish(ctx, next, outbox, fields)
        }
    }

    suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest)
        val setArg = args.positional(0, "set")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        return withOwnSet(dataDir, setArg, timeoutMs) { ctx, set, outbox ->
            val deletion = (MuteSetActions.delete(ctx.signer, set) as MuteSetEditResult.Signed).event
            // Deleting only deletes: a subscription to the set stays, and the output says so.
            val stillSubscribed = MuteSetSubscriptionCommands.isSubscribed(ctx, set.address(), timeoutMs)
            MuteSetSupport.publish(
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
            val outbox = MuteSetSupport.requireOutbox(ctx) ?: return MuteSetSupport.noRelays()
            val ref = MuteSetSupport.resolve(ctx, setArg) ?: return MuteSetSupport.badSet(setArg)
            if (ref.address.pubKeyHex != ctx.identity.pubKeyHex) return Output.error("bad_args", "${ref.address.toValue()} is not your mute set")
            val set = MuteSetSupport.fetchSet(ctx, ref, timeoutMs) ?: return MuteSetSupport.notFound(ref.address)
            return block(ctx, set, outbox)
        }
    }

    private fun emit(fields: Map<String, Any?>): Int {
        Output.emit(fields)
        return 0
    }

    private fun refusal(result: MuteSetEditResult<*>): Int =
        when (result) {
            MuteSetEditResult.BlankTitle -> Output.error("bad_args", "a mute set needs a title: --title cannot be blank")
            else -> Output.error("runtime", "unexpected result: $result")
        }

    private fun reasonCode(reason: MuteSetWordCheck.Refused) =
        when (reason) {
            MuteSetWordCheck.TooShort -> "too_short"
            MuteSetWordCheck.AlreadyThere -> "already_there"
            MuteSetWordCheck.ListFull -> "list_full"
        }
}
