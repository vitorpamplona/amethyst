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
package com.vitorpamplona.geode.personal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/**
 * The owner asking for another image of this server, over the owner-only `update` NIP-86 method.
 *
 * geode can't change its own image (it has no Docker socket, and shouldn't), so it only writes the
 * wanted digest to [dir], a folder the host shares with the container. The host's
 * `amethyst-update` unit (written by the app's setup script) sees the file change, pulls that
 * digest of the one repository it trusts, restarts geode on it and rolls back if the relay stops
 * answering. It leaves `current` (the digest running) and `result` (`<ok|rolledback|failed>
 * <digest> <unix time> [reason]`) in [dir], which [status] reports in `stats`.
 *
 * A digest is all geode takes: never an image name, so a stolen owner key can at worst ask for
 * another release of the same repository.
 */
class PersonalUpdate(
    private val dir: File,
) {
    /** `["sha256:<64 hex>"]` → `true` once the wish is written. */
    fun request(params: JsonArray): JsonElement {
        val digest =
            params
                .firstOrNull()
                ?.jsonPrimitive
                ?.contentOrNull
                ?.trim()
        require(digest != null && DIGEST.matches(digest)) { "invalid: expected [\"sha256:<64 hex>\"]" }
        if (!dir.isDirectory && !dir.mkdirs()) error("cannot create $dir")
        val tmp = File(dir, "$WANTED.tmp")
        tmp.writeText(digest + "\n")
        if (!tmp.renameTo(File(dir, WANTED))) error("cannot write ${File(dir, WANTED)}")
        return JsonPrimitive(true)
    }

    /** `{current, wanted, result: {state, digest, at, reason}}`, each null until the host wrote it. */
    fun status(): JsonObject =
        buildJsonObject {
            put("current", read(CURRENT))
            put("wanted", read(WANTED))
            val result = read(RESULT)?.split(' ', limit = 4)
            if (result == null || result.size < 3) {
                put("result", null)
            } else {
                put(
                    "result",
                    buildJsonObject {
                        put("state", result[0])
                        put("digest", result[1])
                        put("at", result[2].toLongOrNull())
                        put("reason", result.getOrNull(3))
                    },
                )
            }
        }

    private fun read(name: String): String? =
        File(dir, name)
            .takeIf { it.isFile }
            ?.readText()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    companion object {
        const val METHOD = "update"
        const val WANTED = "wanted"
        const val CURRENT = "current"
        const val RESULT = "result"
        val DIGEST = Regex("^sha256:[0-9a-f]{64}$")
    }
}
