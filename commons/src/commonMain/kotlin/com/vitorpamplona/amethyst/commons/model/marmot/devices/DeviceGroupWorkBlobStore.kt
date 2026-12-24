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
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupWork
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupWorkStore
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
 * marmot-kmp's [DeviceGroupWork] over [blobs], where a history delivery that arrives before its chat
 * is written alone instead of with the up to 256 others that wait (32 KiB each).
 *
 * - [RECORD]: a whole `DeviceGroupWork`, written by [save]. An app without [updateKept] reads it too.
 * - [INDEX]: what [updateKept] changed since: `uint8 version = 1; opaque record[32]; opaque
 *   removed<V>; opaque added<V>`, both lists runs of 32-byte SHA-256s of a delivery's content.
 * - [DELIVERY]`<sha256>`: one added delivery each, as a `DeviceGroupWork` that holds only it.
 *
 * Every change commits with the write of one blob. `record` is the SHA-256 of the [RECORD] the index
 * changes, so writing a new [RECORD] also voids the index: a crash before the index is deleted
 * cannot bring back a delivery that the save dropped.
 */
class DeviceGroupWorkBlobStore(
    private val blobs: DeviceGroupBlobs,
) : DeviceGroupWorkStore {
    private val mutex = Mutex()

    /** What is on disk; null when not read yet, or when a write did not finish. */
    private var onDisk: State? = null

    /** [recordKept] holds the deliveries inside [RECORD], [index] the changes after it. */
    private class State(
        val recordHash: HexKey,
        val recordKept: Set<HexKey>,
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
                require(r.readUint8() == VERSION) { "unknown device-group work index version" }
                val index = Index(r.readBytes(HASH_SIZE).toHexKey(), readHashes(r.readOpaqueVarInt()).toSet(), readHashes(r.readOpaqueVarInt()))
                require(!r.hasRemaining) { "device-group work index has trailing bytes" }
                return index
            }
        }
    }

    override suspend fun load(): DeviceGroupWork? =
        mutex.withLock {
            onDisk = null
            val (work, state) = read()
            val index = state.index
            val loaded =
                if (index == null) {
                    work
                } else {
                    val base = work ?: DeviceGroupWork()
                    base.copy(kept = base.kept.filter { hashOf(it) !in index.removed } + index.added.map { readDelivery(it) })
                }
            onDisk = state
            deleteLeftovers(state)
            loaded
        }

    override suspend fun save(work: DeviceGroupWork) =
        mutex.withLock {
            val before = onDisk
            onDisk = null
            val bytes = work.encode()
            val hash = sha256(bytes).toHexKey()
            // Without a known index there may be one that a crash left, or that cannot be read.
            val index = if (before != null) before.index else readIndexOrNull()
            // An index of these very bytes would change them again: it goes first. When they are
            // the record on disk that is the commit, and otherwise the index was already void.
            if (index?.recordHash == hash) blobs.delete(INDEX)
            blobs.save(RECORD, bytes)
            if (before == null || index != null) {
                blobs.delete(INDEX)
                blobs.names().filter { it.startsWith(DELIVERY) }.forEach { blobs.delete(it) }
            }
            onDisk = State(hash, work.kept.mapTo(HashSet()) { hashOf(it) }, null)
        }

    override suspend fun updateKept(
        added: List<DeviceGroupWork.KeptDelivery>,
        removed: List<DeviceGroupWork.KeptDelivery>,
    ): Boolean =
        mutex.withLock {
            val before = onDisk ?: read().second
            onDisk = null
            val addedByHash = added.associateBy { hashOf(it) }
            val gone = removed.mapTo(HashSet()) { hashOf(it) }.also { it.addAll(addedByHash.keys) }
            val index =
                Index(
                    recordHash = before.recordHash,
                    removed = before.index?.removed.orEmpty() + gone.filter { it in before.recordKept },
                    added =
                        before.index
                            ?.added
                            .orEmpty()
                            .filter { it !in gone } + addedByHash.keys,
                )
            addedByHash.forEach { (hash, delivery) -> blobs.save(DELIVERY + hash, DeviceGroupWork(kept = listOf(delivery)).encode()) }
            blobs.save(INDEX, index.encode())
            before.index
                ?.added
                .orEmpty()
                .filter { it !in index.added }
                .forEach { blobs.delete(DELIVERY + it) }
            onDisk = State(before.recordHash, before.recordKept, index)
            true
        }

    private suspend fun read(): Pair<DeviceGroupWork?, State> {
        val bytes = blobs.load(RECORD)
        val work = bytes?.let { DeviceGroupWork.decode(it) }
        val hash = sha256(bytes ?: ByteArray(0)).toHexKey()
        val found = blobs.load(INDEX)?.let { Index.decode(it) }
        val index = found?.takeIf { it.recordHash == hash }
        // Void, but it would apply again if the record it changes were ever written again.
        if (found != null && index == null) blobs.delete(INDEX)
        return work to State(hash, work?.kept.orEmpty().mapTo(HashSet()) { hashOf(it) }, index)
    }

    /** For [save], which replaces the index and so must work over one that cannot be read. */
    private suspend fun readIndexOrNull(): Index? =
        try {
            blobs.load(INDEX)?.let { Index.decode(it) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "replacing an unreadable device-group work index", e)
            blobs.delete(INDEX)
            null
        }

    private suspend fun readDelivery(hash: HexKey): DeviceGroupWork.KeptDelivery {
        val bytes = checkNotNull(blobs.load(DELIVERY + hash)) { "a kept history delivery is missing" }
        return DeviceGroupWork.decode(bytes).kept.single()
    }

    /** Deletes what a crash left between two writes: it holds keys, and nothing reads it again. */
    private suspend fun deleteLeftovers(state: State) {
        try {
            val used =
                state.index
                    ?.added
                    .orEmpty()
                    .mapTo(HashSet()) { DELIVERY + it }
            blobs.names().filter { it.startsWith(DELIVERY) && it !in used }.forEach { blobs.delete(it) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "could not delete unused history deliveries", e)
        }
    }

    private fun hashOf(delivery: DeviceGroupWork.KeptDelivery): HexKey = sha256(delivery.content.encodeToByteArray()).toHexKey()

    companion object {
        private const val TAG = "DeviceGroupWorkBlobStore"
        private const val HASH_SIZE = 32
        const val RECORD = "device_group_work"
        const val INDEX = "device_group_work_index"
        const val DELIVERY = "device_group_kept_"
    }
}
