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
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Inputs
import com.vitorpamplona.amethyst.cli.KindInput
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.FilterInput
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The filters a query verb runs: the one its flags describe, or JSON filters, each merged with those
 * flags. The JSON comes from `--filter` (a value, or `-` for stdin), and from stdin by itself when no
 * flag says what to look for: then `echo '{"kinds":[1]}' | amy fetch wss://relay` asks for kind 1
 * instead of for everything. Beside a filter flag stdin needs the `--filter -`.
 *
 * Nothing on stdin means the flags alone, as for a script run from cron. A filter that can't be read
 * as it is written is an error, never a weaker query.
 */
class FilterInputs private constructor(
    private val typed: FilterInput,
    private val json: Inputs?,
    /** Stdin is read because there was nothing else, not because `--filter -` asked for it. */
    private val implicit: Boolean,
    val readsStdin: Boolean,
) {
    /**
     * Runs [action] for each filter in turn, by the batch rule of [forEachInput]. [user] looks up a person
     * the flags give by name, once for all the filters.
     */
    suspend fun forEach(
        user: suspend (String) -> HexKey,
        action: suspend (Filter) -> Int,
    ): Int {
        val flags = typed.toFilter(user)
        if (json == null) return action(flags)
        if (!implicit) return forEachInput(json) { action(merge(parse(it), flags)) }
        return coroutineScope {
            val waiting =
                launch {
                    delay(NOTICE_MS)
                    if (!Output.quiet) System.err.println("reading filters from stdin, as no flag says what to look for; for every event, close it (</dev/null) or pass --filter '{}'")
                }
            val code =
                forEachInput(json, whenEmpty = {
                    waiting.cancel()
                    action(flags)
                }) {
                    waiting.cancel()
                    action(merge(parse(it), flags))
                }
            waiting.cancel()
            code
        }
    }

    /** Runs [action] once with every filter, for a verb that puts them in one request. A bad one fails the run: fewer filters are another question. */
    suspend fun all(
        user: suspend (String) -> HexKey,
        action: suspend (List<Filter>) -> Int,
    ): Int {
        val filters = mutableListOf<Filter>()
        val code =
            forEach(user) {
                filters.add(it)
                0
            }
        return if (code == 0) action(filters) else code
    }

    companion object {
        private const val NOTICE_MS = 2_000L

        /** The flags that say what to look for. `--limit`, `--relay` and the output flags don't: beside those alone, stdin is read. */
        private val SELECTING = RawEventSupport.FILTER_FLAGS - "limit"

        /**
         * Reads `--filter` and decides about stdin; [flags] is what the filter flags of [args] say.
         * [stdin] false is for a verb that has its query already (a code to fetch). Call before
         * [Args.rejectUnknown].
         */
        fun of(
            args: Args,
            flags: FilterInput,
            stdin: Boolean = true,
            /** Filter JSON that stood elsewhere on the command line. */
            more: List<String> = emptyList(),
        ): FilterInputs {
            val given = more + args.flagAll("filter")
            if (given.isNotEmpty()) return FilterInputs(flags, InputReader.jsonValues(given, "filter JSON").elements(), implicit = false, readsStdin = "-" in given)
            val selecting = SELECTING.any(args::given)
            if (stdin && selecting) Stdin.warnUnread("add --filter - to use the filters there")
            return if (stdin && !selecting && !Stdin.isTerminal()) {
                FilterInputs(flags, InputReader.jsonValues(emptyList(), "filter JSON").elements(), implicit = true, readsStdin = true)
            } else {
                FilterInputs(flags, json = null, implicit = false, readsStdin = false)
            }
        }

        /** [flags] on top of [filter], as nak merges them: lists are appended, single values replaced. */
        fun merge(
            filter: Filter,
            flags: Filter,
        ): Filter =
            Filter(
                ids = join(filter.ids, flags.ids),
                authors = join(filter.authors, flags.authors),
                kinds = join(filter.kinds, flags.kinds),
                tags = joinTags(filter.tags, flags.tags),
                tagsAll = joinTags(filter.tagsAll, flags.tagsAll),
                since = flags.since ?: filter.since,
                until = flags.until ?: filter.until,
                limit = flags.limit ?: filter.limit,
                search = flags.search ?: filter.search,
            )

        private fun <T> join(
            one: List<T>?,
            other: List<T>?,
        ): List<T>? = if (one == null || other == null) one ?: other else (one + other).distinct()

        private fun joinTags(
            one: Map<String, List<String>>?,
            other: Map<String, List<String>>?,
        ): Map<String, List<String>>? = if (one == null || other == null) one ?: other else (one.keys + other.keys).associateWith { join(one[it], other[it])!! }

        /**
         * One NIP-01 filter. Quartz reads filters as a relay must, skipping what it does not know, so a
         * `"kind"` for `"kinds"` would leave an empty filter that asks for everything: here each key and
         * its type is checked first.
         */
        fun parse(json: String): Filter {
            val fields = CliJson.parseOrNull(json) as? JsonObject ?: throw BadArgs("a filter is a JSON object, such as {\"kinds\":[1]}")
            for ((name, value) in fields) {
                val expected =
                    when {
                        name == "ids" || name == "authors" -> "a list of 64-char lowercase hex".takeUnless { value.isListOf { it.isString && HEX.matches(it.content) } }
                        name == "kinds" -> "a list of event kinds (0-65535)".takeUnless { value.isListOf { !it.isString && KindInput.numberOrNull(it.content) != null } }
                        name.length == 2 && (name[0] == '#' || name[0] == '&') && name[1].isLetter() -> "a list of strings".takeUnless { value.isListOf { it.isString } }
                        name == "since" || name == "until" -> "unix seconds".takeUnless { value is JsonNull || value.isCount(Long.MAX_VALUE) }
                        name == "limit" -> "a number".takeUnless { value is JsonNull || value.isCount(Int.MAX_VALUE.toLong()) }
                        name == "search" -> "a text".takeUnless { value is JsonNull || (value as? JsonPrimitive)?.isString == true }
                        else -> throw BadArgs("a filter has no \"$name\" (ids, authors, kinds, #<letter>, since, until, limit, search)", didYouMean = SINGULAR[name])
                    }
                if (expected != null) throw BadArgs("the filter's \"$name\" must be $expected")
            }
            return OptimizedJsonMapper.fromJsonTo<Filter>(json)
        }

        private fun JsonElement.isListOf(test: (JsonPrimitive) -> Boolean): Boolean = this is JsonArray && all { it is JsonPrimitive && it !is JsonNull && test(it) }

        private fun JsonElement.isCount(max: Long): Boolean = this is JsonPrimitive && !isString && (longOrNull ?: -1) in 0..max

        private val HEX = Regex("^[0-9a-f]{64}$")
        private val SINGULAR = mapOf("id" to "ids", "author" to "authors", "pubkey" to "authors", "kind" to "kinds")
    }
}
