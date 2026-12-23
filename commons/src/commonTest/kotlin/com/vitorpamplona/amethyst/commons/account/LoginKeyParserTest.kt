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
package com.vitorpamplona.amethyst.commons.account

import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LoginKeyParserTest {
    private val keyPair = KeyPair()
    private val privHex = keyPair.privKey!!.toHexKey()
    private val pubHex = keyPair.pubKey.toHexKey()

    @Test
    fun nsecIsAPrivateKey() {
        val parsed = assertIs<ParsedLogin.PrivateKey>(LoginKeyParser.parse(keyPair.privKey!!.toNsec(), bareHexIsPrivateKey = false))
        assertEquals(pubHex, parsed.pubKeyHex)
    }

    @Test
    fun npubIsReadOnly() {
        assertEquals(ParsedLogin.PublicKey(pubHex), LoginKeyParser.parse(keyPair.pubKey.toNpub(), bareHexIsPrivateKey = true))
    }

    @Test
    fun bareHexFollowsTheFrontEnd() {
        assertEquals(pubHex, assertIs<ParsedLogin.PrivateKey>(LoginKeyParser.parse(privHex, bareHexIsPrivateKey = true)).pubKeyHex)
        assertEquals(ParsedLogin.PublicKey(privHex), LoginKeyParser.parse(privHex, bareHexIsPrivateKey = false))
    }

    @Test
    fun ncryptsecNeedsItsPassword() {
        val encrypted = Nip49().encrypt(privHex, "hunter2", logn = 4)
        assertEquals(ParsedLogin.NeedsPassword, LoginKeyParser.parse(encrypted, bareHexIsPrivateKey = false))
        assertIs<ParsedLogin.Invalid>(LoginKeyParser.parse(encrypted, bareHexIsPrivateKey = false, password = "wrong"))
        val parsed = assertIs<ParsedLogin.PrivateKey>(LoginKeyParser.parse(encrypted, bareHexIsPrivateKey = false, password = "hunter2"))
        assertEquals(pubHex, parsed.pubKeyHex)
    }

    @Test
    fun mnemonicDerivesTheNip06Key() {
        // The NIP-06 test vector.
        val words = "leader monkey parrot ring guide accident before fence cannon height naive bean"
        val parsed = assertIs<ParsedLogin.PrivateKey>(LoginKeyParser.parse(words, bareHexIsPrivateKey = false))
        assertEquals("7f7ff03d123792d6ac594bfa67bf6d0c0ab55b6b1fdb6249303fe861f1ccba9a", parsed.privKey.toHexKey())
    }

    @Test
    fun bunkerAndNip05AreLeftToTheirFlows() {
        val uri = "bunker://$pubHex?relay=wss%3A%2F%2Frelay.example.com&secret=abc"
        assertEquals(ParsedLogin.Bunker(uri), LoginKeyParser.parse(uri, bareHexIsPrivateKey = true))
        assertEquals(ParsedLogin.Nip05("bob@example.com"), LoginKeyParser.parse("bob@example.com", bareHexIsPrivateKey = true))
    }

    @Test
    fun garbageIsInvalid() {
        assertIs<ParsedLogin.Invalid>(LoginKeyParser.parse("nsec1notakey", bareHexIsPrivateKey = true))
        assertIs<ParsedLogin.Invalid>(LoginKeyParser.parse("hello", bareHexIsPrivateKey = true))
        assertIs<ParsedLogin.Invalid>(LoginKeyParser.parse("hello", bareHexIsPrivateKey = false))
    }
}
