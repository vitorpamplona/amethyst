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
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport.AddressRef
import com.vitorpamplona.amethyst.commons.actions.MuteSetActions
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListDecryptionCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent

/**
 * The `amy muteset` verbs over the account's subscription list: subscriptions, subscribe,
 * unsubscribe. The next version of the list and whether a set applies are decided by commons
 * `MuteSetActions`. A write needs the list's current version: when no relay answers and the store
 * has none, nothing is signed (`no_relay_served`), so an unseen list is never replaced by a new one.
 */
internal object MuteSetSubscriptionCommands {
    suspend fun subscriptions(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest, positionals = 0)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val read = MuteSetSupport.fetchSubscriptionList(ctx, timeoutMs)
            if (!read.known) return Output.error("no_relay_served", MuteSetSupport.LIST_NOT_KNOWN)
            val list = read.list
            val entries = if (list == null) emptyList() else MuteSetSupport.entries(ctx, list) ?: return decryptFailed()
            val public = list?.publicSubscribedMuteSets().orEmpty().mapTo(HashSet()) { it.address }
            val found = MuteSetSupport.fetchSets(ctx, entries.map { AddressRef(it.address, setOfNotNull(it.relayHint)) }, timeoutMs)
            val rows = SubscribedMuteSet.fromSubscriptions(entries.map { it to found[it.address] })
            Output.emit(
                mapOf(
                    "pubkey" to ctx.identity.pubKeyHex,
                    "event_id" to list?.id,
                    "count" to rows.size,
                    "applied_word_count" to rows.sumOf { it.appliedWords.size },
                    "word_limit" to MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL,
                    "subscriptions" to rows.map { row(it, isPrivate = it.address !in public) },
                ),
            )
            return 0
        }
    }

    suspend fun subscribe(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest, positionals = 1)
        val setArg = args.positional(0, "set")
        val relayFlag = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (relayFlag.size > 1) return Output.error("bad_args", "--relay takes one hint")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val outbox = RawEventSupport.requireOutbox(ctx) ?: return RawEventSupport.noRelays()
            val ref = MuteSetSupport.resolve(ctx, setArg) ?: return MuteSetSupport.badSet(setArg)
            val set = MuteSetSupport.fetchSet(ctx, ref, timeoutMs)
            val fields = target(ref.address) + mapOf("title" to set?.title(), "found" to (set != null))
            return emitWrite(ctx, outbox, fields, subscribeEdit(ctx, ref, relayFlag.firstOrNull() ?: ref.relays.firstOrNull(), timeoutMs))
        }
    }

    suspend fun unsubscribe(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = MuteSetSupport.args(rest, positionals = 1)
        val setArg = args.positional(0, "set")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val outbox = RawEventSupport.requireOutbox(ctx) ?: return RawEventSupport.noRelays()
            val ref = MuteSetSupport.resolve(ctx, setArg) ?: return MuteSetSupport.badSet(setArg)
            val edit = listEdit(ctx, timeoutMs) { decryption, list -> MuteSetActions.unsubscribe(ctx.signer, decryption, list, ref.address) }
            return emitWrite(ctx, outbox, target(ref.address), edit)
        }
    }

    /**
     * `create --subscribe`'s second write: the subscription's own fields, or its error, as a map.
     * The set stays published either way.
     */
    suspend fun subscribeTo(
        ctx: Context,
        ref: AddressRef,
        relayHint: NormalizedRelayUrl?,
        outbox: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Map<String, Any?> =
        when (val edit = subscribeEdit(ctx, ref, relayHint, timeoutMs)) {
            is Edit.Signed -> {
                val ack = ctx.publish(edit.event, outbox)
                mapOf("changed" to true, "based_on" to edit.basedOn, "event_id" to edit.event.id) + RawEventSupport.ackFields(ack)
            }

            is Edit.Unchanged -> {
                mapOf("changed" to false, "based_on" to edit.basedOn)
            }

            is Edit.Failed -> {
                mapOf("changed" to false, "error" to edit.code, "detail" to edit.detail)
            }
        }

    /** Whether the account subscribes to [address]; null when its list could not be read. */
    suspend fun isSubscribed(
        ctx: Context,
        address: Address,
        timeoutMs: Long,
    ): Boolean? {
        val read = MuteSetSupport.fetchSubscriptionList(ctx, timeoutMs)
        if (!read.known) return null
        val list = read.list ?: return false
        return MuteSetSupport.entries(ctx, list)?.any { it.address == address }
    }

    private sealed interface Edit {
        class Signed(
            val event: SubscribedMuteSetsListEvent,
            val basedOn: String?,
        ) : Edit

        class Unchanged(
            val basedOn: String?,
        ) : Edit

        class Failed(
            val code: String,
            val detail: String,
        ) : Edit
    }

    private suspend fun subscribeEdit(
        ctx: Context,
        ref: AddressRef,
        relayHint: NormalizedRelayUrl?,
        timeoutMs: Long,
    ) = listEdit(ctx, timeoutMs) { decryption, list -> MuteSetActions.subscribe(ctx.signer, decryption, list, ref.address, relayHint) }

    /**
     * Reads the account's list and runs [edit] on it. A null list reaches [edit] only when a relay
     * answered that the account has none.
     */
    private suspend fun listEdit(
        ctx: Context,
        timeoutMs: Long,
        edit: suspend (SubscribedMuteSetsListDecryptionCache, SubscribedMuteSetsListEvent?) -> MuteSetSubscriptionResult,
    ): Edit {
        val read = MuteSetSupport.fetchSubscriptionList(ctx, timeoutMs)
        if (!read.known) return Edit.Failed("no_relay_served", "${MuteSetSupport.LIST_NOT_KNOWN} and the local store holds none; nothing was signed, so a list amy could not see is not replaced")
        val basedOn = read.list?.id
        return when (val result = edit(SubscribedMuteSetsListDecryptionCache(ctx.signer), read.list)) {
            is MuteSetSubscriptionResult.Signed -> Edit.Signed(result.event, basedOn)
            MuteSetSubscriptionResult.AlreadySubscribed, MuteSetSubscriptionResult.NotSubscribed -> Edit.Unchanged(basedOn)
            is MuteSetSubscriptionResult.Failed -> Edit.Failed("signer_error", result.cause.message ?: result.cause.toString())
        }
    }

    private suspend fun emitWrite(
        ctx: Context,
        outbox: Set<NormalizedRelayUrl>,
        fields: Map<String, Any?>,
        edit: Edit,
    ): Int =
        when (edit) {
            is Edit.Signed -> {
                RawEventSupport.publishAndEmit(ctx, edit.event, outbox, fields + mapOf("changed" to true, "based_on" to edit.basedOn))
            }

            is Edit.Unchanged -> {
                Output.emit(fields + mapOf("changed" to false, "based_on" to edit.basedOn))
                0
            }

            is Edit.Failed -> {
                Output.error(edit.code, edit.detail)
            }
        }

    private fun target(address: Address) = mapOf("address" to address.toValue(), "naddr" to MuteSetSupport.naddr(address))

    private fun decryptFailed() = Output.error("decrypt_failed", "could not decrypt the private entries of your subscription list")

    private fun row(
        set: SubscribedMuteSet,
        isPrivate: Boolean,
    ): Map<String, Any?> =
        mapOf(
            "address" to set.address.toValue(),
            "naddr" to MuteSetSupport.naddr(set.address),
            "curator" to set.curator,
            "d_tag" to set.address.dTag,
            "relay_hint" to set.relayHint?.url,
            "private" to isPrivate,
            "title" to set.title,
            "word_count" to set.words.size,
            "raw_word_count" to set.rawWordCount,
            "state" to
                when {
                    set.state.applies -> "applied"
                    set.state == SubscribedMuteSet.State.OverLimit -> "over_limit"
                    else -> "unavailable"
                },
            "created_at" to set.createdAt,
        )
}
