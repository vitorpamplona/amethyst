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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyOnlyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEmbed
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
        |  encode npub HEX|NPROFILE     encode a public key (nprofile drops its relays)
        |  encode nsec HEX              encode a private key
        |  encode note ID               encode an event id
        |  encode nevent ID [--author HEX] [--kind N] [--relay URL[,URL…]]
        |  encode nprofile HEX [--relay URL[,URL…]]
        |  encode naddr --kind N --pubkey HEX --identifier D [--relay URL[,URL…]]
        |  encode nembed EVENT-JSON|-   a whole signed event as one code
        |      HEX, --author and --pubkey also take an npub or nprofile.
        """.trimMargin()

    fun run(rest: Array<String>): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        if (rest.isEmpty()) return Output.error("bad_args", "encode <$TYPES> …")
        val type = rest[0]
        val args = Args(rest.drop(1).toTypedArray())
        // Each entity carries its own parts: a flag another one takes would be dropped in silence.
        val allowed = FLAGS[type] ?: return Output.error("bad_args", "encode $type (expected $TYPES)")
        allowed.forEach { require(args.flag(it) != null || it !in args.booleans) { "--$it needs a value" } }
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(if (type == "naddr") 0 else 1)

        return when (type) {
            "npub" -> {
                emit("npub", NPub.create(pubKey(args.positional(0, "pubkey"))))
            }

            "nsec" -> {
                emit("nsec", hex32(args.positional(0, "private-key-hex"), secret = true).hexToByteArray().toNsec())
            }

            "note" -> {
                emit("note", NNote.create(hex32(args.positional(0, "event-id-hex"))))
            }

            "nevent" -> {
                emit(
                    "nevent",
                    NEvent.create(
                        idHex = hex32(args.positional(0, "event-id-hex")),
                        author = args.flag("author")?.let(::pubKey),
                        kind = args.flag("kind")?.let(::kind),
                        relays = relays(args),
                    ),
                )
            }

            "nprofile" -> {
                emit(
                    "nprofile",
                    NProfile.create(
                        authorPubKeyHex = pubKey(args.positional(0, "pubkey")),
                        relays = relays(args),
                    ),
                )
            }

            "naddr" -> {
                emit(
                    "naddr",
                    NAddress.create(
                        kind = kind(args.requireFlag("kind")),
                        pubKeyHex = pubKey(args.requireFlag("pubkey")),
                        // Required even when empty: an address without its `d` names another event.
                        dTag = args.requireFlag("identifier"),
                        relays = relays(args),
                    ),
                )
            }

            else -> {
                val json = args.positional(0, "event-json").let { if (it == "-") System.`in`.readBytes().decodeToString() else it }
                val event =
                    try {
                        Event.fromJson(json.trim())
                    } catch (e: Exception) {
                        return Output.error("bad_args", "could not parse event JSON: ${e.message}")
                    }
                if (!event.verify()) return Output.error("invalid_event", "event id/signature does not verify — refusing to embed it")
                emit("nembed", NEmbed.create(event))
            }
        }
    }

    private const val TYPES = "npub|nsec|note|nevent|nprofile|naddr|nembed"

    private val FLAGS =
        mapOf(
            "npub" to emptyList(),
            "nsec" to emptyList(),
            "note" to emptyList(),
            "nevent" to listOf("author", "kind", "relay"),
            "nprofile" to listOf("relay"),
            "naddr" to listOf("kind", "pubkey", "identifier", "relay"),
            "nembed" to emptyList(),
        )

    /** A public key as hex, npub or nprofile. */
    private fun pubKey(value: String): String = decodePublicKeyOnlyAsHexOrNull(value.trim()) ?: throw IllegalArgumentException("expected a public key (64-hex, npub or nprofile), got '$value'")

    private fun kind(value: String): Int = value.trim().toIntOrNull()?.takeIf { it >= 0 } ?: throw IllegalArgumentException("--kind must be a number, got '$value'")

    /** Validate a 64-char hex key/id; bare-hex only — bech32 inputs go through `decode` first. */
    private fun hex32(
        value: String,
        secret: Boolean = false,
    ): String {
        val v = value.trim().lowercase()
        require(v.length == 64 && v.all { it in "0123456789abcdef" }) {
            // A mistyped private key is still most of one: never printed back.
            if (secret) "expected a 64-char hex private key" else "expected 64-char hex, got '$value'"
        }
        return v
    }

    private fun relays(args: Args): List<NormalizedRelayUrl> = RawEventSupport.relayFlag(args).toList()

    private fun emit(
        key: String,
        value: String,
    ): Int {
        Output.emit(mapOf(key to value))
        return 0
    }
}
