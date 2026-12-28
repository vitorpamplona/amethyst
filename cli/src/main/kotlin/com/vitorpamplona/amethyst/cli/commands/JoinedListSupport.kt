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

import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.coroutines.cancellation.CancellationException

/**
 * Joining and leaving through one of the account's own lists (public chats, ephemeral rooms,
 * communities, location channels, relay groups): the newest version is read from the relays first,
 * then the app's own list state signs the next one over it, private entries included.
 */
internal object JoinedListSupport {
    /** One of the account's lists. */
    class JoinedList(
        val kind: Int,
        /** The list's state in the account: what the app's edits of this list queue on. */
        val state: (Account) -> Any,
    )

    /** What became of an edit. [signed] is null when the list already said so. */
    class Outcome(
        val listed: Boolean,
        val signed: Event?,
        val ack: Map<NormalizedRelayUrl, PublishResult>,
    ) {
        val changed: Boolean get() = signed != null
        val accepted: Boolean get() = signed == null || ack.values.any { it.accepted }

        /** Why no relay took the new version, or null when one did. */
        fun refusal(): String? = if (accepted) null else ack.entries.joinToString("; ") { (url, result) -> "${url.url}: ${result.message}" }
    }

    /**
     * The account with the newest version of its [list] applied: asked of [relays] and the outbox.
     * Fails with `fetch_failed` when none answers (see [ActionSupport.newestOwn]).
     */
    suspend fun refresh(
        ctx: Context,
        list: JoinedList,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Account {
        val account = ctx.account()
        ActionSupport.newestOwn(ctx, Filter(kinds = listOf(list.kind), limit = 1), relays, timeoutMs)?.let { account.cache.justConsumeMyOwnEvent(it) }
        return account
    }

    /**
     * Makes [list] name (or stop naming, when [join] is false) the thing [isListed] looks for, by
     * publishing what [edit] signs. Nothing is published when the list already reads that way.
     */
    suspend fun apply(
        ctx: Context,
        list: JoinedList,
        join: Boolean,
        relays: Set<NormalizedRelayUrl>,
        isListed: suspend (Account) -> Boolean,
        edit: suspend (Account) -> Event?,
    ): Outcome {
        val account = refresh(ctx, list, relays)
        if (isListed(account) == join) return Outcome(join, null, emptyMap())
        val signed = account.editListTracked(list.state(account)) { edit(account) } ?: return Outcome(!join, null, emptyMap())
        val ack = ctx.publish(signed, relays.ifEmpty { ActionSupport.accountOutbox(ctx) })
        return Outcome(if (ack.values.any { it.accepted }) join else !join, signed, ack)
    }

    /**
     * [apply] for a verb that already did its main work (made the channel, sent the join request):
     * a list that can't be read or stored doesn't fail it. Returns `joined`, with `join_note` when
     * the list did not take the change.
     */
    suspend fun tryApply(
        ctx: Context,
        list: JoinedList,
        join: Boolean,
        isListed: suspend (Account) -> Boolean,
        edit: suspend (Account) -> Event?,
    ): Map<String, Any?> =
        try {
            val outcome = apply(ctx, list, join, emptySet(), isListed, edit)
            mapOf("joined" to outcome.listed) + (outcome.refusal()?.let { mapOf("join_note" to "no relay accepted the updated list ($it)") } ?: emptyMap())
        } catch (e: CliFailure) {
            mapOf("joined" to isListed(ctx.account()), "join_note" to e.message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The signer refused, timed out or could not read the private half: the main event is out, and must be reported.
            mapOf("joined" to isListed(ctx.account()), "join_note" to "the list was not updated: ${reason(e)}")
        }

    fun reason(e: Exception) = e.message ?: e::class.simpleName

    /**
     * The account's [lists] for reading: the newest versions on [relays] and the outbox applied, or
     * what the store holds when none answers. True when a relay answered.
     */
    suspend fun refreshForReading(
        ctx: Context,
        lists: List<JoinedList>,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Boolean {
        val account = ctx.account()
        val filter = Filter(kinds = lists.map { it.kind }, authors = listOf(ctx.identity.pubKeyHex))
        val targets = relays + ctx.outboxRelays()
        val served = targets.isNotEmpty() && ctx.drainResult(targets.associateWith { listOf(filter) }, timeoutMs).anyRelayServed
        ctx.store.query<Event>(filter).forEach { account.cache.justConsumeMyOwnEvent(it) }
        return served
    }

    /** Reports [outcome] as the verb's result: [fields], `joined`, `changed` and the publish's acks. */
    fun emit(
        outcome: Outcome,
        fields: Map<String, Any?>,
    ): Int {
        val signed = outcome.signed
        if (signed == null) {
            Output.emit(fields + mapOf("joined" to outcome.listed, "changed" to false))
            return 0
        }
        if (outcome.ack.isEmpty()) return RawEventSupport.noRelays()
        RawEventSupport.publishGuard(outcome.ack, signed.id)?.let { return it }
        Output.emit(fields + mapOf("joined" to outcome.listed, "changed" to true, "event_id" to signed.id, "kind" to signed.kind) + RawEventSupport.ackFields(outcome.ack))
        return 0
    }

    private const val DEFAULT_TIMEOUT_MS = 8_000L
}
