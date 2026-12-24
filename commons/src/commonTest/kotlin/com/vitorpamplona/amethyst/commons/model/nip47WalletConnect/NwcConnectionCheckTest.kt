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

import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcConnectionCheck.Reason
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcConnectionCheck.Result
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class NwcConnectionCheckTest {
    private val wallet = KeyPair().pubKey.toHexKey()
    private val secret = KeyPair().privKey!!.toHexKey()
    private val relay = "wss%3A%2F%2Frelay.example.com"

    private fun reason(raw: String) = assertIs<Result.Invalid>(NwcConnectionCheck.check(raw)).reason

    @Test
    fun acceptsAWorkingConnection() {
        val ok = assertIs<Result.Valid>(NwcConnectionCheck.check("  nostr+walletconnect://$wallet?relay=$relay&secret=$secret  "))
        assertEquals(wallet, ok.uri.pubKeyHex)
        assertEquals(secret, ok.uri.secret)
    }

    @Test
    fun rejectsWhatCannotWork() {
        assertEquals(Reason.NOT_A_CONNECTION, reason("https://example.com/$wallet"))
        assertEquals(Reason.BAD_PUBKEY, reason("nostr+walletconnect://abcd?relay=$relay&secret=$secret"))
        assertEquals(Reason.NO_RELAY, reason("nostr+walletconnect://$wallet?secret=$secret"))
        assertEquals(Reason.NO_SECRET, reason("nostr+walletconnect://$wallet?relay=$relay"))
        assertEquals(Reason.BAD_SECRET, reason("nostr+walletconnect://$wallet?relay=$relay&secret=xyz"))
    }

    @Test
    fun rejectsAHexPubkeyThatIsNoCurvePoint() {
        // 64 hex digits but above the field prime: no secp256k1 point has this x.
        assertEquals(Reason.BAD_PUBKEY, reason("nostr+walletconnect://${"f".repeat(64)}?relay=$relay&secret=$secret"))
    }
}
