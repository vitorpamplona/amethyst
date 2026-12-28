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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.nip01Core.kite.KiteWriter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.fs.FsEventStore
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import java.io.File
import kotlin.io.path.Path

/** On-disk backend for the shared event store. */
enum class StoreBackend {
    /**
     * Single SQLite database file at [DataDir.eventsDbFile]. Postings live
     * in shared B-tree pages, so an event's kind/author/tag indexes cost a
     * handful of rows — not one 4 KB-block file each, the way the FS store
     * lays them out. For crawl-scale corpora (hundreds of thousands of
     * follow lists) this is several times smaller on disk and the default.
     */
    SQLITE,

    /**
     * Filesystem tree at [DataDir.eventsDir] — one pretty-printed JSON file
     * per event plus one file per index posting. Human-inspectable with
     * `cat`/`jq`/`git diff`, but every posting rounds up to a filesystem
     * block, so a large corpus balloons. Opt in with `AMY_STORE=fs`.
     */
    FS,

    /** An in-memory SQLite database that ends with the run: nothing is read from disk or left on it. `AMY_STORE=memory`. */
    MEMORY,
}

/**
 * Chooses and opens the event-store backend for `amy`. The backend is
 * selected by the `AMY_STORE` environment variable and defaults to
 * [StoreBackend.SQLITE]; set `AMY_STORE=fs` for the legacy filesystem
 * store, which is also the default where amy ships no SQLite library
 * (macOS on Intel). Both backends implement [IEventStore], so every command works
 * unchanged regardless of the choice — the only user-visible difference
 * is where bytes land ([DataDir.eventsDbFile] vs [DataDir.eventsDir]) and
 * how much disk they take.
 */
object StoreFactory {
    const val ENV = "AMY_STORE"

    /**
     * The backend for the store whose SQLite file is, or would be, [db]. An unknown value of [ENV] is an error:
     * the events would land where nobody asked for them.
     *
     * The file store stands in for SQLite only where amy ships no SQLite library for the platform. A
     * library that is there but fails to load (an unusable temp folder) stays an error, and so does an
     * `events.db` this machine can't read: an empty file store beside it would look like lost data.
     */
    fun backend(
        db: File,
        setting: String? = Env[ENV],
        hasSqlite: Boolean = NativeLibrary.SQLITE.isBundled(),
    ): StoreBackend {
        val asked = setting?.trim()?.lowercase()?.ifEmpty { null }
        if (asked in FS_SETTINGS) return StoreBackend.FS
        if (asked != null && asked != "sqlite" && asked != "memory") throw BadArgs("$ENV is sqlite, fs or memory, not '$asked'")
        if (hasSqlite) return if (asked == "memory") StoreBackend.MEMORY else StoreBackend.SQLITE
        val missing = "SQLite has no build for ${NativeLibrary.platform()}"
        return when {
            asked != null -> throw UnsupportedPlatform("$missing; unset $ENV to keep the events as files")
            db.exists() -> throw UnsupportedPlatform("$missing, so amy can't read $db; set $ENV=fs to start a store of files beside it")
            else -> StoreBackend.FS
        }
    }

    private val FS_SETTINGS = setOf("fs", "file", "files", "filesystem")

    /** Says once, when the file store is made, why this machine has no `events.db`. */
    private fun noteStandIn(eventsDir: File) {
        if (!eventsDir.exists() && !NativeLibrary.SQLITE.isBundled() && System.getenv(ENV).isNullOrBlank()) {
            System.err.println("[store] SQLite has no build for ${NativeLibrary.platform()}: keeping events as files in $eventsDir")
        }
    }

    /**
     * Open the store for [dataDir] using the configured [backend]. Events
     * are written pretty-printed on the FS backend so the on-disk JSON stays
     * inspection-friendly; the SQLite backend stores the compact NIP-01
     * form internally. Neither is re-used for signature checks (verification
     * always re-canonicalises), so the stored representation is purely an
     * implementation detail. Callers own [IEventStore.close].
     */
    fun open(dataDir: DataDir): IEventStore =
        when (if (dataDir.storeInMemory) StoreBackend.MEMORY else backend(dataDir.eventsDbFile)) {
            StoreBackend.MEMORY -> {
                EventStore(dbName = null, relay = null)
            }

            StoreBackend.SQLITE -> {
                // BundledSQLiteDriver won't create parent directories.
                dataDir.eventsDbFile.parentFile?.let(SecureFileIO::secureMkdirs)
                EventStore(dbName = dataDir.eventsDbFile.absolutePath, relay = null)
            }

            StoreBackend.FS -> {
                noteStandIn(dataDir.eventsDir)
                FsEventStore(
                    root = Path(dataDir.eventsDir.absolutePath),
                    eventToJson = { KiteWriter.toPrettyJson(it) },
                )
            }
        }

    /**
     * Open the shared, cross-account store under [rootBase] **only if it is
     * already there** — returns null otherwise instead of creating it. The
     * account-scoped [open] happily materialises an empty database, which is
     * right for a command that is about to write; a read-only inspector like
     * `amy status` must not leave a store behind on a machine that has none.
     * It also takes the root rather than a [DataDir] so it never has to pick
     * an account. Caller owns [IEventStore.close].
     */
    fun openExistingShared(rootBase: File): IEventStore? =
        when (backend(DataDir.sharedEventsDbFile(rootBase))) {
            StoreBackend.MEMORY -> {
                null
            }

            StoreBackend.SQLITE -> {
                DataDir
                    .sharedEventsDbFile(rootBase)
                    .takeIf { it.isFile }
                    ?.let { EventStore(dbName = it.absolutePath, relay = null) }
            }

            StoreBackend.FS -> {
                DataDir
                    .sharedEventsDir(rootBase)
                    .takeIf { it.isDirectory }
                    ?.let { FsEventStore(root = Path(it.absolutePath), eventToJson = { KiteWriter.toPrettyJson(it) }) }
            }
        }

    /**
     * Every shared store that is already there, whichever [backend] is in use now, for a caller that must
     * leave no event behind. Caller owns each [IEventStore.close].
     */
    fun openAllExisting(dataDir: DataDir): List<IEventStore> {
        val db = dataDir.eventsDbFile.takeIf { it.isFile }
        if (db != null && !NativeLibrary.SQLITE.isBundled()) {
            throw UnsupportedPlatform("SQLite has no build for ${NativeLibrary.platform()}, so amy can't open $db")
        }
        return listOfNotNull(
            db?.let { EventStore(dbName = it.absolutePath, relay = null) },
            dataDir.eventsDir
                .takeIf { it.isDirectory }
                ?.let { FsEventStore(root = Path(it.absolutePath), eventToJson = { KiteWriter.toPrettyJson(it) }) },
        )
    }
}
