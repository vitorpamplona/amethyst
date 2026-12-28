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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.devtools.Nip19Encoding
import com.vitorpamplona.amethyst.commons.devtools.Nip19Inspection
import com.vitorpamplona.amethyst.commons.devtools.Nip19Inspector
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEmbed
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.entities.NRelay
import com.vitorpamplona.quartz.nip19Bech32.entities.NSec

/**
 * `amy decode <bech32>` — turn a NIP-19 / NIP-21 entity into its structured
 * parts (nak's `decode`). Local, no network, no account. Accepts an optional
 * `nostr:` prefix. A `name@domain` or bare domain is looked up instead: the only
 * input that uses the network.
 *
 * Thin assembly only: all parsing lives in quartz's [Nip19Parser]; this file
 * just maps the parsed entity onto amy's result-map output contract.
 */
object DecodeCommand {
    val USAGE: String =
        """
        |NIP-19 / NIP-21 decoding (no account, and no network but for names):
        |  decode [ENTITY…]    decode NIP-19/21 entities (npub|nsec|note|nevent|nprofile|naddr|
        |                       nrelay|nembed) to their structured parts; accepts a `nostr:` prefix.
        |                       Without one (or with `-`) reads stdin, one per line. Several give one
        |                       result each; a bad one is an error with its input_index and exit 1.
        |                       `encodings` holds the other ways to write it. Bare 64-hex could be a
        |                       key or an id: it answers every reading.
        |                       A name@domain or bare domain gives the pubkey and relays its nostr.json
        |                       lists, asked over the network.
        |    [--pubkey | --id]  print only that field, bare: for use in $(…)
        """.trimMargin()

    suspend fun run(
        dataDir: () -> DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(rest, sensitive = true, booleanFlags = setOf("pubkey", "id"))
        val wantsPubKey = args.bool("pubkey")
        val wantsId = args.bool("id")
        if (wantsPubKey && wantsId) throw BadArgs("--pubkey and --id each print one field: use one")
        val inputs = InputReader.lines(args, "entity")
        args.rejectUnknown()
        return forEachInput(inputs) { entity ->
            val result = decode(entity.trim()) ?: lookUp(dataDir, entity.trim())
            when {
                // A nevent calls its person the author.
                wantsPubKey -> Output.field("pubkey", result["pubkey"] ?: result["author"] ?: throw BadArgs("this ${result["type"]} names no person"))

                wantsId -> Output.field("id", result["id"] ?: throw BadArgs("this ${result["type"]} has no event id"))

                else -> Output.emit(result)
            }
            0
        }
    }

    private suspend fun lookUp(
        dataDir: () -> DataDir,
        input: String,
    ): Map<String, Any?> {
        val id =
            Nip05Id.parseLenient(input.removePrefix("@"))
                ?: throw BadArgs("not a recognized NIP-19 entity (npub, nsec, note, nevent, nprofile, naddr, nrelay, nembed) or name@domain")
        val user = Context.openOrAnonymous(dataDir()).use { ctx -> UserInput.lookUp(id, ctx.nip05Client) }
        return mapOf("type" to "nip05", "identifier" to "${id.name}@${id.domain}", "pubkey" to user.pubKey, "relays" to user.relays.map { it.url })
    }

    /** The parts of a NIP-19 code and what else it is written as, or null when [input] is none. */
    private fun decode(input: String): Map<String, Any?>? {
        // The app's converter, which also gives every reading of bare hex.
        val inspection = Nip19Inspector.inspect(input)
        if (inspection is Nip19Inspection.RawHex) return mapOf("type" to "hex", "hex" to inspection.hex, "encodings" to encodings(inspection.encodings))
        val parts = parts(input) ?: return null
        return parts + ("encodings" to encodings((inspection as? Nip19Inspection.Decoded)?.encodings.orEmpty()))
    }

    private fun parts(input: String): Map<String, Any?>? {
        val entity = Nip19Parser.uriToRoute(input)?.entity ?: return null

        return when (entity) {
            is NPub -> {
                mapOf("type" to "npub", "pubkey" to entity.hex)
            }

            is NSec -> {
                mapOf("type" to "nsec", "private_key" to entity.hex, "pubkey" to entity.toPubKeyHex())
            }

            is NNote -> {
                mapOf("type" to "note", "id" to entity.hex)
            }

            is NProfile -> {
                mapOf(
                    "type" to "nprofile",
                    "pubkey" to entity.hex,
                    "relays" to entity.relay.map { it.url },
                )
            }

            is NEvent -> {
                mapOf(
                    "type" to "nevent",
                    "id" to entity.hex,
                    "author" to entity.author,
                    "kind" to entity.kind,
                    "relays" to entity.relay.map { it.url },
                )
            }

            is NAddress -> {
                mapOf(
                    "type" to "naddr",
                    "kind" to entity.kind,
                    "pubkey" to entity.author,
                    "identifier" to entity.dTag,
                    "relays" to entity.relay.map { it.url },
                )
            }

            is NRelay -> {
                mapOf("type" to "nrelay", "relays" to entity.relay)
            }

            is NEmbed -> {
                mapOf("type" to "nembed", "event" to CliJson.parse(entity.event.toJson()))
            }

            else -> {
                throw BadArgs("unsupported entity type")
            }
        }
    }

    private fun encodings(all: List<Nip19Encoding>): Map<String, String> = all.associate { it.prefix to it.value }
}
