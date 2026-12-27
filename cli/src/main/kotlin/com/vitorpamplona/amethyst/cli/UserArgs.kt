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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyOnlyAsHexOrNull

/**
 * People named on the command line. An npub, nprofile or hex pubkey says who it is by itself, so it
 * is read without an account, a store or the network; only an alias or a NIP-05 name needs those.
 */
object UserArgs {
    /**
     * [inputs] as pubkeys, in order. [context] is opened at most once, and only for a name that must
     * be looked up. A private key is refused, and never repeated in the error.
     */
    suspend fun resolve(
        inputs: List<String>,
        context: () -> Context,
    ): List<HexKey> {
        val local =
            inputs.map { input ->
                if (isPrivateKey(input)) throw BadArgs("that is a private key (nsec): name people by npub, nprofile, hex, alias or NIP-05")
                decodePublicKeyOnlyAsHexOrNull(input.trim())
            }
        if (null !in local) return local.filterNotNull()
        return context().use { ctx -> inputs.mapIndexed { i, input -> local[i] ?: ctx.requireUserHex(input) } }
    }

    private fun isPrivateKey(input: String) =
        input
            .trim()
            .lowercase()
            .removePrefix("nostr:")
            .startsWith("nsec1")
}
