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
package com.vitorpamplona.amethyst.commons.model.marmot.devices

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.mls.codec.TlsReader
import com.vitorpamplona.mls.codec.TlsWriter
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A record of type [R] holding a list of entries [E], kept in [blobs] so that adding or dropping a
 * few entries writes only those, not the whole record again:
 *
 * - [record]: the whole record, written by [save]. An app that reads only this blob reads it too.
 * - [index]: what [update] changed since: `uint8 version = 1; opaque record[32]; opaque
 *   removed<V>; opaque added<V>`, both lists runs of the entries' 32-byte keys.
 * - [entryPrefix]`<key>`: one added entry each, as [Codec.encodeEntry] writes it.
 *
 * Every change commits with the write of one blob. `record` is the SHA-256 of the [record] blob the
 * index changes, so writing a new one also voids the index: a crash before the index is deleted
 * cannot bring back an entry that the save dropped. No name [entryPrefix] starts may be [record]'s
 * or [index]'s.
 */
class IndexedBlobRecord<R, E>(
    private val blobs: DeviceGroupBlobs,
    private val record: String,
    private val index: String,
    private val entryPrefix: String,
    private val codec: Codec<R, E>,
    /**
     * Whether [load] also skips an added entry that is there but does not decrypt or decode. One
     * that is missing is always skipped: nothing can read it again. One that cannot be read may
     * still be read by a newer build, so a record that would rather fail whole than lose it says
     * false.
     */
    private val skipUnreadableEntries: Boolean = true,
) {
    init {
        require(!record.startsWith(entryPrefix) && !index.startsWith(entryPrefix)) { "$entryPrefix would match $record or $index" }
    }

    /** How [R] and its entries are written, and what keys each entry. */
    interface Codec<R, E> {
        fun encode(record: R): ByteArray

        fun decode(bytes: ByteArray): R

        fun entries(record: R): List<E>

        /** [record] (or an empty one when null) with [entries] in place of its own. */
        fun withEntries(
            record: R?,
            entries: List<E>,
        ): R

        /** 32 bytes, hex: the same entry always has the same key, and two entries never share one. */
        fun keyOf(entry: E): HexKey

        fun encodeEntry(entry: E): ByteArray

        fun decodeEntry(bytes: ByteArray): E
    }

    private val mutex = Mutex()

    /** What is on disk; null when not read yet, or when a write did not finish. */
    private var onDisk: State? = null

    /** [recordKeys] are the entries inside [record], [index] the changes after it. */
    private class State(
        val recordHash: HexKey,
        val recordKeys: Set<HexKey>,
        val index: Index?,
    )

    private class Index(
        val recordHash: HexKey,
        val removed: Set<HexKey>,
        val added: List<HexKey>,
    ) {
        fun encode(): ByteArray =
            TlsWriter()
                .also { w ->
                    w.putUint8(VERSION)
                    w.putBytes(recordHash.hexToByteArray())
                    w.putOpaqueVarInt(hashes(removed))
                    w.putOpaqueVarInt(hashes(added))
                }.toByteArray()

        companion object {
            private const val VERSION = 1

            private fun hashes(list: Collection<HexKey>) = TlsWriter().also { w -> list.forEach { w.putBytes(it.hexToByteArray()) } }.toByteArray()

            private fun readHashes(bytes: ByteArray): List<HexKey> {
                val r = TlsReader(bytes)
                return buildList { while (r.hasRemaining) add(r.readBytes(HASH_SIZE).toHexKey()) }
            }

            fun decode(bytes: ByteArray): Index {
                val r = TlsReader(bytes)
                require(r.readUint8() == VERSION) { "unknown record index version" }
                val index = Index(r.readBytes(HASH_SIZE).toHexKey(), readHashes(r.readOpaqueVarInt()).toSet(), readHashes(r.readOpaqueVarInt()))
                require(!r.hasRemaining) { "record index has trailing bytes" }
                return index
            }
        }
    }

    /**
     * The record with every [update] applied, in order; null when nothing was ever written. An added
     * entry that is missing (a power loss can leave the index written and an entry not), or with
     * [skipUnreadableEntries] one that cannot be read, is skipped and logged rather than failing
     * every load: the record is then written again without it, which voids the index, so the next
     * load reads a consistent record. A [record] or [index] that cannot be read still throws.
     */
    suspend fun load(): R? =
        mutex.withLock {
            onDisk = null
            val (stored, state) = read()
            val index = state.index
            if (index == null) {
                onDisk = state
                deleteLeftovers(state)
                return@withLock stored
            }
            val kept = stored?.let { codec.entries(it) }.orEmpty().filter { codec.keyOf(it) !in index.removed }
            val unreadable = ArrayList<HexKey>()
            val added = index.added.mapNotNull { key -> readEntryOrNull(key) ?: null.also { unreadable.add(key) } }
            val loaded = codec.withEntries(stored, kept + added)
            if (unreadable.isEmpty()) {
                onDisk = state
                deleteLeftovers(state)
            } else {
                Log.w(TAG) { "skipped ${unreadable.size} unreadable entries of $record; writing it again without them" }
                try {
                    saveLocked(loaded)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    // [onDisk] stays null: the next save reads the index again and replaces all of it.
                    Log.w(TAG, "could not write $record again without its unreadable entries", e)
                }
            }
            loaded
        }

    /** Replaces all of it, entries and index included. */
    suspend fun save(value: R) = mutex.withLock { saveLocked(value) }

    private suspend fun saveLocked(value: R) {
        val before = onDisk
        onDisk = null
        val bytes = codec.encode(value)
        val hash = sha256(bytes).toHexKey()
        // Without a known index there may be one that a crash left, or that cannot be read.
        val index = if (before != null) before.index else readIndexOrNull()
        // An index of these very bytes would change them again: it goes first. When they are
        // the record on disk that is the commit, and otherwise the index was already void.
        if (index?.recordHash == hash) blobs.delete(this.index)
        blobs.save(record, bytes)
        if (before == null || index != null) {
            blobs.delete(this.index)
            blobs.names().filter { it.startsWith(entryPrefix) }.forEach { blobs.delete(it) }
        }
        onDisk = State(hash, codec.entries(value).mapTo(HashSet()) { codec.keyOf(it) }, null)
    }

    /**
     * Drops the entries keyed [removed] (one it does not hold is no error), then adds [added] at the
     * end, in order; an added entry it already holds moves to the end. Durable when this returns.
     */
    suspend fun update(
        added: List<E>,
        removed: Collection<HexKey>,
    ) = mutex.withLock {
        val before = onDisk ?: read().second
        onDisk = null
        val addedByKey = LinkedHashMap<HexKey, E>()
        added.forEach { addedByKey[codec.keyOf(it)] = it }
        val gone = removed.toHashSet().also { it.addAll(addedByKey.keys) }
        val next =
            Index(
                recordHash = before.recordHash,
                removed = before.index?.removed.orEmpty() + gone.filter { it in before.recordKeys },
                added =
                    before.index
                        ?.added
                        .orEmpty()
                        .filter { it !in gone } + addedByKey.keys,
            )
        addedByKey.forEach { (key, entry) -> blobs.save(entryPrefix + key, codec.encodeEntry(entry)) }
        blobs.save(index, next.encode())
        before.index
            ?.added
            .orEmpty()
            .filter { it !in next.added }
            .forEach { blobs.delete(entryPrefix + it) }
        onDisk = State(before.recordHash, before.recordKeys, next)
    }

    private suspend fun read(): Pair<R?, State> {
        val bytes = blobs.load(record)
        val stored = bytes?.let { codec.decode(it) }
        val hash = sha256(bytes ?: ByteArray(0)).toHexKey()
        val found = blobs.load(index)?.let { Index.decode(it) }
        val current = found?.takeIf { it.recordHash == hash }
        // Void, but it would apply again if the record it changes were ever written again.
        if (found != null && current == null) blobs.delete(index)
        return stored to State(hash, stored?.let { codec.entries(it) }.orEmpty().mapTo(HashSet()) { codec.keyOf(it) }, current)
    }

    /** For [save], which replaces the index and so must work over one that cannot be read. */
    private suspend fun readIndexOrNull(): Index? =
        try {
            blobs.load(index)?.let { Index.decode(it) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "replacing an unreadable index of $record", e)
            blobs.delete(index)
            null
        }

    /** Entry [key], or null when it is missing or, with [skipUnreadableEntries], does not decrypt or decode. */
    private suspend fun readEntryOrNull(key: HexKey): E? =
        try {
            val bytes = blobs.load(entryPrefix + key)
            if (bytes == null) {
                Log.w(TAG) { "an entry of $record is missing: ${key.take(8)}" }
                null
            } else {
                codec.decodeEntry(bytes)
            }
        } catch (e: Exception) {
            if (e is CancellationException || !skipUnreadableEntries) throw e
            Log.w(TAG, "an entry of $record cannot be read: ${key.take(8)}", e)
            null
        }

    /** Deletes what a crash left between two writes: it may hold keys, and nothing reads it again. */
    private suspend fun deleteLeftovers(state: State) {
        try {
            val used =
                state.index
                    ?.added
                    .orEmpty()
                    .mapTo(HashSet()) { entryPrefix + it }
            blobs.names().filter { it.startsWith(entryPrefix) && it !in used }.forEach { blobs.delete(it) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "could not delete unused entries of $record", e)
        }
    }

    companion object {
        private const val TAG = "IndexedBlobRecord"
        private const val HASH_SIZE = 32
    }
}
