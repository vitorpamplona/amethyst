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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.orders

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.decodeFromByteArray
import kotlin.io.encoding.Base64

/**
 * A Cashu payment request (NUT-18, `creqA…`): how much ecash a merchant asks for and from which
 * mints. Its transports are not read: an order's ecash travels in the receipt.
 */
class CashuRequest(
    /** Null when it leaves the amount to the payer. */
    val amount: Long?,
    /** "sat" when it says none. */
    val unit: String,
    /** The mints they take; empty for any. */
    val mints: List<String>,
    /** They want the ecash locked to a condition (NUT-10). */
    val isLocked: Boolean,
) {
    companion object {
        private const val PREFIX = "creqA"

        @OptIn(ExperimentalSerializationApi::class)
        private val CBOR = Cbor { ignoreUnknownKeys = true }

        /** Null for anything that is not a request this can read. */
        @OptIn(ExperimentalSerializationApi::class)
        fun parse(text: String): CashuRequest? {
            val request = text.trim().let { if (it.startsWith("cashu:", ignoreCase = true)) it.substring(6) else it }
            if (!request.startsWith(PREFIX)) return null
            return try {
                val bytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(request.substring(PREFIX.length).replace('+', '-').replace('/', '_'))
                val wire = CBOR.decodeFromByteArray<Wire>(bytes)
                if (wire.amount != null && wire.amount <= 0) return null
                CashuRequest(wire.amount, wire.unit?.lowercase() ?: "sat", wire.mints ?: emptyList(), wire.lock != null)
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: IndexOutOfBoundsException) {
                null
            }
        }
    }

    @Serializable
    private class Wire(
        @SerialName("a") val amount: Long? = null,
        @SerialName("u") val unit: String? = null,
        @SerialName("m") val mints: List<String>? = null,
        @SerialName("nut10") val lock: Lock? = null,
    )

    @Serializable
    private class Lock(
        @SerialName("k") val kind: String? = null,
    )
}
