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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path

/** A copy that was cut short: what it was doing, and how far each of its lanes got. */
@Immutable
data class CopyCheckpoint(
    val spec: CopySpec,
    val positions: Map<CopyLane, Long>,
    /** The targets are the account's own lists, so continuing it goes by what they are then. */
    val followsLists: Boolean,
) {
    /**
     * The positions that still hold for [targets]. A target that takes other kinds of events than it
     * did starts from the top: its position says nothing about those.
     */
    fun positionsFor(targets: CopyTargets): Map<CopyLane, Long> {
        val old = spec.targets
        return positions.filterKeys { (walk, _, target) ->
            when (walk) {
                CopyWalk.AUTHORED -> target in targets.authored
                CopyWalk.TAGGED -> (target !in targets.mentions || target in old.mentions) && (target !in targets.dms || target in old.dms)
            }
        }
    }
}

/** Where a copy that was cut short is kept, so that it can go on after the app was closed. */
interface CopyCheckpoints {
    /** Null when there is none, or it can't be read. */
    fun load(): CopyCheckpoint?

    fun save(checkpoint: CopyCheckpoint)

    fun clear()
}

/** One JSON file, replaced whole. */
class FileCopyCheckpoints(
    private val file: Path,
    private val fileSystem: FileSystem = platformFileSystem,
) : CopyCheckpoints {
    /** Positions run parallel to [sources], which would otherwise repeat for every target. */
    @Serializable
    private class Stored(
        val pubKey: HexKey,
        val sources: List<String>,
        val authored: List<String> = emptyList(),
        val mentions: List<String> = emptyList(),
        val dms: List<String> = emptyList(),
        val kinds: List<Int>? = null,
        val since: Long? = null,
        val until: Long? = null,
        val useNegentropy: Boolean = false,
        val followsLists: Boolean = false,
        val positions: Map<CopyWalk, Map<String, LongArray>> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): CopyCheckpoint? =
        lock.withLock {
            try {
                if (fileSystem.exists(file)) json.decodeFromString<Stored>(fileSystem.read(file) { readUtf8() }).restore() else null
            } catch (e: Exception) {
                Log.w(TAG, "Could not read $file", e)
                null
            }
        }

    private fun Stored.restore(): CopyCheckpoint {
        val urls = sources.map { RelayUrlNormalizer.normalizeOrNull(it) }

        fun List<String>.relays() = mapNotNullTo(LinkedHashSet()) { RelayUrlNormalizer.normalizeOrNull(it) }

        val lanes = HashMap<CopyLane, Long>()
        positions.forEach { (walk, byTarget) ->
            byTarget.forEach { (url, at) ->
                val target = RelayUrlNormalizer.normalizeOrNull(url) ?: return@forEach
                at.forEachIndexed { i, position ->
                    val source = urls.getOrNull(i)
                    if (source != null && position != NOT_STARTED) lanes[CopyLane(walk, source, target)] = position
                }
            }
        }
        return CopyCheckpoint(
            spec =
                CopySpec(
                    pubKey = pubKey,
                    sources = urls.filterNotNull(),
                    targets = CopyTargets(authored.relays(), mentions.relays(), dms.relays()),
                    kinds = kinds,
                    since = since,
                    until = until,
                    useNegentropy = useNegentropy,
                ),
            positions = lanes,
            followsLists = followsLists,
        )
    }

    override fun save(checkpoint: CopyCheckpoint) {
        val spec = checkpoint.spec
        val sources = spec.sources.distinct()
        val index = HashMap<NormalizedRelayUrl, Int>()
        sources.forEachIndexed { i, relay -> index[relay] = i }

        val positions = HashMap<CopyWalk, HashMap<String, LongArray>>()
        checkpoint.positions.forEach { (lane, position) ->
            val i = index[lane.source] ?: return@forEach
            positions.getOrPut(lane.walk) { HashMap() }.getOrPut(lane.target.url) { LongArray(sources.size) { NOT_STARTED } }[i] = position
        }
        val stored =
            Stored(
                pubKey = spec.pubKey,
                sources = sources.map { it.url },
                authored = spec.targets.authored.map { it.url },
                mentions = spec.targets.mentions.map { it.url },
                dms = spec.targets.dms.map { it.url },
                kinds = spec.kinds,
                since = spec.since,
                until = spec.until,
                useNegentropy = spec.useNegentropy,
                followsLists = checkpoint.followsLists,
                positions = positions,
            )
        lock.withLock {
            try {
                file.parent?.let { fileSystem.createDirectories(it) }
                fileSystem.write(temp) { writeUtf8(json.encodeToString(Stored.serializer(), stored)) }
                fileSystem.atomicMove(temp, file)
            } catch (e: Exception) {
                Log.w(TAG, "Could not save $file", e)
            }
        }
    }

    override fun clear() =
        lock.withLock {
            try {
                fileSystem.delete(file, mustExist = false)
                fileSystem.delete(temp, mustExist = false)
            } catch (e: Exception) {
                Log.w(TAG, "Could not delete $file", e)
            }
        }

    private val temp: Path get() = file.parent!! / "${file.name}.tmp"

    companion object {
        /** One for every file: an account that logs in again gets another instance on the same one. */
        private val lock = KmpLock()

        private const val TAG = "FileCopyCheckpoints"
        private const val NOT_STARTED = -2L

        /** [pubKey]'s file under the app's [filesDir]. */
        fun ofAccount(
            filesDir: Path,
            pubKey: HexKey,
        ) = FileCopyCheckpoints(filesDir / "relay_sync" / "$pubKey.json")
    }
}
