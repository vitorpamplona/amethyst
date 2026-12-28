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
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.RunOptions
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/*
 * How the read verbs (fetch, subscribe, count) say that a relay did not serve them. One wording and
 * one `relay_errors` shape, so a script reads a refusal the same way whatever it asked for.
 */

internal const val CLOSED = "closed"
internal const val AUTH_REQUIRED = "auth_required"
internal const val UNREACHABLE = "unreachable"
internal const val TIMEOUT = "timeout"
internal const val UNSUPPORTED = "unsupported"
internal const val INCOMPLETE = "incomplete"

/** A COUNT nobody answered: quartz does not say why yet. */
internal const val NO_COUNT = "no_count"

/** Never dialed: in the account's blocked list, or outside what `AMY_LOCAL_ONLY` allows. */
internal const val BLOCKED = "blocked"

/** The query has no way to say why: refused, unreachable or silent. */
internal const val NO_ANSWER = "no_answer"

/**
 * Why a relay gave us nothing, in its own words: a CLOSED reason (relay.zapstore.dev
 * answers a large `limit` with `filters are too vague`), an `auth-required` refusal, or
 * the connection error. Without it an empty result looks like an empty relay.
 */
internal class RelayError(
    val reason: String,
    val message: String,
) {
    fun toMap() = mapOf("reason" to reason, "message" to message)

    /** What logs in to a relay that wanted it, unless this run said already whether to. */
    private val loginHint get() = if (reason == AUTH_REQUIRED && RunOptions.auth == null) " (--auth logs in, with a throwaway key when there is no account)" else ""

    /** The relay's own words, or [reason] without any, for `no_relay_served`. */
    fun detail(): String = message.ifEmpty { reason } + loginHint

    /** "closed the request: filters are too vague", for the stderr warning. */
    fun describe(): String {
        val what =
            when (reason) {
                CLOSED -> "closed the request"
                AUTH_REQUIRED -> "requires authentication$loginHint"
                TIMEOUT -> "stopped answering"
                UNSUPPORTED -> "can't compare sets"
                INCOMPLETE -> "stopped partway"
                NO_COUNT -> return message
                BLOCKED -> "was not asked"
                NO_ANSWER -> "gave no answer"
                else -> "could not be reached"
            }
        return if (message.isEmpty()) what else "$what: $message"
    }

    companion object {
        fun toMap(errors: Map<NormalizedRelayUrl, RelayError>): Map<String, Map<String, Any?>> = errors.entries.sortedBy { it.key.url }.associate { it.key.url to it.value.toMap() }

        /** `no_relay_served` (exit 1): nobody we asked, or were told to ask, answered. */
        fun noneServed(errors: Map<NormalizedRelayUrl, RelayError>): Int {
            val detail = errors.entries.sortedBy { it.key.url }.joinToString("; ") { (relay, error) -> "${relay.url}: ${error.detail()}" }
            return Output.error("no_relay_served", detail, mapOf("relay_errors" to toMap(errors)))
        }

        /** One warning per refusing relay on stderr. */
        fun warn(errors: Map<NormalizedRelayUrl, RelayError>) = errors.entries.sortedBy { it.key.url }.forEach { (relay, error) -> Output.warn("${relay.url} ${error.describe()}") }
    }
}

/**
 * Each relay of a single-`REQ` drain that refused it or never finished it. A relay still
 * without EOSE when the idle window ran out ([FetchAllResult.stalled]) is a `timeout`: it
 * came back as an empty success before, indistinguishable from a relay that holds nothing.
 */
internal fun relayErrorsOf(result: FetchAllResult): Map<NormalizedRelayUrl, RelayError> =
    buildMap {
        result.doneReasons.forEach { (relay, reason) -> refusalOf(reason)?.let { put(relay, it) } }
        result.stalled.forEach { relay -> put(relay, RelayError(TIMEOUT, "no EOSE within --timeout")) }
    }

/**
 * The relays of a single-`REQ` drain that sent events and then failed ([relayErrorsOf]) before they had
 * answered in full: how many events each. One that sent all that was [asked] for owes nothing more.
 */
internal fun incompleteOf(
    result: FetchAllResult,
    asked: Filter,
): Map<NormalizedRelayUrl, Int> {
    val failed = relayErrorsOf(result).keys
    if (failed.isEmpty()) return emptyMap()
    val most = minOf(asked.limit ?: Int.MAX_VALUE, asked.ids?.size ?: Int.MAX_VALUE)
    return result.events
        .filter { it.first in failed }
        .groupingBy { it.first }
        .eachCount()
        .filterValues { it < most }
}

/** What became of the relays one answer was asked of, however many requests it took. */
internal class RelayOutcomes {
    private val dialed = LinkedHashSet<NormalizedRelayUrl>()
    private val skipped = LinkedHashSet<NormalizedRelayUrl>()
    private val failed = LinkedHashMap<NormalizedRelayUrl, RelayError>()

    /** Adds how [result] ended for [relays]. What a relay did last is what counts. */
    fun record(
        relays: Set<NormalizedRelayUrl>,
        result: FetchAllResult,
    ) {
        val reached = result.doneReasons.keys + result.stalled
        dialed += reached
        skipped += relays - reached
        failed -= reached
        failed += relayErrorsOf(result)
    }

    /** The relays that were asked. When none was, the ones this run may not dial: their silence proves nothing either. */
    val asked: Set<NormalizedRelayUrl> get() = dialed.ifEmpty { skipped }

    val errors: Map<NormalizedRelayUrl, RelayError> get() = if (dialed.isEmpty()) skipped.associateWith { RelayError(UNREACHABLE, "not asked: blocked, or not allowed by AMY_LOCAL_ONLY") } else failed

    /** Whether relays were asked and not one of them answered. */
    val noneServed: Boolean get() = asked.isNotEmpty() && errors.keys.containsAll(asked)
}

/** A [FetchAllResult.doneReasons] entry as a [RelayError]; null when the relay answered. */
internal fun refusalOf(doneReason: String): RelayError? {
    val kind = doneReason.substringBefore(':')
    val message = doneReason.substringAfter(':', "").trim()
    return when (kind) {
        "closed" -> RelayError(CLOSED, message)
        "auth-refused" -> RelayError(AUTH_REQUIRED, message)
        "cannot" -> RelayError(UNREACHABLE, message)
        else -> null
    }
}

/**
 * A paged walk's ending as a [RelayError]; null unless the relay refused it or stopped
 * answering. Silence is reported too: a walk it ended may be missing everything below its
 * cursor, and before, a relay silent from the start came back as an empty success.
 */
internal fun refusalOf(result: PagedFetchResult): RelayError? =
    when (result.end) {
        PagedFetchResult.End.CLOSED -> RelayError(CLOSED, result.message.orEmpty())
        PagedFetchResult.End.AUTH_REQUIRED -> RelayError(AUTH_REQUIRED, result.message.orEmpty())
        PagedFetchResult.End.CANNOT_CONNECT -> RelayError(UNREACHABLE, result.message.orEmpty())
        PagedFetchResult.End.IDLE -> RelayError(TIMEOUT, "no answer within --timeout")
        else -> null
    }

/**
 * Emits [result], [events] and [tail] plus `relay_errors` (relay URL → `{reason, message}`) and warns on
 * stderr for each of those relays that refused while another one served. When none of the queried relays served the request
 * and nothing came back, it is an error (`no_relay_served`, exit 1) rather than an
 * empty success. When a walk gave up after delivering events ([incomplete]), the result is
 * still emitted, since what arrived is good, and the fetch then fails `incomplete`.
 */
internal fun emitWithRelayErrors(
    result: Map<String, Any?>,
    relays: Set<NormalizedRelayUrl>,
    relayErrors: Map<NormalizedRelayUrl, RelayError>,
    incomplete: Map<NormalizedRelayUrl, Int> = emptyMap(),
    /** The events of the result, or null when they went to a file. */
    events: List<Event>? = null,
    tail: Map<String, Any?> = emptyMap(),
    /** Whether the answer is worth giving although relays failed: by default, when it holds events. */
    served: Boolean = result["count"] != 0,
    /** Prints the result given what follows it, when it is neither events nor just a summary. */
    print: ((rest: Map<String, Any?>) -> Unit)? = null,
): Int {
    val sorted = relayErrors.entries.sortedBy { it.key.url }
    val errors = sorted.associate { it.key.url to it.value.toMap() }

    // The error carries every reason itself; warning first would print each one twice and leave
    // `--json` stderr as more than the one error object.
    if (!served && relays.isNotEmpty() && relayErrors.keys.containsAll(relays)) {
        val detail = sorted.joinToString("; ") { (relay, error) -> "${relay.url}: ${error.detail()}" }
        return Output.error("no_relay_served", detail, mapOf("relay_errors" to errors))
    }

    if (incomplete.isEmpty()) sorted.forEach { (relay, error) -> Output.warn("${relay.url} ${error.describe()}") }

    val rest = if (errors.isEmpty()) tail else tail + ("relay_errors" to errors)
    when {
        print != null -> print(rest)
        events == null -> Output.emit(result + rest)
        else -> Output.events(result, events, rest)
    }
    return if (incomplete.isEmpty()) 0 else incompleteError(result, relayErrors, incomplete)
}

/**
 * `incomplete` (exit 1): a relay delivered events and then gave up, refused or silent (for a
 * paged walk: past its re-asks), so what was written (stdout, or `--out`) is good but not the whole
 * answer. It used to exit 0 with only a `relay_errors` entry, and a script reading the exit
 * code took a partial export for a full one. The payload repeats `count` (and `out`) so the
 * caller can resume with `--until` without parsing stdout.
 */
internal fun incompleteError(
    result: Map<String, Any?>,
    relayErrors: Map<NormalizedRelayUrl, RelayError>,
    incomplete: Map<NormalizedRelayUrl, Int>,
): Int {
    val partial = synchronized(incomplete) { incomplete.entries.sortedBy { it.key.url }.map { it.key to it.value } }
    val errors = synchronized(relayErrors) { relayErrors.entries.sortedBy { it.key.url }.associate { it.key.url to it.value.toMap() } }
    val detail =
        partial.joinToString("; ") { (relay, delivered) ->
            "${relay.url} ${relayErrors[relay]?.describe() ?: "ended the walk"} after $delivered events"
        }
    return Output.error(
        "incomplete",
        detail,
        mapOf(
            "count" to result["count"],
            "out" to result["out"],
            "incomplete_relays" to partial.associate { (relay, delivered) -> relay.url to delivered },
            "relay_errors" to errors,
        ),
    )
}

/**
 * The relays a query goes to. One the caller named and we will not dial (the account's blocked
 * list, or `AMY_LOCAL_ONLY`) is in [refused], so the answer says so instead of looking like that
 * relay had nothing; one of the account's own is left out without a word, as the apps do.
 */
internal class QueryTargets(
    val relays: Set<NormalizedRelayUrl>,
    val refused: Map<NormalizedRelayUrl, RelayError>,
) {
    /** Every relay the answer accounts for. */
    val all: Set<NormalizedRelayUrl> get() = relays + refused.keys

    companion object {
        suspend fun of(
            ctx: Context,
            args: Args,
            default: suspend () -> Set<NormalizedRelayUrl> = { ctx.outboxRelays().ifEmpty { ctx.bootstrapRelays() } },
        ): QueryTargets = of(ctx, RawEventSupport.relayFlag(args), default)

        suspend fun of(
            ctx: Context,
            named: Set<NormalizedRelayUrl>,
            default: suspend () -> Set<NormalizedRelayUrl> = { ctx.outboxRelays().ifEmpty { ctx.bootstrapRelays() } },
        ): QueryTargets {
            if (named.isEmpty()) return QueryTargets(ctx.dialable(default()), emptyMap())
            val relays = ctx.dialable(named)
            val blocked = ctx.blockedRelays()
            val refused =
                (named - relays).associateWith { relay ->
                    RelayError(BLOCKED, if (relay in blocked) "in your blocked relay list (kind 10006)" else "${LocalOnly.ENV}: not on this machine or its private network")
                }
            return QueryTargets(relays, refused)
        }
    }
}
