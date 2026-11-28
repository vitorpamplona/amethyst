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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent

/**
 * Passes everything to [inner], counting what reaches [sign], and refuses as a NIP-46 bunker or a
 * NIP-55 app would: every NIP-44 decryption while [refuseDecrypt], and every signature of a kind in
 * [refuseSignKinds]. A refusal must not reach a sign at all: with those signers every sign is a
 * prompt or a round trip.
 */
internal class RefusingSigner(
    val inner: NostrSigner,
    var refuseDecrypt: Boolean = false,
    var refuseSignKinds: Set<Int> = emptySet(),
) : NostrSigner(inner.pubKey) {
    var signed = 0

    override fun isWriteable() = true

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        if (kind in refuseSignKinds) throw SignerExceptions.ManuallyUnauthorizedException("the user refused to sign kind $kind")
        signed++
        return inner.sign(createdAt, kind, tags, content)
    }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip04Encrypt(plaintext, toPublicKey)

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ) = inner.nip04Decrypt(ciphertext, fromPublicKey)

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip44Encrypt(plaintext, toPublicKey)

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String {
        if (refuseDecrypt) throw SignerExceptions.ManuallyUnauthorizedException("the user refused to decrypt")
        return inner.nip44Decrypt(ciphertext, fromPublicKey)
    }

    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

    override suspend fun deriveKey(nonce: HexKey) = inner.deriveKey(nonce)

    override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

    override fun hasForegroundSupport() = false
}
