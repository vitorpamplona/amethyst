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
package com.vitorpamplona.geode

import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.RequestContext
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reports every frame a client sends, to whoever runs the relay, and decides nothing.
 *
 * Put it FIRST in the stack. It reads the raw frame ([acceptMessage]), the only hook that sees them
 * all: a CLOSE, one that does not parse, and an EVENT refused before any typed hook runs (NIP-70).
 * So an entry says what was asked, never how it was answered.
 *
 * An entry names events and filters, not contents: of an EVENT its id, kind and author, and of an
 * AUTH the pubkey alone, since its signature and challenge are what signs a client in. A frame it
 * cannot read is reported by its size, because whatever it holds may be a secret sent by mistake.
 *
 * [report] runs on the connection's command loop, so it must hand the entry on and return.
 */
class RequestLogPolicy(
    private val report: (RequestLogEntry) -> Unit,
) : PassThroughPolicy() {
    private var scope: RequestContext? = null

    override fun onConnect(
        scope: RequestContext,
        send: (Message) -> Unit,
    ) {
        this.scope = scope
    }

    override fun acceptMessage(message: String): String? {
        report(RequestLogEntry.of(message, scope?.connectionId, scope?.authenticatedUsers.orEmpty()))
        return null
    }
}

/** One frame, as [RequestLogPolicy] reports it. */
class RequestLogEntry(
    /** `REQ`, `EVENT`, …, or [UNREADABLE]. */
    val verb: String,
    val connection: Long?,
    /** The keys signed in on the connection when the frame came. */
    val authenticated: Set<String>,
    val details: Map<String, JsonElement>,
) {
    companion object {
        const val UNREADABLE = "UNREADABLE"

        private val VERBS = setOf("EVENT", "REQ", "COUNT", "CLOSE", "AUTH", "NEG-OPEN", "NEG-MSG", "NEG-CLOSE")

        fun of(
            frame: String,
            connection: Long? = null,
            authenticated: Set<String> = emptySet(),
        ): RequestLogEntry {
            val array = parse(frame)
            val verb = (array?.firstOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it in VERBS }
            if (array == null || verb == null) {
                return RequestLogEntry(UNREADABLE, connection, authenticated, mapOf("chars" to JsonPrimitive(frame.length)))
            }
            val details =
                when (verb) {
                    "EVENT" -> pick(array.getOrNull(1), "id", "kind", "pubkey")
                    "AUTH" -> pick(array.getOrNull(1), "pubkey")
                    "REQ", "COUNT" -> subscription(array) + ("filters" to JsonArray(array.drop(2)))
                    "NEG-OPEN" -> subscription(array) + ("filters" to JsonArray(listOfNotNull(array.getOrNull(2)))) + ("negentropy" to JsonPrimitive(true))
                    else -> subscription(array)
                }
            return RequestLogEntry(verb, connection, authenticated, details)
        }

        private fun parse(frame: String): JsonArray? =
            try {
                Json.parseToJsonElement(frame) as? JsonArray
            } catch (_: SerializationException) {
                null
            }

        private fun subscription(array: JsonArray): Map<String, JsonElement> = listOfNotNull((array.getOrNull(1) as? JsonPrimitive)?.let { "subscription" to it }).toMap()

        private fun pick(
            event: JsonElement?,
            vararg keys: String,
        ): Map<String, JsonElement> = (event as? JsonObject)?.let { fields -> keys.mapNotNull { key -> (fields[key] as? JsonPrimitive)?.let { key to it } } }.orEmpty().toMap()
    }
}
