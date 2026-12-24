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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Per-account `relay-list-misses.json`: the follows whose kind:10002 no index or bootstrap relay
 * held, each with the time (unix seconds) that was found. Without it every run that routes to
 * the follows asks the relays for them again and idles out the fetch's quiet window for nothing.
 * A miss is trusted for [TTL_SECS]; after that the follow is asked again. A follow whose list
 * arrives later stops being a miss the moment the store holds the list, whatever this file says.
 *
 * Shape on disk: a JSON object of `{pubkeyHex: foundAtSecs}`.
 */
object RelayListMisses {
    const val TTL_SECS = 24 * 60 * 60L

    /** The misses found less than [TTL_SECS] before [now]; empty when the file is missing or unreadable. */
    fun fresh(
        dataDir: DataDir,
        now: Long = TimeUtils.now(),
    ): Set<HexKey> = load(dataDir).filterValues { now - it < TTL_SECS }.keys

    /** Records [missing] as missed at [now] and forgets the expired and the [found] ones. */
    fun record(
        dataDir: DataDir,
        missing: Collection<HexKey>,
        found: Collection<HexKey>,
        now: Long = TimeUtils.now(),
    ) {
        val map = load(dataDir).filterValues { now - it < TTL_SECS }.toMutableMap()
        found.forEach { map.remove(it) }
        missing.forEach { map[it] = now }
        runCatching { SecureFileIO.writeTextAtomic(dataDir.relayListMissesFile, CliJson.files.encodeToString<Map<String, Long>>(map)) }
            .onFailure { Log.w("RelayListMisses", "could not save ${dataDir.relayListMissesFile}", it) }
    }

    private fun load(dataDir: DataDir): Map<HexKey, Long> {
        val f = dataDir.relayListMissesFile
        if (!f.exists()) return emptyMap()
        return runCatching { CliJson.files.decodeFromString<Map<String, Long>>(f.readText()) }
            .onFailure { Log.w("RelayListMisses", "ignoring unreadable ${dataDir.relayListMissesFile}", it) }
            .getOrDefault(emptyMap())
    }
}
