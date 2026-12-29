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
package com.vitorpamplona.geode.transfer

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Keys an admin lets read what is otherwise theirs alone, each until a time: how another relay
 * copies a private relay ([RelayTransfer]) by signing in over NIP-42 as its own key. A grant reads,
 * never writes, and ends by itself, so a move left halfway doesn't leave the door open.
 *
 * Kept in [file] (one `<pubkey> <until>` a line) so a restart halfway through a copy doesn't
 * lock the copier out. The admin hands them out over NIP-86: [METHOD_GRANT], [METHOD_REVOKE] and
 * [METHOD_LIST].
 */
class ReadGrants(
    private val file: File?,
    private val now: () -> Long = TimeUtils::now,
) {
    private val grants = ConcurrentHashMap<HexKey, Long>()

    init {
        file?.takeIf { it.isFile }?.readLines()?.forEach { line ->
            val parts = line.trim().split(' ')
            val until = parts.getOrNull(1)?.toLongOrNull()
            if (parts.size == 2 && isKey(parts[0]) && until != null) grants[parts[0]] = until
        }
    }

    fun isGranted(pubkey: HexKey): Boolean = (grants[pubkey] ?: 0L) > now()

    /** `[pubkey, until?]`: [pubkey] reads until `until` (unix seconds; [DEFAULT_SECONDS] from now when left out, at most [MAX_SECONDS]). Answers the time it ends. */
    fun grant(params: JsonArray): JsonElement {
        val pubkey = key(params)
        val asked = params.getOrNull(1)?.jsonPrimitive?.longOrNull
        val current = now()
        require(asked == null || asked > current) { "invalid: until is in the past" }
        val until = minOf(asked ?: (current + DEFAULT_SECONDS), current + MAX_SECONDS)
        grants[pubkey] = until
        save()
        return JsonPrimitive(until)
    }

    /** `[pubkey]`: ends [pubkey]'s grant now. */
    fun revoke(params: JsonArray): JsonElement {
        val removed = grants.remove(key(params)) != null
        if (removed) save()
        return JsonPrimitive(removed)
    }

    /** `[{pubkey, until}]` for every grant still running. */
    fun list(): JsonElement {
        val current = now()
        return buildJsonArray {
            grants.entries.filter { it.value > current }.sortedBy { it.key }.forEach { (pubkey, until) ->
                add(
                    buildJsonObject {
                        put("pubkey", pubkey)
                        put("until", until)
                    },
                )
            }
        }
    }

    private fun key(params: JsonArray): HexKey {
        val pubkey =
            params
                .firstOrNull()
                ?.jsonPrimitive
                ?.contentOrNull
                ?.trim()
                ?.lowercase()
        require(pubkey != null && isKey(pubkey)) { "invalid: expected [\"<64 hex pubkey>\", <until>?]" }
        return pubkey
    }

    @Synchronized
    private fun save() {
        val target = file ?: return
        val current = now()
        // Ended grants go when anything changes, so the file doesn't grow with every move.
        grants.entries.removeIf { it.value <= current }
        val dir = target.absoluteFile.parentFile
        if (!dir.isDirectory && !dir.mkdirs()) return Log.w(TAG) { "cannot create $dir" }
        val tmp = File(dir, "${target.name}.tmp")
        tmp.writeText(grants.entries.joinToString("") { "${it.key} ${it.value}\n" })
        if (!tmp.renameTo(target)) Log.w(TAG) { "cannot write $target" }
    }

    private fun isKey(value: String) = value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }

    companion object {
        private const val TAG = "ReadGrants"
        const val METHOD_GRANT = "grantread"
        const val METHOD_REVOKE = "revokeread"
        const val METHOD_LIST = "listreadgrants"

        /** A week: a copy of a full server takes hours, and the app asks again for each catch-up. */
        const val DEFAULT_SECONDS = 7L * 24 * 3600
        const val MAX_SECONDS = 30L * 24 * 3600
    }
}
