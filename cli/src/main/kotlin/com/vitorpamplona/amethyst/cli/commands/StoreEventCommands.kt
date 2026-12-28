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

import com.vitorpamplona.amethyst.cli.Aliases
import com.vitorpamplona.amethyst.cli.ArgNames
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.EventsFile
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import java.io.File

/**
 * `amy store <query|import|export|delete|missing-outbox>`: the events of the local store, with
 * no relay involved. The filter flags are the ones `fetch` takes ([FilterInputs]); names resolve
 * through the account's aliases only, never over the network. Reading and writing the lines is
 * [EventsFile]'s.
 */
object StoreEventCommands {
    private const val DEFAULT_LIMIT = 100

    suspend fun query(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = filterArgs(rest, "count")
        val query = filters(args)
        val limit = args.intFlagOrNull("limit", min = 0)
        val countOnly = args.bool("count")
        val idsOnly = args.bool("ids")
        args.rejectUnknown()
        if (countOnly && idsOnly) throw BadArgs("--count and --ids are two different answers: pass one")

        return query.all(aliases(dataDir)) { filters ->
            StoreCommands.withStore(dataDir) { store ->
                if (countOnly) {
                    Output.emit(mapOf("count" to store.count(filters)))
                    return@withStore 0
                }
                val limited = filters.map { it.copy(limit = if (limit == 0) null else (it.limit ?: DEFAULT_LIMIT)) }
                val found = store.query<Event>(limited).distinctBy { it.id }.sortedByDescending { it.createdAt }
                val events = if (limit == null || limit == 0) found else found.take(limit)
                if (idsOnly) {
                    Output.emit(mapOf("count" to events.size, "ids" to events.map { it.id }))
                } else {
                    Output.events(mapOf("count" to events.size), events)
                }
                0
            }
        }
    }

    suspend fun import(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val source = args.positional(0, "file (- for stdin)")
        val verify = !args.bool("no-verify")
        args.rejectUnknown()
        return EventsFile.open(source).use { events ->
            StoreCommands.withStore(dataDir) { store ->
                val stats = events.importInto(store, verify)
                Output.emit(EventsFile.asResult(stats))
                // A run that kept nothing because every signature was bad is a failed run.
                if (stats.failed > 0 || (stats.read > 0 && stats.invalid == stats.read)) 1 else 0
            }
        }
    }

    suspend fun export(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = filterArgs(rest)
        val query = filters(args)
        val limit = args.intFlagOrNull("limit", min = 0)
        val word = args.positionalOrNull(0)
        val out = args.flag("out")
        args.rejectUnknown()
        if (word != null && out != null) throw BadArgs("give the file once: as an argument or as --out")
        val target = word ?: out ?: "-"

        return query.all(aliases(dataDir)) { asked ->
            val filters = if (limit == 0) asked.map { it.copy(limit = null) } else asked
            StoreCommands.withStore(dataDir) { store ->
                if (target == "-") {
                    // Stdout holds the events and nothing else.
                    val count = EventsFile.exportToStdout(store, filters)
                    System.err.println(if (Output.mode == Output.Mode.TEXT) "[store] exported $count events" else CliJson.encode(mapOf("exported" to count)))
                } else {
                    Output.emit(mapOf("exported" to EventsFile.export(store, File(target), filters), "file" to File(target).absolutePath))
                }
                0
            }
        }
    }

    suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = filterArgs(rest)
        val query = filters(args)
        val everything = args.bool("all")
        val confirmed = args.bool("yes")
        args.rejectUnknown()

        return query.all(aliases(dataDir)) { filters ->
            if (filters.any { it.limit != null }) throw BadArgs("a deletion takes no limit: narrow it with --since, --until or --id")
            val unbounded = filters.any { it.isEmpty() }
            if (unbounded && !everything) throw BadArgs("no filter matches every stored event; pass --all to mean that")
            if (!unbounded && everything) throw BadArgs("--all and a filter contradict each other: pass one")

            StoreCommands.withStore(dataDir) { store ->
                val matching = store.count(filters)
                if (!confirmed) {
                    return@withStore Output.error("needs_confirmation", "this drops $matching stored event(s), your own unpublished ones included; pass --yes", mapOf("matching" to matching))
                }
                store.delete(filters)
                val left = store.count(filters)
                Output.emit(mapOf("deleted" to matching - left, "remaining" to left))
                if (left == 0) 0 else 1
            }
        }
    }

    suspend fun missingOutbox(dataDir: DataDir): Int =
        StoreCommands.withStore(dataDir) { store ->
            val authors = store.authorsMissingOutbox().sorted()
            Output.emit(mapOf("count" to authors.size, "authors" to authors))
            0
        }

    private fun filterArgs(
        rest: Array<String>,
        vararg switches: String,
    ) = Args(rest, booleanFlags = switches.toSet(), aliases = ArgNames.FILTER_ALIASES)

    /** Stdin is read for `--filter -` alone: these verbs have an answer for no filter at all. */
    private fun filters(args: Args): FilterInputs = FilterInputs.of(args, RawEventSupport.filterInput(args), stdin = false)

    /** Turns a name into a key with the account's aliases. */
    private fun aliases(dataDir: DataDir): suspend (String) -> HexKey {
        val known = if (dataDir.hasAccount) Aliases.load(dataDir) else emptyMap()
        return { name ->
            known[name]?.let { UserInput.keyOrNull(it)?.pubKey }
                ?: throw BadArgs("'$name' is not an npub, nprofile or 64-hex key, nor one of your aliases (this verb is local: it can't look a name up)")
        }
    }
}
