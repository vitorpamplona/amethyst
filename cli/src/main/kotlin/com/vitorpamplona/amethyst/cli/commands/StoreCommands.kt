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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.EventsFile
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.StoreBackend
import com.vitorpamplona.amethyst.cli.StoreFactory
import com.vitorpamplona.amethyst.cli.StoreStats
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.fs.FsEventStore
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * `amy store <stat|sweep-expired|scrub|compact|reindex-fts|import|export>` — direct introspection
 * and maintenance of the shared event store under `<data-dir>/shared/`.
 *
 * The store backend is selected by `AMY_STORE` (SQLite by default, or the
 * FS tree with `AMY_STORE=fs` — see [StoreFactory]); each verb adapts to
 * whichever is active:
 *
 * - `stat`           total event count, disk bytes, backend, plus (FS only)
 *                    the per-kind histogram and mtime range — pure read,
 *                    no relay traffic.
 * - `sweep-expired`  delete events whose NIP-40 `expiration` tag has
 *                    passed (per the store's own sweep logic). Run
 *                    from cron / scheduler / `amy` periodically.
 * - `scrub`          FS: rebuild every `idx/` entry from the canonical
 *                    events, recovering from partial-write crashes or
 *                    external edits. SQLite: a no-op (indexes are updated
 *                    transactionally and can't drift).
 * - `compact`        FS: drop dangling `idx/` entries whose canonical is
 *                    gone. SQLite: `VACUUM` the database to reclaim space.
 * - `reindex-fts`    wipe and rebuild only the NIP-50 full-text search
 *                    index from the stored events. Run after a quartz
 *                    upgrade that changes which kinds are searchable.
 * - `import`/`export` events as NDJSON, through a file or a pipe ([EventsFile]).
 */
object StoreCommands {
    val USAGE: String =
        """
        |Local event store (shared, under `<data-dir>/shared/`; backend via AMY_STORE):
        |  store stat                                 event count + disk usage (kind histogram/mtime on fs)
        |  store sweep-expired                        delete events past their NIP-40 expiration
        |  store scrub                                fs: rebuild idx/ from canonical events; sqlite: no-op
        |  store compact                              fs: drop dangling idx entries; sqlite: VACUUM
        |  store reindex-fts                          rebuild the NIP-50 search index (after a searchable-kinds change)
        |  store import FILE|-                        add the events of an NDJSON file (.gz too) or stdin; bad signatures are left out
        |  store export FILE|-                        write every event as NDJSON to a file or stdout, newest first
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        if (dataDir.storeInMemory && tail.firstOrNull() != "--help") {
            return Output.error("no_store", "this run keeps its events in memory (${StoreFactory.ENV}=memory, or a folder amy can't write to): nothing is saved, so there is nothing to maintain")
        }
        return route(
            "store",
            tail,
            "store <stat|sweep-expired|scrub|compact|reindex-fts|import|export>",
            help = USAGE,
            routes =
                mapOf(
                    "stat" to noArgs(USAGE) { stat(dataDir) },
                    "sweep-expired" to noArgs(USAGE) { sweepExpired(dataDir) },
                    "scrub" to noArgs(USAGE) { scrub(dataDir) },
                    "compact" to noArgs(USAGE) { compact(dataDir) },
                    "reindex-fts" to noArgs(USAGE) { reindexFts(dataDir) },
                    "import" to { rest -> import(dataDir, rest) },
                    "export" to { rest -> export(dataDir, rest) },
                ),
        )
    }

    private suspend fun stat(dataDir: DataDir): Int =
        when (StoreFactory.backend(dataDir.eventsDbFile)) {
            StoreBackend.SQLITE -> sqliteStat(dataDir)
            StoreBackend.FS -> fsStat(dataDir)
            StoreBackend.MEMORY -> error("answered by dispatch")
        }

    /**
     * SQLite `stat`: total count via `COUNT(*)`, the per-kind histogram (one streamed pass over
     * the rows, kind only, nothing parsed), and on-disk bytes from the DB file plus its
     * `-wal`/`-shm` sidecars. The mtime range is an FS-store concept (file mtimes), so it is
     * omitted here.
     */
    private suspend fun sqliteStat(dataDir: DataDir): Int {
        val dbFile = dataDir.eventsDbFile
        if (!dbFile.exists()) {
            Output.emit(
                mapOf(
                    "backend" to "sqlite",
                    "events" to 0,
                    "by_kind" to emptyMap<String, Long>(),
                    "disk_bytes" to 0L,
                    "root" to dbFile.absolutePath,
                ),
            )
            return 0
        }
        val byKind = sortedMapOf<Int, Long>()
        val count =
            EventStore(dbName = dbFile.absolutePath, relay = null).use { store ->
                store.rawQuery(listOf(Filter())) { byKind[it.kind] = (byKind[it.kind] ?: 0L) + 1 }
                store.count(Filter())
            }
        val diskBytes =
            listOf("", "-wal", "-shm").sumOf { suffix ->
                val f = File(dbFile.absolutePath + suffix)
                if (f.isFile) f.length() else 0L
            }
        Output.emit(
            mapOf(
                "backend" to "sqlite",
                "events" to count,
                "by_kind" to byKind.mapKeys { it.key.toString() },
                "disk_bytes" to diskBytes,
                "root" to dbFile.absolutePath,
            ),
        )
        return 0
    }

    /**
     * FS `stat`: the full picture — event count, per-kind histogram, disk
     * bytes and the mtime range — all of which are filesystem-store concepts
     * read straight off the tree by [StoreStats]. A missing store walks to
     * all-zero rather than erroring.
     */
    private fun fsStat(dataDir: DataDir): Int {
        val stats = StoreStats.of(dataDir.eventsDir.toPath())
        Output.emit(
            mapOf(
                "events" to stats.events,
                "by_kind" to stats.byKind,
                "disk_bytes" to stats.diskBytes,
                "oldest_at" to stats.oldestAt,
                "newest_at" to stats.newestAt,
                "root" to stats.root.toString(),
            ),
        )
        return 0
    }

    private suspend fun sweepExpired(dataDir: DataDir): Int =
        withStore(dataDir) { store ->
            if (store is FsEventStore) {
                // The FS store exposes its expiration index as a directory,
                // so we can report exactly how many entries the sweep cleared.
                val expiresAtDir = dataDir.eventsDir.toPath().resolve("idx/expires_at")
                val before = countEntries(expiresAtDir)
                store.deleteExpiredEvents()
                val after = countEntries(expiresAtDir)
                Output.emit(
                    mapOf(
                        "swept" to (before - after).coerceAtLeast(0L),
                        "remaining" to after,
                    ),
                )
            } else {
                // Same keys as the FS store: what the sweep removed is what the count lost.
                val before = store.count(Filter()).toLong()
                store.deleteExpiredEvents()
                val after = store.count(Filter()).toLong()
                Output.emit(mapOf("ok" to true, "swept" to (before - after).coerceAtLeast(0L)))
            }
            0
        }

    private suspend fun scrub(dataDir: DataDir): Int =
        withStore(dataDir) { store ->
            when (store) {
                is FsEventStore -> {
                    store.scrub()
                    Output.emit(mapOf("ok" to true))
                }

                // SQLite indexes are written in the same transaction as the
                // event, so they can't drift the way the FS `idx/` tree can —
                // there is nothing to rebuild.
                else -> {
                    Output.emit(
                        mapOf(
                            "ok" to true,
                            "note" to "scrub is a no-op for the sqlite backend (indexes update transactionally)",
                        ),
                    )
                }
            }
            0
        }

    private suspend fun compact(dataDir: DataDir): Int =
        withStore(dataDir) { store ->
            when (store) {
                // FS: drop dangling idx/ postings. SQLite: VACUUM to rebuild
                // the file and hand freed pages back to the OS.
                is FsEventStore -> store.compact()

                is EventStore -> store.store.vacuum()

                else -> Unit
            }
            Output.emit(mapOf("ok" to true))
            0
        }

    private suspend fun reindexFts(dataDir: DataDir): Int =
        withStore(dataDir) { store ->
            val fsBacked = store is FsEventStore
            val ftsDir = dataDir.eventsDir.toPath().resolve("idx/fts")
            val before = if (fsBacked) countEntries(ftsDir) else 0L
            // Drive the resumable, batched path to completion so a huge
            // store is processed without holding the writer lock for the
            // whole pass. A real long-running caller would persist the
            // cursor between calls; here we just loop until done.
            var cursor: String? = null
            var processed = 0L
            var batches = 0
            do {
                val progress = store.reindexFullTextSearch(cursor, IEventStore.DEFAULT_FTS_REINDEX_BATCH)
                cursor = progress.cursor
                processed += progress.processedThisBatch
                batches++
            } while (!progress.done)
            val out =
                linkedMapOf<String, Any?>(
                    "ok" to true,
                    "processed" to processed,
                    "batches" to batches,
                )
            if (fsBacked) {
                // Token-file counts are an FS-store notion (idx/fts is a
                // directory); the SQLite FTS index doesn't expose one.
                out["tokens_before"] = before
                out["tokens_after"] = countEntries(ftsDir)
            }
            Output.emit(out)
            0
        }

    private suspend fun import(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val source = args.positional(0, "file (- for stdin)")
        args.rejectUnknown()
        return EventsFile.open(source).use { events ->
            withStore(dataDir) { store ->
                val stats = events.importInto(store, verify = true)
                Output.emit(EventsFile.asResult(stats))
                if (stats.failed > 0) 1 else 0
            }
        }
    }

    private suspend fun export(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positional(0, "file (- for stdout)")
        args.rejectUnknown()
        return withStore(dataDir) { store ->
            if (target == "-") {
                // Stdout holds the events and nothing else.
                val count = EventsFile.exportToStdout(store)
                System.err.println(if (Output.mode == Output.Mode.TEXT) "[store] exported $count events" else CliJson.encode(mapOf("exported" to count)))
            } else {
                Output.emit(mapOf("exported" to EventsFile.export(store, File(target)), "file" to File(target).absolutePath))
            }
            0
        }
    }

    /**
     * Maintenance verbs only need the store — not identity, not relays,
     * not the signer. Skip [Context.open] (which throws if no identity has
     * been bootstrapped) and open the configured backend directly via
     * [StoreFactory], so `amy store` acts on whichever store the rest of
     * the CLI is using.
     */
    private suspend fun withStore(
        dataDir: DataDir,
        body: suspend (IEventStore) -> Int,
    ): Int {
        val store = StoreFactory.open(dataDir)
        try {
            return body(store)
        } finally {
            store.close()
        }
    }

    private fun countEntries(dir: Path): Long {
        if (!Files.isDirectory(dir)) return 0L
        return Files.list(dir).use { it.count() }
    }
}
