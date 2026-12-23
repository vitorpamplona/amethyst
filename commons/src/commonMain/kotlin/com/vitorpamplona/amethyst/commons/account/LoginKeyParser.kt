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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip06KeyDerivation.Nip06
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.decodePrivateKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import com.vitorpamplona.quartz.utils.Hex

/** What a login form's text is, before anything touches the network. See [LoginKeyParser]. */
sealed interface ParsedLogin {
    /** A `bunker://` address: log in through that NIP-46 signer. */
    data class Bunker(
        val uri: String,
    ) : ParsedLogin

    /** A key this device will hold: an nsec, a decrypted ncryptsec, a NIP-06 mnemonic or a hex private key. */
    class PrivateKey(
        val privKey: ByteArray,
    ) : ParsedLogin {
        val pubKeyHex: HexKey get() = KeyPair(privKey = privKey).pubKey.toHexKey()
    }

    /** A read-only account: an npub, an nprofile, or a bare hex key read as public. */
    data class PublicKey(
        val pubKeyHex: HexKey,
    ) : ParsedLogin

    /** A `name@domain` address, which needs a NIP-05 lookup (and may name a signer). */
    data class Nip05(
        val address: String,
    ) : ParsedLogin

    /** An `ncryptsec`, which needs its password. */
    data object NeedsPassword : ParsedLogin

    /** Not a login; [reason] says why, for the log. */
    data class Invalid(
        val reason: String,
    ) : ParsedLogin
}

/**
 * Reads the text of a login form (the app's login screen, `amy login`) as a [ParsedLogin], with no
 * network: the forms every front end accepts, in the same order, so they cannot drift.
 *
 * The one choice a front end makes is [bareHexIsPrivateKey]: the app reads 64 bare hex characters
 * as a private key (its login screen asks for a key), amy as a public key unless `--private` is
 * given (a bare hex on a command line is usually someone's pubkey).
 */
object LoginKeyParser {
    private const val BUNKER_URI_PREFIX = "bunker://"
    private const val NCRYPTSEC_PREFIX = "ncryptsec"
    private const val NSEC_PREFIX = "nsec"

    fun parse(
        key: String,
        bareHexIsPrivateKey: Boolean,
        password: String? = null,
    ): ParsedLogin {
        if (key.startsWith(BUNKER_URI_PREFIX)) {
            return if (NostrConnectURI.parseBunker(key) != null) ParsedLogin.Bunker(key) else ParsedLogin.Invalid("Invalid bunker address")
        }

        if (key.startsWith(NCRYPTSEC_PREFIX)) {
            if (password.isNullOrEmpty()) return ParsedLogin.NeedsPassword
            val privHex =
                try {
                    Nip49().decrypt(key, password)
                } catch (e: Exception) {
                    return ParsedLogin.Invalid("Could not decrypt key with provided password: ${e::class.simpleName}")
                }
            return privateKeyOf(privHex)
        }

        if (key.startsWith(NSEC_PREFIX)) {
            val privHex = decodePrivateKeyAsHexOrNull(key) ?: return ParsedLogin.Invalid("Invalid nsec key")
            return privateKeyOf(privHex)
        }

        if (key.contains(" ") && Nip06().isValidMnemonic(key)) {
            return ParsedLogin.PrivateKey(Nip06().privateKeyFromMnemonic(key))
        }

        when (val entity = Nip19Parser.uriToRoute(key)?.entity) {
            is NPub -> {
                return ParsedLogin.PublicKey(entity.hex)
            }

            is NProfile -> {
                return ParsedLogin.PublicKey(entity.hex)
            }

            null -> {}

            // A note, an event, a relay or an address is not an account.
            else -> {
                return ParsedLogin.Invalid("Not an account: ${entity::class.simpleName}")
            }
        }

        if (Nip05Id.parse(key) != null) return ParsedLogin.Nip05(key)

        return if (bareHexIsPrivateKey) {
            privateKeyOf(key)
        } else if (key.length == 64 && isHex(key)) {
            ParsedLogin.PublicKey(key.lowercase())
        } else {
            ParsedLogin.Invalid("Not a key")
        }
    }

    private fun isHex(s: String) = s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    private fun privateKeyOf(hex: String): ParsedLogin =
        try {
            val bytes = Hex.decode(hex)
            // KeyPair checks the length and the curve; a bad key fails here, not at the first signature.
            KeyPair(privKey = bytes)
            ParsedLogin.PrivateKey(bytes)
        } catch (e: Exception) {
            ParsedLogin.Invalid("Not a key: ${e::class.simpleName}")
        }
}
