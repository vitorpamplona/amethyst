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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayReadFailure
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * The account's own replaceable list as it is before a read-modify-write. [latest] is the newest
 * version known (relays and local store). Without one, a new list may be started only when
 * [mayStartNew]: every outbox relay asked said it holds none. A relay that was down, refused or
 * stopped half way may hold the real list, and a new version replaces it everywhere.
 */
internal class OwnListRead<T : Event>(
    val latest: T?,
    /** Why each outbox relay that did not answer completely didn't. */
    val unanswered: Map<NormalizedRelayUrl, RelayReadFailure>,
    /** False when no outbox relay could be asked, or nobody knew which relays the account writes to. */
    val outboxKnown: Boolean = true,
    /** Whether any relay answered. When none did, [latest] is this machine's copy and may be out of date. */
    val served: Boolean = true,
) {
    val mayStartNew = outboxKnown && unanswered.isEmpty()

    /** Neither a version to build on, nor the certainty that there is none. */
    val unknown = latest == null && !mayStartNew

    /** [unknown], or only a stored copy to build on, which misses what another device changed since. */
    val unsafeToEdit = unknown || !served

    /** `relay: why` for each silent relay, for the user. */
    fun whoDidNotAnswer(): String = unanswered.entries.joinToString("; ") { (relay, why) -> "${relay.url}: ${why.message.ifBlank { why.reason.code }}" }

    /** Why nothing was written, and what to do about a relay that is gone for good. */
    fun whyNotStarted(what: String): String =
        if (latest != null) {
            "no relay answered, and the $what stored here may be out of date: nothing was written. Run it again"
        } else if (unanswered.isEmpty()) {
            "no $what found, but no relay answered for your relay list (kind 10002), so nobody knows where yours would be: nothing was written. Run it again, or `amy relay add` a relay"
        } else {
            "no $what found, but not every relay of your outbox answered (${whoDidNotAnswer()}): a new one could replace the one they hold, so nothing was written. " +
                "Run it again, or `amy relay remove` a relay that is gone for good"
        }

    /** The error for a write that needs [what] and found it [unknown]. */
    fun refuse(
        what: String,
        code: String = "fetch_failed",
    ): Int = Output.error(code, whyNotStarted(what), errorFields())

    /** Which relays gave no answer, and why, for the `unanswered` field of the error. */
    fun errorFields(): Map<String, Any?> = mapOf("unanswered" to unanswered.entries.associate { (relay, why) -> relay.url to "${why.reason.code}: ${why.message}" })
}

internal object OwnLists {
    /**
     * The account's newest event of [kind] (and [dTag]), from its outbox relays plus [relays] and the
     * local store. [alsoAsk] are asked too, but their silence decides nothing.
     */
    suspend inline fun <reified T : Event> read(
        ctx: Context,
        kind: Int,
        timeoutMs: Long,
        dTag: String? = null,
        relays: Set<NormalizedRelayUrl> = emptySet(),
        alsoAsk: Set<NormalizedRelayUrl> = emptySet(),
    ): OwnListRead<T> {
        val me = ctx.identity.pubKeyHex
        // Until the account's own relay list is found (a fresh machine) the outbox is amy's defaults,
        // and a default relay without the list says nothing about the relays the account writes to.
        val outboxKnown = ctx.relaysOf(me) != null || ctx.refreshOwnRelayList()
        val filter = Filter(kinds = listOf(kind), authors = listOf(me), tags = dTag?.let { mapOf("d" to listOf(it)) }, limit = 1)
        val outbox = ctx.outboxRelays() + relays
        val result = ctx.drainResult((outbox + alsoAsk).associateWith { listOf(filter) }, timeoutMs)
        // The drain stored what it verified; the store also has what this machine published before.
        val latest =
            (result.events.map { it.second } + ctx.store.query<Event>(filter))
                .filterIsInstance<T>()
                .filter { filter.match(it) }
                .maxByOrNull { it.createdAt }
        return of(latest, result, ctx.dialable(outbox), outboxKnown)
    }

    /** [asked] are the outbox relays amy may dial: one the user blocked is neither read nor written. */
    fun <T : Event> of(
        latest: T?,
        result: FetchAllResult,
        asked: Set<NormalizedRelayUrl>,
        outboxKnown: Boolean = true,
    ) = OwnListRead(latest, RelayReadFailure.allOf(result, asked), outboxKnown && asked.isNotEmpty(), result.anyRelayServed)
}
