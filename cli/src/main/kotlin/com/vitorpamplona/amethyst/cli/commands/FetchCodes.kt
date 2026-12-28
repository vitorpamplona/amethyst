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
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.PreAuth
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.CodeQuery
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.FilterInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * `amy fetch CODE…`: what each code names, asked for where the app would look for it (the relays in
 * the code and its author's NIP-65 write relays) and on the relays [named] by the user.
 */
internal class FetchCodes(
    private val input: FilterInput = FilterInput(),
    private val named: Set<NormalizedRelayUrl> = emptySet(),
    /** The `--limit` given: null for the default, 0 for none. */
    private val limit: Int? = null,
    private val timeoutMs: Long,
    private val refresh: Boolean = false,
    private val preAuth: Boolean = false,
) {
    suspend fun run(
        dataDir: DataDir,
        codes: List<String>,
    ): Int =
        Context.openOrAnonymous(dataDir).use { ctx ->
            val flags = RawEventSupport.buildFilter(ctx, input).copy(limit = if (limit == 0) null else limit ?: FetchCommand.DEFAULT_LIMIT)
            ctx.prepare()
            val access = NoteSupport.access(ctx)
            val refused = if (named.isEmpty()) emptyMap() else QueryTargets.of(ctx, named).refused
            forEachInput(InputReader.lines(codes, "code")) { code ->
                val found = find(ctx, access, flags, code)
                emitWithRelayErrors(
                    mapOf(
                        "code" to code,
                        "resolved_author" to found.author,
                        "queried_relays" to found.asked.map { it.url },
                        "count" to found.events.size,
                    ) + found.login,
                    found.outcomes.asked + refused.keys,
                    found.outcomes.errors + refused,
                    found.incomplete,
                    events = found.events,
                )
            }
        }

    /** What the relays of one code had for it. */
    class Found(
        val author: HexKey?,
        val asked: Set<NormalizedRelayUrl>,
        val outcomes: RelayOutcomes,
        val incomplete: Map<NormalizedRelayUrl, Int>,
        val events: List<Event>,
        val login: Map<String, Any?>,
    )

    /** Asks for [code], a code or a person's name, narrowed by [flags]. */
    suspend fun find(
        ctx: Context,
        access: OneShotRelayAccess,
        flags: Filter,
        code: String,
    ): Found {
        val query = queryOf(ctx, code).narrowedBy(flags)
        val outbox = query.author?.let { EventLocator.authorOutbox(access, it, timeoutMs, refresh) }
        var relays = (named + query.hints + outbox?.relays.orEmpty()).ifEmpty { ctx.bootstrapRelays() }

        val login = PreAuth.run(ctx, preAuth, relays, timeoutMs)
        val outcomes = RelayOutcomes()
        var incomplete = emptyMap<NormalizedRelayUrl, Int>()

        suspend fun ask(from: Set<NormalizedRelayUrl>): List<Pair<NormalizedRelayUrl, Event>> {
            if (from.isEmpty()) return emptyList()
            relays = relays + from
            val result = ctx.drainResult(from.associateWith { listOf(query.filter) }, timeoutMs)
            outcomes.record(from, result)
            incomplete = incompleteOf(result, query.filter)
            return result.events
        }

        var received = ask(relays)
        if (received.isEmpty() && query.author != null && outbox?.checkedNow == false) {
            // The author may have moved since their relay list was stored: ask where they write now.
            received = ask(EventLocator.movedTo(access, query.author!!, relays, timeoutMs))
        }
        // The relays a code names may be gone. Whoever named relays of their own asked about those.
        if (received.isEmpty() && named.isEmpty()) received = ask(ctx.bootstrapRelays() - relays)

        val events =
            received
                .asSequence()
                .map { it.second }
                .distinctBy { it.id }
                .sortedByDescending { it.createdAt }
                .take(query.filter.limit ?: Int.MAX_VALUE)
                .toList()
        return Found(query.author, relays, outcomes, incomplete, events, login)
    }

    /** 64 hex is an event here, as everywhere a note is named; anything that is no event is a person. */
    private suspend fun queryOf(
        ctx: Context,
        code: String,
    ): CodeQuery {
        val bare = bare(code)
        if (!namesEvent(code)) return CodeQuery(ctx.requireUser(code))
        require(EVENT_ID.matches(bare) || UserInput.codeOrNull(bare) != null) { "could not decode: ${UserInput.shown(code)}" }
        return CodeQuery(EventRef.parse(bare))
    }

    companion object {
        private val EVENT_ID = Regex("^[0-9a-fA-F]{64}$")
        private val EVENT_CODES = listOf("note1", "nevent1", "naddr1")
        private val PERSON_CODES = listOf("npub1", "nprofile1")

        private fun bare(word: String): String = (if (word.startsWith("nostr:", ignoreCase = true)) word.substring(6) else word).removePrefix("@")

        /** Whether [code] is meant as an event, and not as a person. */
        fun namesEvent(code: String): Boolean = bare(code).let { bare -> EVENT_ID.matches(bare) || EVENT_CODES.any { bare.startsWith(it, ignoreCase = true) } }

        /** Whether a plain argument of `fetch` is something to look up, as opposed to a relay to ask. */
        fun looksLikeCode(word: String): Boolean {
            val bare = bare(word)
            return word == "-" || EVENT_ID.matches(bare) || (EVENT_CODES + PERSON_CODES).any { bare.startsWith(it, ignoreCase = true) } ||
                ("://" !in word && '@' in word && '.' in word)
        }
    }
}
