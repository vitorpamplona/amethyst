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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.core.isReplaceable
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyOnlyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.toNsec

/**
 * `amy encode <type> …` — build a NIP-19 entity from raw parts (nak's
 * `encode`). Local, no network, no account.
 *
 *   encode npub <hex>
 *   encode nsec <hex>
 *   encode note <event-id-hex>
 *   encode nevent <event-id-hex> [--author HEX] [--kind N] [--relay URL[,URL…]]
 *   encode nprofile <pubkey-hex> [--relay URL[,URL…]]
 *   encode naddr --kind N --pubkey HEX --identifier D [--relay URL[,URL…]]
 *
 * Thin assembly only: every encoder lives in quartz's NIP-19 entities; this
 * file parses flags and calls them.
 */
object EncodeCommand {
    val USAGE: String =
        """
        |amy encode — build a NIP-19 entity from raw parts (local, no account)
        |
        |  encode npub HEX              encode a public key
        |  encode nsec HEX              encode a private key
        |  encode note ID               encode an event id
        |  encode nevent ID [--author HEX] [--kind N] [--relay URL[,URL…]]
        |  encode nprofile HEX [--relay URL[,URL…]]
        |  encode naddr [D] --kind N --pubkey HEX [--identifier D] [--relay URL[,URL…]]
        |
        |  --author and --pubkey also take an npub or nprofile. naddr needs an addressable kind
        |  (30000-39999) and its identifier, `--identifier ''` for an empty one; a replaceable
        |  kind (0, 3, 10000-19999) has none.
        """.trimMargin()

    fun run(rest: Array<String>): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        if (rest.isEmpty()) return Output.error("bad_args", "encode <npub|nsec|note|nevent|nprofile|naddr> …")
        val args = Args(rest, sensitive = true)
        val type = args.positional(0, "type")

        return when (type) {
            "npub" -> {
                emit("npub", NPub.create(onlyHex(args, "pubkey-hex")))
            }

            "nsec" -> {
                emit("nsec", onlyHex(args, "private-key-hex").hexToByteArray().toNsec())
            }

            "note" -> {
                emit("note", NNote.create(onlyHex(args, "event-id-hex")))
            }

            "nevent" -> {
                val author = pubkeyFlag(args, "author")
                val kind = args.kindFlag()
                val relays = RawEventSupport.relayFlag(args).toList()
                emit("nevent", NEvent.create(idHex = onlyHex(args, "event-id-hex"), author = author, kind = kind, relays = relays))
            }

            "nprofile" -> {
                val relays = RawEventSupport.relayFlag(args).toList()
                emit("nprofile", NProfile.create(authorPubKeyHex = onlyHex(args, "pubkey-hex"), relays = relays))
            }

            "naddr" -> {
                naddr(args)
            }

            else -> {
                Output.error("bad_args", "encode $type (expected npub|nsec|note|nevent|nprofile|naddr)")
            }
        }
    }

    private fun naddr(args: Args): Int {
        val kind = args.kindFlag() ?: throw BadArgs("missing required flag: --kind")
        val pubKey = pubkeyFlag(args, "pubkey") ?: throw BadArgs("missing required flag: --pubkey")
        val relays = RawEventSupport.relayFlag(args).toList()
        val word = args.positionalOrNull(1)
        val flag = args.flag("identifier")
        args.rejectUnknown()
        if (word != null && flag != null) throw BadArgs("give the identifier once: as an argument or as --identifier")
        val identifier = word ?: flag
        when {
            kind.isAddressable() -> if (identifier == null) throw BadArgs("kind $kind needs an identifier (--identifier '' for an empty one)")
            kind.isReplaceable() -> if (!identifier.isNullOrEmpty()) throw BadArgs("kind $kind is replaceable and has no identifier")
            else -> throw BadArgs("naddr needs a replaceable or addressable kind, got $kind")
        }
        return emit("naddr", NAddress.create(kind = kind, pubKeyHex = pubKey, dTag = identifier.orEmpty(), relays = relays))
    }

    /** The one value of a form that takes just that, once its flags are read. */
    private fun onlyHex(
        args: Args,
        name: String,
    ): String {
        val value = hex32(args.positional(1, name))
        args.rejectUnknown()
        return value
    }

    /** Validate a 64-char hex key/id; bare-hex only — bech32 inputs go through `decode` first. Never echoed: it may be a secret. */
    private fun hex32(value: String): String {
        val v = value.trim().lowercase()
        if (v.length != 64 || !v.all { it in "0123456789abcdef" }) throw BadArgs("expected 64-char hex, got ${value.length} characters")
        return v
    }

    private fun pubkeyFlag(
        args: Args,
        name: String,
    ): String? =
        args.flag(name)?.let { raw ->
            decodePublicKeyOnlyAsHexOrNull(raw.trim()) ?: throw BadArgs("--$name expects an npub, nprofile or 64-char hex")
        }

    private fun emit(
        key: String,
        value: String,
    ): Int {
        Output.emit(mapOf(key to value))
        return 0
    }
}
