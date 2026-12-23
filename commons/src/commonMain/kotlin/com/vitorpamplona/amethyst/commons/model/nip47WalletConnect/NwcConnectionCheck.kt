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
package com.vitorpamplona.amethyst.commons.model.nip47WalletConnect

import com.vitorpamplona.quartz.nip44Encryption.Nip44
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.utils.Hex
import kotlin.coroutines.cancellation.CancellationException

/**
 * Validates a `nostr+walletconnect://` connection string before it is stored, for the app's
 * add-wallet screen and `amy nwc add`. [Nip47WalletConnect.parse] already demands a relay and a
 * decodable pubkey; this also demands a 64-hex secret and proves the pair usable by deriving
 * the NIP-44 conversation key, so a pubkey that is not a curve point fails here instead of at
 * the first request.
 */
object NwcConnectionCheck {
    sealed interface Result {
        data class Valid(
            val uri: Nip47WalletConnect.Nip47URINorm,
        ) : Result

        data class Invalid(
            val reason: Reason,
            val message: String,
        ) : Result
    }

    enum class Reason { NOT_A_CONNECTION, BAD_PUBKEY, NO_RELAY, NO_SECRET, BAD_SECRET }

    fun check(raw: String): Result {
        val uri =
            try {
                Nip47WalletConnect.parse(raw.trim())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val message = e.message ?: "Invalid NWC connection URI"
                val reason =
                    when {
                        message.contains("Pubkey", ignoreCase = true) || message.contains("Hostname") -> Reason.BAD_PUBKEY
                        message.contains("Relay", ignoreCase = true) -> Reason.NO_RELAY
                        else -> Reason.NOT_A_CONNECTION
                    }
                return Result.Invalid(reason, message)
            }
        if (!Hex.isHexKey(uri.pubKeyHex)) return Result.Invalid(Reason.BAD_PUBKEY, "The wallet pubkey is not a 64-character hex key")
        val secret = uri.secret
        if (secret.isNullOrBlank()) return Result.Invalid(Reason.NO_SECRET, "The connection string has no secret")
        if (!Hex.isHexKey(secret)) return Result.Invalid(Reason.BAD_SECRET, "The connection secret is not a 64-character hex key")
        try {
            Nip44.v2.computeConversationKey(Hex.decode(secret), Hex.decode(uri.pubKeyHex))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return Result.Invalid(Reason.BAD_PUBKEY, "The wallet pubkey is not a valid Nostr key")
        }
        return Result.Valid(uri)
    }
}
