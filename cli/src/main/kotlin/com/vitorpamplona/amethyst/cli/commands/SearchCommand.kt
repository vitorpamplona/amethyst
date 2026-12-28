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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.search.QueryParser

/**
 * `amy search <user|note> <query>` — NIP-50 full-text search across the
 * caller's configured search relays (kind:10007) or, when none is set,
 * Amethyst's curated default search-relay list.
 *
 *   * `search user <query>` finds people: a key or `name@domain` gives that
 *     person, anything else the kind:0 events that match it, best match first
 *     ([SearchRanking.profiles]).
 *   * `search note <query>` runs the app's search: the query is parsed the
 *     way the search screen parses it (`from:`, `to:`, `#tag`, `kind:`,
 *     `since:`… become filter fields, the rest is the NIP-50 text), over
 *     every kind the app renders unless the query or `--kind` names a
 *     window (`--kinds` is kept as a silent alias). Built by
 *     [SearchActions.searchNotesFilters], the search screen's builder, and
 *     ranked by [SearchRanking.notes] after the app's client-side pass
 *     ([SearchActions.keep]: negated terms, `kind:reply`, `kind:media`).
 *
 * The hits are ranked as a whole and only then cut to `--limit`.
 */
object SearchCommand {
    val USAGE: String =
        """
        |Search (NIP-50):
        |  search user QUERY [--limit N]              search kind:0 profiles (default limit 50), the
        |                    [--timeout SECS]          closest names first. An npub, nprofile, hex key
        |                    [--relay URL[,URL…]]      or name@domain gives that person.
        |                    [--sort newest]
        |  search note QUERY [--limit N]              search event content, best match first
        |                    [--kind K[,K…]]           (the app's query syntax: from:, #tag,
        |                    [--timeout SECS]           kind:, since:…; default every kind the
        |                    [--relay URL[,URL…]]       app renders; --kinds is an alias)
        |                    [--sort newest]
        |
        |  Asks --relay, else your kind:10007 search-relay list, else Amethyst's defaults. A note
        |  query with from: asks the write relays of those authors that support search, and the
        |  others too unless every author has one. --sort newest orders by date instead of
        |  --sort relevance. Relays that failed are in relay_errors; when none answered it
        |  fails with no_relay_served.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "search",
            tail,
            "search <user|note> <query> [--limit N] [--timeout SECS]",
            help = USAGE,
            routes =
                mapOf(
                    "user" to { rest -> searchUsers(dataDir, rest) },
                    "note" to { rest -> searchNotes(dataDir, rest) },
                ),
        )

    /** The flags both searches take. */
    private class Options(
        args: Args,
    ) {
        val limit = args.intFlag("limit", 50, min = 0)
        val timeoutMs = args.timeoutMs(8)
        val relays = RawEventSupport.relayFlag(args)
        val newestFirst =
            when (val sort = args.flag("sort")) {
                null, "relevance" -> false
                "newest" -> true
                else -> throw BadArgs("--sort expects relevance or newest, got '$sort'")
            }
    }

    private suspend fun searchUsers(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(1, "search user <query> [--limit N] [--timeout SECS]")
        val query = given[0]
        val options = Options(args)
        args.rejectUnknown()
        if (query.isBlank()) return Output.error("bad_args", "query must not be blank")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val found = SearchLoader(ctx).users(query, options.relays, options.limit, options.timeoutMs, options.newestFirst)
            return emit(
                query,
                found,
                found.events.map { ev ->
                    mapOf(
                        "event_id" to ev.id,
                        "pubkey" to ev.pubKey,
                        "created_at" to ev.createdAt,
                        "metadata" to (CliJson.parseOrNull(ev.content) ?: emptyMap<String, Any?>()),
                    )
                },
            )
        }
    }

    private suspend fun searchNotes(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(1, "search note <query> [--limit N] [--timeout SECS] [--kind K[,K…]]")
        val query = given[0]
        val options = Options(args)
        // `--kinds` is an older spelling of `--kind`.
        val kindList = (args.kindListFlag("kind") + args.kindListFlag("kinds")).distinct().ifEmpty { null }
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val found =
                SearchLoader(ctx).notes(QueryParser.parse(query), kindList, options.relays, options.limit, options.timeoutMs, options.newestFirst)
                    ?: return Output.error("bad_args", "query must not be blank or name nothing a relay can search")
            return emit(
                query,
                found,
                found.events.map { ev ->
                    mapOf(
                        "event_id" to ev.id,
                        "author" to ev.pubKey,
                        "kind" to ev.kind,
                        "created_at" to ev.createdAt,
                        "content" to ev.content,
                    )
                },
            )
        }
    }

    private fun emit(
        query: String,
        found: SearchLoader.Found,
        results: List<Map<String, Any?>>,
    ): Int =
        emitWithRelayErrors(
            mapOf(
                "query" to query,
                "queried_relays" to found.asked.map { it.url },
                "match_count" to results.size,
                "results" to results,
            ),
            found.outcomes.asked,
            found.outcomes.errors,
            served = results.isNotEmpty(),
        )
}
