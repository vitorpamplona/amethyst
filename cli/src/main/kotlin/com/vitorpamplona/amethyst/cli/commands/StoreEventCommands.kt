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
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.NdjsonImportExport
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * `amy store <query|import|export|delete|missing-outbox>` — the events of the local store, with
 * no relay involved. The filter grammar is [QueryFlags], the one `fetch` uses; names resolve
 * through the account's aliases only, never over the network. Reading and writing the lines is
 * quartz's [NdjsonImportExport].
 */
object StoreEventCommands {
    private const val DEFAULT_LIMIT = 100

    suspend fun query(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("count"))
        val query = QueryFlags.parse(args)
        val countOnly = args.bool("count")
        val idsOnly = args.bool("ids")
        args.done(0)
        require(!countOnly || !idsOnly) { "--count and --ids are two different answers: pass one" }
        val filters = filters(dataDir, query)

        return StoreCommands.withStore(dataDir) { store ->
            if (countOnly) {
                Output.emit(mapOf("count" to store.count(filters)))
                return@withStore 0
            }
            val limited = filters.map { it.copy(limit = if (query.limit == 0) null else (it.limit ?: DEFAULT_LIMIT)) }
            val found = store.query<Event>(limited).distinctBy { it.id }.sortedByDescending { it.createdAt }
            val events = if (query.limit == null || query.limit == 0) found else found.take(query.limit)
            Output.emit(
                if (idsOnly) {
                    mapOf("count" to events.size, "ids" to events.map { it.id })
                } else {
                    mapOf("count" to events.size, "events" to events.map { CliJson.parse(it.toJson()) })
                },
            )
            0
        }
    }

    suspend fun import(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val path = args.positional(0, "file (or - for stdin)")
        val verify = !args.bool("no-verify")
        args.done(1)
        val input =
            try {
                open(path)
            } catch (e: IOException) {
                return Output.error("bad_args", "cannot read $path: ${e.message}")
            }
        return StoreCommands.withStore(dataDir) { store ->
            val stats =
                try {
                    input.bufferedReader().use { NdjsonImportExport.import(store, it.lineSequence(), verify) }
                } catch (e: IOException) {
                    return@withStore Output.error("runtime", "reading $path failed: ${e.message}")
                }
            Output.emit(
                mapOf(
                    "read" to stats.read,
                    "imported" to stats.imported,
                    // Overwhelmingly events the store already holds; also expired or deleted ones.
                    "rejected" to stats.rejected,
                    "failed" to stats.failed,
                    "bad_signature" to stats.invalid,
                    "malformed" to stats.malformed,
                ),
            )
            // A run that kept nothing because nothing in the file was an event is a failed run.
            if (stats.failed > 0 || (stats.read > 0 && stats.malformed + stats.invalid == stats.read)) 1 else 0
        }
    }

    suspend fun export(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val query = QueryFlags.parse(args)
        val out = args.flag("out")
        args.done(0)
        require("out" !in args.booleans) { "--out needs a value" }
        val filters = filters(dataDir, query).map { if (query.limit == 0) it.copy(limit = null) else it }

        return StoreCommands.withStore(dataDir) { store ->
            var count = 0L
            val line = StringBuilder()
            val file = out?.let { File(it) }
            try {
                val raw = (file?.outputStream() ?: FileOutputStream(FileDescriptor.out)).buffered(1 shl 16)
                (if (file?.name?.endsWith(".gz") == true) GZIPOutputStream(raw, 1 shl 16) else raw).bufferedWriter().use { writer ->
                    store.rawQuery(filters) { event ->
                        line.clear()
                        event.appendJsonObjectTo(line)
                        writer.append(line).append('\n')
                        count++
                    }
                }
            } catch (e: IOException) {
                return@withStore Output.error("runtime", "writing ${file?.path ?: "stdout"} failed: ${e.message}", mapOf("out" to file?.path, "count" to count))
            }
            if (file == null) {
                // stdout is the file: a summary there would be one more line of it.
                System.err.println("exported $count events")
                return@withStore 0
            }
            Output.emit(mapOf("count" to count, "out" to file.path))
            0
        }
    }

    suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val query = QueryFlags.parse(args)
        val everything = args.bool("all")
        val confirmed = args.bool("yes")
        args.done(0)
        val filters = filters(dataDir, query)
        require(query.limit == null && filters.none { it.limit != null }) { "a deletion takes no limit: narrow it with --since, --until or --id" }
        val unbounded = filters.any { it.isEmpty() }
        require(!unbounded || everything) { "no filter matches every stored event; pass --all to mean that" }
        require(unbounded || !everything) { "--all and a filter contradict each other: pass one" }

        return StoreCommands.withStore(dataDir) { store ->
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

    suspend fun missingOutbox(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).done(0)
        return StoreCommands.withStore(dataDir) { store ->
            val authors = store.authorsMissingOutbox().sorted()
            Output.emit(mapOf("count" to authors.size, "authors" to authors))
            0
        }
    }

    private suspend fun filters(
        dataDir: DataDir,
        query: QueryFlags,
    ): List<Filter> {
        val aliases = if (dataDir.hasAccount) Aliases.load(dataDir) else emptyMap()
        return query.localFilters { aliases[it] }
    }

    private fun Args.done(positionals: Int) {
        rejectUnknown()
        rejectRepeated()
        rejectExtraPositionals(positionals)
    }

    private fun open(path: String): InputStream {
        if (path == "-") return System.`in`
        val raw = FileInputStream(path).buffered(1 shl 16)
        return if (path.endsWith(".gz")) GZIPInputStream(raw, 1 shl 16) else raw
    }
}
