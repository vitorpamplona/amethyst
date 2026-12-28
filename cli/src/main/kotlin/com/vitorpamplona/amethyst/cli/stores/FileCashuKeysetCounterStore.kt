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
package com.vitorpamplona.amethyst.cli.stores

import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.amethyst.cli.readStoredOrNull
import com.vitorpamplona.amethyst.commons.cashu.CashuKeysetCounterStore
import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaimStore
import kotlinx.serialization.Serializable
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * File-backed NUT-13 counter store for `amy`, persisted at
 * `~/.amy/<account>/cashu.json` as `{ "keyset_counters": { "<id>": <long> } }`.
 *
 * [reserve] is the durability-critical path: it bumps the counter and
 * rewrites the file **atomically** (tempfile + rename via [SecureFileIO])
 * before returning, so a crash after a swap can never replay a counter and
 * trip the mint's `outputs already signed`. Access is serialized on the
 * instance — amy is single-process, but a `synchronized` block keeps two
 * concurrent mint ops within one run safe.
 *
 * Get it through [forFile]: the lock only serializes callers of one instance,
 * so two instances on the same file (the cashu verbs' and the account's) could
 * each read the same counter and both hand it out.
 */
class FileCashuKeysetCounterStore(
    private val file: File,
    unsavedFile: File = File(file.absoluteFile.parentFile, "cashu-unsaved.json"),
) : CashuKeysetCounterStore,
    CashuUnsavedClaimStore by FileCashuUnsavedClaimStore(unsavedFile) {
    private val lock = Any()

    companion object {
        private val byFile = ConcurrentHashMap<String, FileCashuKeysetCounterStore>()

        /** The one store of [file] in this process. */
        fun forFile(file: File): FileCashuKeysetCounterStore = byFile.computeIfAbsent(file.absoluteFile.normalize().path) { FileCashuKeysetCounterStore(file) }
    }

    @Serializable
    private data class Persisted(
        val keyset_counters: MutableMap<String, Long> = mutableMapOf(),
        /** Keysets whose counter this install aligned with its mint; see [isSettled]. */
        val settled_keysets: MutableSet<String> = mutableSetOf(),
        /** Mints this install has ever used; see [rememberMint]. */
        val mints: MutableSet<String> = mutableSetOf(),
    )

    /** Fails with `unreadable_file` when the counters or the unsaved claims are there but do not read. */
    suspend fun requireReadable() {
        synchronized(this) { load() }
        unsavedClaims()
    }

    /** Fails with `unreadable_file` when the file is there but does not read: from 0, the counters hand out used secrets. */
    private fun load(): Persisted = readStoredOrNull(file, "how far your Cashu wallet got through its secrets") ?: Persisted()

    override suspend fun peek(keysetId: String): Long = synchronized(lock) { load().keyset_counters[keysetId] ?: 0L }

    override suspend fun reserve(
        keysetId: String,
        count: Int,
    ): Long =
        synchronized(lock) {
            val state = load()
            val first = state.keyset_counters[keysetId] ?: 0L
            state.keyset_counters[keysetId] = first + count.coerceAtLeast(0)
            SecureFileIO.writeTextAtomic(file, CliJson.files.encodeToString(state))
            first
        }

    override suspend fun isSettled(keysetId: String): Boolean = synchronized(lock) { keysetId in load().settled_keysets }

    override suspend fun markSettled(keysetId: String) {
        synchronized(lock) {
            val state = load()
            if (!state.settled_keysets.add(keysetId)) return
            SecureFileIO.writeTextAtomic(file, CliJson.files.encodeToString(state))
        }
    }

    override suspend fun rememberMint(mintUrl: String) {
        synchronized(lock) {
            val state = load()
            if (!state.mints.add(mintUrl)) return
            SecureFileIO.writeTextAtomic(file, CliJson.files.encodeToString(state))
        }
    }

    override suspend fun knownMints(): Set<String> = synchronized(lock) { load().mints.toSet() }
}
