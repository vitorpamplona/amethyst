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
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.core.isReplaceable
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyOnlyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * `amy encode <type> …`: build a NIP-19 entity from raw parts (nak's
 * `encode`). Local, no network, no account.
 *
 *   encode npub|nsec|note <hex>…
 *   encode nevent <event-id-hex>… [--author HEX] [--kind N] [--relay URL[,URL…]]
 *   encode nprofile <pubkey-hex>… [--relay URL[,URL…]]
 *   encode naddr <d>… --kind N --pubkey HEX [--relay URL[,URL…]]
 *   encode [JSON…]
 *
 * Every form takes several values, or `-` for one per line of stdin, and gives one result each. JSON is
 * an event, a pointer, or what `decode` prints, so `decode | encode` gives the code back.
 *
 * Thin assembly only: every encoder lives in quartz's NIP-19 entities; this
 * file parses flags and calls them.
 */
object EncodeCommand {
    val USAGE: String =
        """
        |amy encode — build a NIP-19 entity from raw parts (local, no account)
        |
        |  encode npub HEX…             encode a public key
        |  encode nsec HEX…             encode a private key
        |  encode note ID…              encode an event id
        |  encode nevent ID… [--author HEX] [--kind N] [--relay URL[,URL…]]
        |  encode nprofile HEX… [--relay URL[,URL…]]
        |  encode naddr [D…] --kind N --pubkey HEX [--identifier D] [--relay URL[,URL…]]
        |  encode [JSON…] [--relay URL[,URL…]]
        |                                an event as its nevent, or naddr when it is addressable
        |                                and has an identifier, with its `r` relays as hints; or
        |                                a pointer: {"id":…}, {"pubkey":…}, {"kind":…,"pubkey":…,
        |                                "identifier":…}, or what `amy --json decode` prints
        |
        |  Several values give one result each; `-`, or none where only values are missing, reads
        |  them from stdin, one per line. The flags count for all of them. A value may be JSON too:
        |  `encode nevent '{…}'` asks for the nevent of an addressable event.
        |
        |  --author and --pubkey also take an npub or nprofile. naddr needs an addressable kind
        |  (30000-39999) and its identifier, `--identifier ''` for an empty one; a replaceable
        |  kind (0, 3, 10000-19999) has none.
        """.trimMargin()

    private const val LONGEST_TYPO = 12
    private val TYPES = listOf("npub", "nsec", "note", "nevent", "nprofile", "naddr")

    suspend fun run(rest: Array<String>): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(rest, sensitive = true)
        val type = args.positional.firstOrNull()?.takeUnless(RawEventSupport::isJsonOrStdin)
        // A long word is a value without its type, which may be a private key: not repeated.
        val word = if (type != null && type.length > LONGEST_TYPO) "<a ${type.length}-character value>" else type
        if (type != null && type !in TYPES) return Output.error("bad_args", "encode $word (expected npub|nsec|note|nevent|nprofile|naddr, or JSON)")
        val values = if (type == null) args.positional else args.positional.drop(1)

        val hints = type == null || type in listOf("nevent", "nprofile", "naddr")
        val flags =
            Flags(
                type = type,
                relays = if (hints) RawEventSupport.relayFlag(args).toList() else emptyList(),
                kind = if (type == null || type == "nevent" || type == "naddr") args.kindFlag() else null,
                author =
                    if (type == "nevent") {
                        pubkeyFlag(args, "author")
                    } else if (type == "naddr") {
                        pubkeyFlag(args, "pubkey")
                    } else {
                        null
                    },
                identifier = if (type == "naddr") args.flag("identifier") else null,
            )
        args.rejectUnknown()

        if (type == null) return forEachInput(InputReader.jsonValues(values, "a type (npub|nsec|note|nevent|nprofile|naddr) and its value, or JSON")) { fromJson(it, flags) }
        // An empty identifier given as `''` is one, where an empty line of stdin is nothing.
        if (type == "naddr" && flags.identifier == null && values.singleOrNull() == "") return naddr(flags, "")
        if (type == "naddr" && values.isEmpty()) return naddr(flags, null)
        if (flags.identifier != null) throw BadArgs("give the identifier once: as an argument or as --identifier")
        return forEachInput(InputReader.lines(values, WHAT.getValue(type))) { if (it.startsWith("{")) fromJson(it, flags) else fromWord(it, flags) }
    }

    /** What the command line says about every value. */
    private class Flags(
        val type: String?,
        val relays: List<NormalizedRelayUrl>,
        val kind: Int?,
        val author: String?,
        val identifier: String?,
    )

    private val WHAT = mapOf("npub" to "pubkey-hex", "nsec" to "private-key-hex", "note" to "event-id-hex", "nevent" to "event-id-hex", "nprofile" to "pubkey-hex", "naddr" to "identifier")

    private fun fromWord(
        value: String,
        flags: Flags,
    ): Int =
        when (flags.type) {
            "npub" -> emit("npub", NPub.create(hex32(value)))
            "nsec" -> emit("nsec", hex32(value).hexToByteArray().toNsec())
            "note" -> emit("note", NNote.create(hex32(value)))
            "nevent" -> emit("nevent", NEvent.create(idHex = hex32(value), author = flags.author, kind = flags.kind, relays = flags.relays))
            "nprofile" -> emit("nprofile", NProfile.create(authorPubKeyHex = hex32(value), relays = flags.relays))
            else -> naddr(flags, value)
        }

    private fun naddr(
        flags: Flags,
        word: String?,
    ): Int {
        val kind = flags.kind ?: throw BadArgs("missing required flag: --kind")
        val pubKey = flags.author ?: throw BadArgs("missing required flag: --pubkey")
        return emit("naddr", address(kind, pubKey, word ?: flags.identifier, flags.relays))
    }

    private fun address(
        kind: Int,
        pubKey: String,
        identifier: String?,
        relays: List<NormalizedRelayUrl>,
    ): String {
        when {
            kind.isAddressable() -> if (identifier == null) throw BadArgs("kind $kind needs an identifier (--identifier '' for an empty one)")
            kind.isReplaceable() -> if (!identifier.isNullOrEmpty()) throw BadArgs("kind $kind is replaceable and has no identifier")
            else -> throw BadArgs("naddr needs a replaceable or addressable kind, got $kind")
        }
        return NAddress.create(kind = kind, pubKeyHex = pubKey, dTag = identifier.orEmpty(), relays = relays)
    }

    /**
     * An event or a pointer, told apart by what they have: an event has tags, and of the pointers one with
     * an id is an event's, one with a kind and an author an address, and one with a pubkey alone a
     * profile's. `decode`'s own results say what they are in `type`.
     */
    private fun fromJson(
        json: String,
        flags: Flags,
    ): Int {
        val fields = CliJson.parseOrNull(json) as? JsonObject ?: throw BadArgs("not a JSON object")
        val code = if ("tags" in fields) eventCode(json, flags) else pointerCode(fields, flags)
        val type = TYPES.first { code.startsWith("${it}1") }
        // The code itself may be a secret key: only the types are named.
        if (flags.type != null && flags.type != type) throw BadArgs("this JSON is a $type, not a ${flags.type}")
        return emit(type, code)
    }

    private fun eventCode(
        json: String,
        flags: Flags,
    ): String {
        val event =
            try {
                Event.fromJson(json)
            } catch (e: Exception) {
                throw BadArgs("could not parse event JSON: ${e.message}")
            }
        val own = event.tags.filter { it.size > 1 && it[0] == "r" && RELAY.containsMatchIn(it[1]) }.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it[1]) }
        hex32(event.id)
        return EventReferences.code(event, (flags.relays + own).distinct(), neventAlways = flags.type == "nevent")
    }

    private fun pointerCode(
        fields: JsonObject,
        flags: Flags,
    ): String {
        fun text(name: String) = (fields[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

        fun hex(name: String) = text(name)?.let(::hex32)
        val said = text("type")
        val listed = (fields["relays"] as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { url -> url.isString }?.content ?: throw BadArgs("the pointer's relays must be a list of urls") }.orEmpty()
        val relays = (flags.relays + listed.map(RawEventSupport::relayUrl)).distinct()
        val id = hex("id")
        val author = hex("author") ?: hex("pubkey")
        val kind = fields["kind"]?.takeUnless { it is JsonNull }?.let { Args.kindOrNull((it as? JsonPrimitive)?.content.orEmpty()) ?: throw BadArgs("the pointer's kind is not one") } ?: flags.kind
        val identifier = text("identifier")
        return when {
            said == "nsec" -> (hex("private_key") ?: throw BadArgs("the pointer has no private_key")).hexToByteArray().toNsec()
            said == "note" && id != null -> NNote.create(id)
            said == "npub" && author != null -> NPub.create(author)
            id != null -> NEvent.create(idHex = id, author = author ?: flags.author, kind = kind, relays = relays)
            author != null && kind != null -> address(kind, author, identifier, relays)
            author != null -> NProfile.create(authorPubKeyHex = author, relays = relays)
            else -> throw BadArgs("neither an event nor a pointer: it has no tags, id or pubkey")
        }
    }

    private val RELAY = Regex("^wss?://", RegexOption.IGNORE_CASE)

    /** Validate a 64-char hex key/id; bare-hex only, as bech32 inputs go through `decode` first. Never echoed: it may be a secret. */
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
