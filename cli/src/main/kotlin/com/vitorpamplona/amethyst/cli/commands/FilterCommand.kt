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

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Inputs
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CountCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.serialization.json.JsonObject

/**
 * `amy filter`: works on filters and events alone, with no relay and no account. Only a person given
 * by name (`name@domain`, a bare domain, an alias) opens a [Context], to look them up.
 *
 *   amy filter [flags] [FILTER-JSON]             prints the NIP-01 filter `fetch` would send
 *   amy filter [flags] --as req|count            prints it as the websocket message
 *   amy filter EVENT|- [flags] [FILTER-JSON]     prints the events that match, and drops the rest
 *
 * The last is nak's `filter`: a stage in a pipe. It needs the event or the `-`: piped data alone doesn't
 * turn the first form into it, or `F=$(amy filter --kind 1)` in a loop would eat the loop's input.
 */
object FilterCommand {
    val USAGE: String =
        """
        |amy filter — build a NIP-01 filter, or match events against one (local, no query sent)
        |
        |  filter [--kind K[,K]] [--author U[,U]]      prints the filter JSON. Same flag grammar as
        |         [--id ID[,ID]] [--tag e=ID,p=PK,…]    fetch/subscribe; --author/--id accept npub/
        |         [--since TS] [--until TS]             nevent/note/naddr or hex; local, but for one
        |                                               lookup when a person is given by name.
        |         [--limit N] [--search TEXT]
        |         [FILTER-JSON] [--filter JSON|-]       a filter to add the flags to: lists are
        |                                                joined, single values replaced
        |         [--as req|count] [--sub-id ID]        prints ["REQ",id,{…}] or ["COUNT",id,{…}],
        |                                                one message with every --filter in it
        |  filter EVENT|- [flags] [FILTER-JSON]        prints the events that match, one per line as
        |                                                they came: `cat a.jsonl | amy filter - -k 1`.
        |                                                With several --filter any may match. Fields an
        |                                                event lacks come from an EVENT given next to
        |                                                the `-`, else count as 0 or empty. --limit
        |                                                stops after N; --search can't be checked.
        |
        |${RawEventSupport.VALUES_HELP}
        """.trimMargin()

    suspend fun run(
        dataDir: () -> DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = RawEventSupport.filterArgs(rest)
        val (inputs, others) = args.positional.partition(RawEventSupport::isJsonOrStdin)
        val (filterJson, events) = inputs.partition(::isFilter)
        val message = args.flag("as")
        val subId = args.flag("sub-id")
        val filters = FilterInputs.of(args, RawEventSupport.filterInput(args), stdin = false, more = filterJson)
        // Checked so a pasted `fetch` line works here, but a filter names no relay.
        RawEventSupport.targetRelays(args, others)
        args.rejectUnknown()
        if (message != null && message !in MESSAGES) throw BadArgs("--as expects req or count, got '$message'")
        if (subId != null && message == null) throw BadArgs("--sub-id goes with --as req or --as count")

        var opened: Context? = null
        val user: suspend (String) -> HexKey = { name -> (opened ?: Context.openOrAnonymous(dataDir()).also { opened = it }).requireUserHex(name) }
        try {
            return print(filters, events, message, subId, user)
        } finally {
            opened?.close()
        }
    }

    private suspend fun print(
        filters: FilterInputs,
        events: List<String>,
        message: String?,
        subId: String?,
        user: suspend (String) -> HexKey,
    ): Int {
        if (events.isEmpty()) {
            if (Output.mode == Output.Mode.JSONL) throw BadArgs("--jsonl prints events: give one, or `-` to read them from stdin")
            return if (message == null) {
                filters.forEach(user) {
                    Output.emit(CliJson.parse(it.toJson()))
                    0
                }
            } else {
                filters.all(user) {
                    val id = subId ?: newSubId()
                    Output.bare(OptimizedJsonMapper.toJson(if (message == "req") ReqCmd(id, it) else CountCmd(id, it)))
                    0
                }
            }
        }

        if (message != null) throw BadArgs("--as prints a filter as a message and has no use for an event")
        val piped = events.count { it == "-" }
        if (piped > 0 && filters.readsStdin) throw BadArgs("the events and the filters can't both come from stdin")
        // Next to a `-`, an event is not one to match but what the piped ones lack.
        val base = if (piped > 0) events.firstOrNull { it != "-" }?.let(Rumor::fromJson) else null
        val matched = if (piped > 0) listOf("-") else events
        return filters.all(user) { match(InputReader.jsonValues(matched, "event JSON"), base, it) }
    }

    private suspend fun match(
        events: Inputs,
        base: Rumor?,
        filters: List<Filter>,
    ): Int {
        if (filters.any { it.search != null }) throw BadArgs("a search is the relay's to rank and can't be matched here: leave --search out")
        // A cap only when every filter has one: the others want all of theirs.
        val limit = if (filters.all { (it.limit ?: 0) > 0 }) filters.maxOf { it.limit!! } else Int.MAX_VALUE
        var count = 0
        return forEachInput(events.until { count >= limit }) { json ->
            val event = complete(Rumor.fromJson(json), base)
            if (filters.any { it.match(event) }) {
                count++
                Output.bare(Output.oneLine(json))
            }
            0
        }
    }

    /** [partial] as an event a filter can be matched with; what neither it nor [base] says is 0 or empty, as in nak. */
    private fun complete(
        partial: Rumor,
        base: Rumor?,
    ): Event =
        EventFactory.create(
            id = partial.id ?: base?.id ?: "",
            pubKey = partial.pubKey ?: base?.pubKey ?: "",
            createdAt = partial.createdAt ?: base?.createdAt ?: 0,
            kind = partial.kind ?: base?.kind ?: 0,
            tags = partial.tags ?: base?.tags ?: emptyArray(),
            content = partial.content ?: base?.content ?: "",
            sig = "",
        )

    /** Tells a filter from an event by the fields only a filter has; `{}` is the empty filter. */
    private fun isFilter(word: String): Boolean {
        val fields = (CliJson.parseOrNull(word) as? JsonObject)?.keys ?: return false
        return fields.isEmpty() || fields.any { it in FILTER_ONLY || it.startsWith("#") || it.startsWith("&") }
    }

    private val MESSAGES = setOf("req", "count")
    private val FILTER_ONLY = setOf("ids", "authors", "kinds", "since", "until", "limit", "search")
}
