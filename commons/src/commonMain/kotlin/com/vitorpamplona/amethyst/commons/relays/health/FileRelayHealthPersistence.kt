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
package com.vitorpamplona.amethyst.commons.relays.health

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/**
 * Keeps the relay health snapshot (liveness timestamps and the latency samples behind the p50s)
 * in one JSON file, so the response times survive a restart instead of starting from zero.
 * Writes go to a temp file that is renamed over the old one; a missing or unreadable file loads
 * as an empty snapshot.
 */
class FileRelayHealthPersistence(
    private val file: Path,
    private val fileSystem: FileSystem = platformFileSystem,
) : RelayHealthPersistence {
    private val saveLock = KmpLock()

    @Serializable
    private class Stored(
        val records: Map<String, StoredRecord> = emptyMap(),
        val firstScanAt: Long = 0,
        val lastSeenAny: Long = 0,
        val latency: Map<String, Map<String, IntArray>> = emptyMap(),
    )

    @Serializable
    private class StoredRecord(
        val lastConnectAt: Long = 0,
        val lastIncomingAt: Long = 0,
        val snoozedUntil: Long = 0,
    )

    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): RelayHealthSnapshot =
        try {
            if (!fileSystem.exists(file)) {
                RelayHealthSnapshot()
            } else {
                val stored = json.decodeFromString<Stored>(fileSystem.read(file) { readUtf8() })
                RelayHealthSnapshot(
                    records =
                        stored.records.restoreKeys {
                            RelayHealthRecord(it.lastConnectAt, it.lastIncomingAt, it.snoozedUntil)
                        },
                    firstScanAt = stored.firstScanAt,
                    lastSeenAny = stored.lastSeenAny,
                    latencySamples =
                        stored.latency.restoreKeys { perMetric ->
                            perMetric
                                .mapNotNull { (name, samples) ->
                                    LatencyMetric.entries.firstOrNull { it.name == name }?.let { it to samples }
                                }.toMap()
                        },
                )
            }
        } catch (e: Exception) {
            Log.w("FileRelayHealthPersistence", "Starting over: could not read $file", e)
            RelayHealthSnapshot()
        }

    /**
     * Rebuilds the relay keys through the normalizer rather than the constructor, so they are the
     * same interned instances the rest of the app holds instead of a second copy of every relay.
     * A key that no longer passes the normalizer is dropped.
     */
    private fun <V, R> Map<String, V>.restoreKeys(value: (V) -> R): Map<NormalizedRelayUrl, R> =
        entries
            .mapNotNull { (url, stored) -> RelayUrlNormalizer.normalizeOrNull(url)?.let { it to value(stored) } }
            .toMap()

    override fun save(snapshot: RelayHealthSnapshot) = saveLock.withLock { write(snapshot) }

    private fun write(snapshot: RelayHealthSnapshot) {
        val stored =
            Stored(
                records =
                    snapshot.records.entries.associate { (url, rec) ->
                        url.url to StoredRecord(rec.lastConnectAt, rec.lastIncomingAt, rec.snoozedUntil)
                    },
                firstScanAt = snapshot.firstScanAt,
                lastSeenAny = snapshot.lastSeenAny,
                latency =
                    snapshot.latencySamples.entries.associate { (url, perMetric) ->
                        url.url to perMetric.entries.associate { (metric, samples) -> metric.name to samples }
                    },
            )
        try {
            file.parent?.let { fileSystem.createDirectories(it) }
            val temp = file.parent?.let { it / "${file.name}.tmp" } ?: "${file.name}.tmp".toPath()
            fileSystem.write(temp) { writeUtf8(json.encodeToString(Stored.serializer(), stored)) }
            // okio's atomicMove replaces the target where the platform can (POSIX rename, Windows MoveFileEx).
            fileSystem.atomicMove(temp, file)
        } catch (e: Exception) {
            Log.w("FileRelayHealthPersistence", "Could not save $file", e)
        }
    }
}
