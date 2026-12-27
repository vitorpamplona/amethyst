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
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * Why a relay gave us nothing, in its own words: a CLOSED reason (relay.zapstore.dev
 * answers a large `limit` with `filters are too vague`), an `auth-required` refusal,
 * the connection error, or our own refusal to dial it. Without it an empty result looks
 * like an empty relay.
 */
internal class RelayError(
    val reason: String,
    val message: String,
) {
    fun toMap() = mapOf("reason" to reason, "message" to message)

    /** "closed the request: filters are too vague", for the stderr warning. */
    fun describe(): String {
        val what =
            when (reason) {
                CLOSED -> "closed the request"
                AUTH_REQUIRED -> "requires authentication"
                TIMEOUT -> "stopped answering"
                BLOCKED -> "was not asked"
                NO_ANSWER -> "gave no answer"
                else -> "could not be reached"
            }
        return if (message.isEmpty()) what else "$what: $message"
    }

    companion object {
        const val CLOSED = "closed"
        const val AUTH_REQUIRED = "auth_required"
        const val UNREACHABLE = "unreachable"
        const val TIMEOUT = "timeout"

        /** Never dialed: in the account's blocked list, or outside what `AMY_LOCAL_ONLY` allows. */
        const val BLOCKED = "blocked"

        /** The query has no way to say why: refused, unreachable or silent. */
        const val NO_ANSWER = "no_answer"

        /** A `closed: …` / `cannot: …` / `auth-refused: …` ending as a [RelayError]; null when the relay answered. */
        fun ofDoneReason(doneReason: String): RelayError? {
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
        fun ofWalk(result: PagedFetchResult): RelayError? =
            when (result.end) {
                PagedFetchResult.End.CLOSED -> RelayError(CLOSED, result.message.orEmpty())
                PagedFetchResult.End.AUTH_REQUIRED -> RelayError(AUTH_REQUIRED, result.message.orEmpty())
                PagedFetchResult.End.CANNOT_CONNECT -> RelayError(UNREACHABLE, result.message.orEmpty())
                PagedFetchResult.End.IDLE -> RelayError(TIMEOUT, "no answer within --timeout")
                else -> null
            }

        /**
         * Each relay of a single-`REQ` drain that refused it or never finished it. A relay still
         * without EOSE when the idle window ran out ([FetchAllResult.stalled]) is a `timeout`: it
         * came back as an empty success before, indistinguishable from a relay that holds nothing.
         */
        fun ofDrain(result: FetchAllResult): Map<NormalizedRelayUrl, RelayError> =
            buildMap {
                result.doneReasons.forEach { (relay, reason) -> ofDoneReason(reason)?.let { put(relay, it) } }
                result.stalled.forEach { relay -> put(relay, RelayError(TIMEOUT, "no EOSE within --timeout")) }
            }

        fun toMap(errors: Map<NormalizedRelayUrl, RelayError>): Map<String, Map<String, Any?>> = errors.entries.sortedBy { it.key.url }.associate { it.key.url to it.value.toMap() }

        /** `no_relay_served` (exit 1): nobody we asked, or were told to ask, answered. */
        fun noneServed(errors: Map<NormalizedRelayUrl, RelayError>): Int {
            val detail = errors.entries.sortedBy { it.key.url }.joinToString("; ") { (relay, error) -> "${relay.url}: ${error.message.ifEmpty { error.reason }}" }
            return Output.error("no_relay_served", detail, mapOf("relay_errors" to toMap(errors)))
        }

        /** One warning per refusing relay on stderr. */
        fun warn(errors: Map<NormalizedRelayUrl, RelayError>) = errors.entries.sortedBy { it.key.url }.forEach { (relay, error) -> System.err.println("warning: ${relay.url} ${error.describe()}") }
    }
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
        ): QueryTargets {
            val named = RawEventSupport.relayFlag(args)
            if (named.isEmpty()) return QueryTargets(ctx.dialable(default()), emptyMap())
            val relays = ctx.dialable(named)
            val blocked = ctx.blockedRelays()
            val refused =
                (named - relays).associateWith { relay ->
                    RelayError(RelayError.BLOCKED, if (relay in blocked) "in your blocked relay list (kind 10006)" else "${LocalOnly.ENV}: not on this machine or its private network")
                }
            return QueryTargets(relays, refused)
        }
    }
}
