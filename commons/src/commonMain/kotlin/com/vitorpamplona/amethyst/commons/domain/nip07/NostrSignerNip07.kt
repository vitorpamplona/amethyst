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
package com.vitorpamplona.amethyst.commons.domain.nip07

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** A web page where a NIP-07 extension (`window.nostr`) is installed. */
fun interface Nip07Page {
    /** Calls `window.nostr.<method>(...params)` there and returns its answer; throws when the extension refuses. */
    suspend fun call(
        method: String,
        params: JsonArray,
    ): JsonElement
}

/** Signs and encrypts with the NIP-07 browser extension behind [page], as the account [pubKey] it named ([connect]). */
class NostrSignerNip07(
    pubKey: HexKey,
    private val page: Nip07Page,
) : NostrSigner(pubKey) {
    override fun isWriteable() = true

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        val template =
            buildJsonObject {
                put("kind", kind)
                put("content", content)
                put("created_at", createdAt)
                putJsonArray("tags") { tags.forEach { tag -> add(buildJsonArray { tag.forEach { add(JsonPrimitive(it)) } }) } }
            }
        val answer = page.call("signEvent", buildJsonArray { add(template) }) as? JsonObject
        val author = answer?.text("pubkey")?.lowercase()
        if (author != pubKey) throw SignerExceptions.CouldNotPerformException("the extension signed as another account: it may have switched since this one connected")
        // The fields asked for, not the ones returned: then a valid signature means that nothing was changed.
        val signed = EventFactory.create<T>(answer.text("id").orEmpty(), pubKey, createdAt, kind, tags, content, answer.text("sig").orEmpty())
        if (!signed.verify()) throw SignerExceptions.CouldNotPerformException("the extension changed the event or returned an invalid signature")
        return signed
    }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = text("nip04.encrypt", toPublicKey, plaintext)

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ) = text("nip04.decrypt", fromPublicKey, ciphertext)

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = text("nip44.encrypt", toPublicKey, plaintext)

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ) = text("nip44.decrypt", fromPublicKey, ciphertext)

    override suspend fun decryptZapEvent(event: ZapRequestEvent) = unsupported("private zaps")

    override suspend fun deriveKey(nonce: HexKey) = unsupported("key derivation")

    override suspend fun signPsbt(psbtHex: String) = unsupported("signing bitcoin transactions")

    override fun hasForegroundSupport() = true

    private fun unsupported(what: String): Nothing = throw SignerExceptions.UnsupportedMethodException("a NIP-07 extension does not support $what")

    private suspend fun text(
        method: String,
        peer: HexKey,
        text: String,
    ): String =
        page.call(method, buildJsonArray { listOf(peer, text).forEach { add(JsonPrimitive(it)) } }).textOrNull()
            ?: throw SignerExceptions.CouldNotPerformException("the extension's answer to $method is not text")

    companion object {
        /** Asks the extension behind [page] whose account it holds, and signs as that one. */
        suspend fun connect(page: Nip07Page): NostrSignerNip07 {
            val pubKey = page.call("getPublicKey", JsonArray(emptyList())).textOrNull()?.lowercase()
            if (pubKey == null || pubKey.length != 64 || pubKey.any { it !in '0'..'9' && it !in 'a'..'f' }) {
                throw SignerExceptions.CouldNotPerformException("the extension's answer to getPublicKey is not a public key")
            }
            return NostrSignerNip07(pubKey, page)
        }

        private fun JsonElement.textOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        private fun JsonObject.text(name: String): String? = this[name]?.textOrNull()
    }
}
