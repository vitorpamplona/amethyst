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

import com.vitorpamplona.amethyst.commons.relayClient.oneshot.RelayListTrust
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import java.io.File

/**
 * `shared/relay-list-checks.json`, beside the event store whose relay lists it is about: until when
 * each author's stored kind:10002 is used without asking relays for a newer one. An expired entry
 * says what a missing one does, so it is dropped.
 */
class RelayListChecks(
    private val file: File,
) : RelayListTrust {
    override suspend fun trustedUntil(pubKey: HexKey): Long? = KeyTimesFile.load(file)[pubKey]

    override suspend fun trust(
        pubKey: HexKey,
        until: Long,
    ) {
        val now = TimeUtils.now()
        KeyTimesFile.save(file, KeyTimesFile.load(file).filterValues { it > now } + (pubKey to until))
    }
}

/** A JSON object of `{pubkeyHex: unixSecs}` on disk. Only a cache: one that can't be read or written is as good as empty. */
internal object KeyTimesFile {
    fun load(file: File): Map<HexKey, Long> {
        if (!file.exists()) return emptyMap()
        return runCatching { CliJson.files.decodeFromString<Map<String, Long>>(file.readText()) }
            .onFailure { Log.w("KeyTimesFile", "ignoring unreadable $file", it) }
            .getOrDefault(emptyMap())
    }

    fun save(
        file: File,
        times: Map<HexKey, Long>,
    ) {
        runCatching { SecureFileIO.writeTextAtomic(file, CliJson.files.encodeToString<Map<String, Long>>(times)) }
            .onFailure { Log.w("KeyTimesFile", "could not save $file", it) }
    }
}
