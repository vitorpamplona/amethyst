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
package com.vitorpamplona.amethyst.commons.geocaches.actions

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip19Bech32.decodePrivateKeyAsHexOrNull
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import com.vitorpamplona.quartz.nipCCGeocaching.verification.GeocacheVerificationEvent
import com.vitorpamplona.quartz.nipCCGeocaching.verification.GeocacheVerificationValidator
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the code found in a cache turned out to be. */
sealed interface GeocacheProof {
    class Verified(
        val event: GeocacheVerificationEvent,
    ) : GeocacheProof

    data object NotAKey : GeocacheProof

    /** A valid key, but not the one this listing names. */
    data object WrongCache : GeocacheProof
}

/**
 * Turns the private key printed in a cache's box into the kind-7517 proof of having been there.
 *
 * The key is attacker-controlled input from an object in the physical world, so it is parsed
 * before it touches crypto, signs exactly one event through a signer nothing keeps, and is never
 * stored or logged. The proof is checked against the listing before it is handed out: a code from
 * another cache signs perfectly well and is still worthless.
 */
object GeocacheFindProof {
    /**
     * The two forms an owner might print: raw 64-character hex, or an `nsec`; as hex, else null.
     *
     * The length check is explicit because [Hex.isHex64] only validates the alphabet, and the
     * all-zero scalar is rejected because it is not a valid secp256k1 private key.
     */
    fun parseKey(scanned: String?): HexKey? {
        val trimmed = scanned?.trim()?.ifBlank { null } ?: return null
        val hex =
            when {
                trimmed.startsWith("nsec") -> runCatching { decodePrivateKeyAsHexOrNull(trimmed) }.getOrNull()
                trimmed.length == 64 && Hex.isHex64(trimmed) -> trimmed
                else -> null
            } ?: return null

        if (hex.length != 64 || !Hex.isHex64(hex)) return null
        if (hex.all { it == '0' }) return null
        return hex
    }

    /** The proof that [finder] held the key [scanned] of [listing]. */
    suspend fun prove(
        scanned: String?,
        listing: GeocacheListingEvent,
        finder: HexKey,
    ): GeocacheProof {
        val key = parseKey(scanned) ?: return GeocacheProof.NotAKey
        val signed =
            withContext(Dispatchers.Default) {
                runCatchingCancellable {
                    NostrSignerInternal(KeyPair(key.hexToByteArray())).sign(
                        GeocacheVerificationEvent.build(
                            finderPubKey = finder,
                            cache = listing.address(),
                            relayHint = listing.logRelays().firstOrNull(),
                        ),
                    )
                }.getOrNull()
            } ?: return GeocacheProof.NotAKey
        return if (GeocacheVerificationValidator.isValid(signed, listing, finder)) GeocacheProof.Verified(signed) else GeocacheProof.WrongCache
    }
}
