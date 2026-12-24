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
package com.vitorpamplona.amethyst.commons.hosting

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The owner's own domain for their server: a name they own, pointed at the machine's IP with an
 * A record, that every list and link then uses instead of the IP. It outlives the machine: a move
 * to another host only needs the record changed, and no one's app loses the server.
 *
 * geode keeps it (`setdomain`, [METHOD]); Caddy gets its certificate the first time a client asks
 * for the name, after geode says it is the one the owner set. The app switches the lists only
 * once `https://<domain>/` answers with the server's own key ([answersAs]), so a typo or a record
 * that isn't there yet never points anyone at nothing.
 */
object PersonalServerDomain {
    const val METHOD = "setdomain"

    private val LABEL = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
    private val IPV4 = Regex("^[0-9.]+$")

    /**
     * [raw] as a lower-case host name of two labels or more, or null: no IP, port or path. A
     * pasted `https://name/` is taken for the name. The same rules as geode's, which checks again.
     */
    fun parse(raw: String): String? {
        val name =
            raw
                .trim()
                .lowercase()
                .removePrefix("https://")
                .removePrefix("http://")
                .removePrefix("wss://")
                .removeSuffix("/")
                .removeSuffix(".")
        if (name.isEmpty() || name.length > 253 || IPV4.matches(name)) return null
        val labels = name.split('.')
        if (labels.size < 2 || !labels.all { LABEL.matches(it) }) return null
        return name
    }

    /**
     * Whether [domain] serves this server: its NIP-11 over HTTPS names [self], the server's own key.
     * With no [self] (a geode from before moves) any NIP-11 answer counts.
     */
    suspend fun answersAs(
        http: HostingHttp,
        domain: String,
        self: String?,
    ): Boolean {
        val response = http.request("GET", "https://$domain/", headers = mapOf("Accept" to "application/nostr+json"))
        if (!response.isSuccessful) return false
        val info = runCatching { Json.parseToJsonElement(response.body) as? JsonObject }.getOrNull() ?: return false
        if (self == null) return true
        return (info["self"] as? JsonPrimitive)?.contentOrNull == self
    }
}
