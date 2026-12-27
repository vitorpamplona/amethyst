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
package com.vitorpamplona.amethyst.commons.model.nip46Signer

import com.vitorpamplona.crypto.kdf.Hkdf
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.Secp256k1Instance

/**
 * The transport key of a signer that keeps no state (`amy --sec KEY bunker`): always the same for the
 * same account key, so its address outlives a run, and nobody without that key can tell which account it
 * belongs to. An account that keeps state has a random one instead, which can be rotated.
 */
object DerivedTransportKey {
    /** Changing either changes the address of every signer that relies on this. */
    private val SALT = "amethyst-nip46-transport".encodeToByteArray()
    private const val INFO = "v1:"

    fun of(accountPrivKey: ByteArray): HexKey {
        val hkdf = Hkdf()
        val prk = hkdf.extract(accountPrivKey, SALT)
        // One in 2^128 outputs is no secp256k1 key.
        return generateSequence(0) { it + 1 }
            .map { hkdf.expand(prk, "$INFO$it".encodeToByteArray(), 32) }
            .first(Secp256k1Instance::isPrivateKeyValid)
            .toHexKey()
    }
}
