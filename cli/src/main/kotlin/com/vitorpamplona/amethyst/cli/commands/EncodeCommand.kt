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
import com.vitorpamplona.amethyst.cli.KindInput
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.NamedUser
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.core.isReplaceable
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEmbed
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
 * `encode`). Local and accountless, unless a person is given by name or `--outbox` asks where an
 * author writes: those two open a [Context], anonymous when there is no account.
 *
 *   encode npub|nprofile USER…
 *   encode nsec HEX…
 *   encode note|nevent ID…
 *   encode naddr D… --kind K --pubkey USER
 *   encode nembed EVENT-JSON…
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
        |  encode npub USER…            encode a public key
        |  encode nsec HEX…             encode a private key
        |  encode note ID…              encode an event id
        |  encode nevent ID… [--author USER] [--kind K] [--relay URL[,URL…]] [--outbox[=N]]
        |  encode nprofile USER… [--relay URL[,URL…]] [--outbox[=N]]
        |  encode naddr [D…] --kind K --pubkey USER [--identifier D] [--relay URL[,URL…]] [--outbox[=N]]
        |  encode [JSON…] [--relay URL[,URL…]] [--outbox[=N]]
        |                                an event as its nevent, or naddr when it is addressable
        |                                and has an identifier, with its `r` relays as hints; or
        |                                a pointer: {"id":…}, {"pubkey":…}, {"kind":…,"pubkey":…,
        |                                "identifier":…}, or what `amy --json decode` prints
        |  encode nembed EVENT-JSON…    whole signed events, each as one code; one whose signature is
        |                                wrong is refused
        |
        |  Several values give one result each; `-`, or none where only values are missing, reads
        |  them from stdin, one per line. The flags count for all of them. A value may be JSON too:
        |  `encode nevent '{…}'` asks for the nevent of an addressable event.
        |
        |  USER is an npub, nprofile, hex key, name@domain, bare domain, '~/petname' or alias; a
        |  name is looked up on the network. ID is hex, a note or an nevent, whose own relays,
        |  author and kind are kept. naddr needs an addressable kind (30000-39999) and its
        |  identifier, `--identifier ''` for an empty one; a replaceable kind (0, 3, 10000-19999)
        |  has none. --outbox adds up to N (3 when bare) of the author's own write relays as hints.
        """.trimMargin()

    private const val LONGEST_TYPO = 12
    private val TYPES = listOf("npub", "nsec", "note", "nevent", "nprofile", "naddr", "nembed")

    suspend fun run(
        dataDir: () -> DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(rest, sensitive = true)
        val type = args.positional.firstOrNull()?.takeUnless(RawEventSupport::isJsonOrStdin)
        // A long word is a value without its type, which may be a private key: not repeated.
        val word = if (type != null && type.length > LONGEST_TYPO) "<a ${type.length}-character value>" else type
        if (type != null && type !in TYPES) return Output.error("bad_args", "encode $word (expected ${TYPES.joinToString("|")}, or JSON)")
        val values = if (type == null) args.positional else args.positional.drop(1)

        val hinted = type == null || type in listOf("nevent", "nprofile", "naddr")
        val flags =
            Flags(
                type = type,
                relays = if (hinted) RawEventSupport.relayFlag(args) else emptySet(),
                outbox = if (hinted) args.switchNumber("outbox", OUTBOX_HINTS) else null,
                kind = if (type == null || type == "nevent" || type == "naddr") args.kindFlag() else null,
                author =
                    when (type) {
                        "nevent" -> args.flag("author")
                        "naddr" -> args.flag("pubkey")
                        else -> null
                    },
                identifier = if (type == "naddr") args.flag("identifier") else null,
            )
        args.rejectUnknown()

        return Network(dataDir).use { network ->
            if (type == null) return forEachInput(InputReader.jsonValues(values, "a type (npub|nsec|note|nevent|nprofile|naddr) and its value, or JSON")) { fromJson(it, flags, network) }
            if (type == "nembed") return forEachInput(InputReader.jsonValues(values, "event JSON")) { nembed(it) }
            // An empty identifier given as `''` is one, where an empty line of stdin is nothing.
            if (type == "naddr" && flags.identifier == null && values.singleOrNull() == "") return naddr(flags, "", network)
            if (type == "naddr" && values.isEmpty()) return naddr(flags, null, network)
            if (flags.identifier != null) throw BadArgs("give the identifier once: as an argument or as --identifier")
            forEachInput(InputReader.lines(values, WHAT.getValue(type))) { if (it.startsWith("{")) fromJson(it, flags, network) else fromWord(it, flags, network) }
        }
    }

    /** What the command line says about every value. */
    private class Flags(
        val type: String?,
        val relays: Set<NormalizedRelayUrl>,
        /** `--outbox[=N]`: how many of the author's write relays to add as hints. */
        val outbox: Int?,
        val kind: Int?,
        /** As typed: a name is looked up by the first value that needs it. */
        val author: String?,
        val identifier: String?,
    )

    private val WHAT = mapOf("npub" to "user", "nsec" to "private-key-hex", "note" to "event-id", "nevent" to "event-id", "nprofile" to "user", "naddr" to "identifier")

    private suspend fun fromWord(
        value: String,
        flags: Flags,
        network: Network,
    ): Int =
        when (flags.type) {
            "npub" -> {
                emit("npub", NPub.create(network.user(value).pubKey))
            }

            "nsec" -> {
                emit("nsec", hex32(value).hexToByteArray().toNsec())
            }

            "note" -> {
                emit("note", NNote.create(eventOf(value).id))
            }

            "nevent" -> {
                emit("nevent", nevent(eventOf(value), flags, network))
            }

            "nprofile" -> {
                val user = network.user(value)
                emit("nprofile", NProfile.create(user.pubKey, network.hints(user.pubKey, flags, user.relays)))
            }

            else -> {
                naddr(flags, value, network)
            }
        }

    /** The whole event as a code. It is passed on as the author's own, so its signature has to hold. */
    private fun nembed(json: String): Int {
        val event = parse(json)
        if (!event.verify()) return Output.error("invalid_event", "event id/signature does not verify, so it is not embedded")
        return emit("nembed", NEmbed.create(event))
    }

    private suspend fun nevent(
        event: EventParts,
        flags: Flags,
        network: Network,
    ): String {
        val author = flags.author?.let { network.user(it).pubKey } ?: event.author
        if (flags.author != null && event.author != null && author != event.author) throw BadArgs("--author is not the author this event names")
        if (flags.kind != null && event.kind != null && flags.kind != event.kind) throw BadArgs("--kind ${flags.kind} is not the kind this event names (${event.kind})")
        return NEvent.create(idHex = event.id, author = author, kind = flags.kind ?: event.kind, relays = network.hints(author, flags, event.relays))
    }

    private suspend fun naddr(
        flags: Flags,
        word: String?,
        network: Network,
    ): Int {
        val kind = flags.kind ?: throw BadArgs("missing required flag: --kind")
        val typed = flags.author ?: throw BadArgs("missing required flag: --pubkey")
        val identifier = word ?: flags.identifier
        checkIdentifier(kind, identifier)
        return emit("naddr", naddr(kind, network.user(typed).pubKey, identifier, flags, network))
    }

    private fun checkIdentifier(
        kind: Int,
        identifier: String?,
    ) {
        when {
            kind.isAddressable() -> if (identifier == null) throw BadArgs("kind $kind needs an identifier (--identifier '' for an empty one)")
            kind.isReplaceable() -> if (!identifier.isNullOrEmpty()) throw BadArgs("kind $kind is replaceable and has no identifier")
            else -> throw BadArgs("naddr needs a replaceable or addressable kind, got $kind")
        }
    }

    private suspend fun naddr(
        kind: Int,
        pubKey: HexKey,
        identifier: String?,
        flags: Flags,
        network: Network,
        named: Set<NormalizedRelayUrl> = emptySet(),
    ): String {
        checkIdentifier(kind, identifier)
        return NAddress.create(kind = kind, pubKeyHex = pubKey, dTag = identifier.orEmpty(), relays = network.hints(pubKey, flags, named))
    }

    private class EventParts(
        val id: HexKey,
        val author: HexKey? = null,
        val kind: Int? = null,
        val relays: Set<NormalizedRelayUrl> = emptySet(),
    )

    private fun eventOf(input: String): EventParts =
        when (val code = UserInput.codeOrNull(input)) {
            is NNote -> EventParts(code.hex)
            is NEvent -> EventParts(code.hex, code.author, code.kind, code.relay.toSet())
            is NAddress -> throw BadArgs("an naddr names an address, not one event: it has no id")
            else -> EventParts(hex32(input))
        }

    /**
     * An event or a pointer, told apart by what they have: an event has tags, and of the pointers one with
     * an id is an event's, one with a kind and an author an address, and one with a pubkey alone a
     * profile's. `decode`'s own results say what they are in `type`.
     */
    private suspend fun fromJson(
        json: String,
        flags: Flags,
        network: Network,
    ): Int {
        val fields = CliJson.parseOrNull(json) as? JsonObject ?: throw BadArgs("not a JSON object")
        val code = if ("tags" in fields) eventCode(json, flags, network) else pointerCode(fields, flags, network)
        val type = TYPES.first { code.startsWith("${it}1") }
        // The code itself may be a secret key: only the types are named.
        if (flags.type != null && flags.type != type) throw BadArgs("this JSON is a $type, not a ${flags.type}")
        return emit(type, code)
    }

    private suspend fun eventCode(
        json: String,
        flags: Flags,
        network: Network,
    ): String {
        val event = parse(json)
        val own = event.tags.filter { it.size > 1 && it[0] == "r" && RELAY.containsMatchIn(it[1]) }.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it[1]) }
        hex32(event.id)
        return EventReferences.code(event, network.hints(event.pubKey, flags, own.toSet()), neventAlways = flags.type == "nevent")
    }

    private fun parse(json: String): Event =
        try {
            Event.fromJson(json)
        } catch (e: Exception) {
            throw BadArgs("could not parse event JSON: ${e.message}")
        }

    private suspend fun pointerCode(
        fields: JsonObject,
        flags: Flags,
        network: Network,
    ): String {
        fun text(name: String) = (fields[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

        fun hex(name: String) = text(name)?.let(::hex32)
        val said = text("type")
        val listed = (fields["relays"] as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { url -> url.isString }?.content ?: throw BadArgs("the pointer's relays must be a list of urls") }.orEmpty()
        val relays = listed.mapTo(LinkedHashSet(), RawEventSupport::relayUrl)
        val id = hex("id")
        val author = hex("author") ?: hex("pubkey")
        val kind = fields["kind"]?.takeUnless { it is JsonNull }?.let { KindInput.numberOrNull((it as? JsonPrimitive)?.content.orEmpty()) ?: throw BadArgs("the pointer's kind is not one") }
        val identifier = text("identifier")
        return when {
            said == "nsec" -> (hex("private_key") ?: throw BadArgs("the pointer has no private_key")).hexToByteArray().toNsec()
            said == "note" && id != null -> NNote.create(id)
            said == "npub" && author != null -> NPub.create(author)
            id != null -> nevent(EventParts(id, author, kind, relays), flags, network)
            author != null && (kind ?: flags.kind) != null -> naddr(kind ?: flags.kind!!, author, identifier, flags, network, relays)
            author != null -> NProfile.create(authorPubKeyHex = author, relays = network.hints(author, flags, relays))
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

    /** The account-free [Context] behind names and `--outbox`, opened by the first of them that needs it. */
    private class Network(
        private val dataDir: () -> DataDir,
    ) : AutoCloseable {
        private var opened: Context? = null

        private suspend fun context() = opened ?: Context.openOrAnonymous(dataDir()).also { opened = it }

        suspend fun user(input: String): NamedUser = UserInput.keyOrNull(input) ?: context().requireUser(input)

        /** The relays of the code: `--relay`, the ones its value [named], and with `--outbox` some of the [author]'s own. */
        suspend fun hints(
            author: HexKey?,
            flags: Flags,
            named: Set<NormalizedRelayUrl>,
        ): List<NormalizedRelayUrl> {
            val own = flags.relays + named
            if (flags.outbox == null) return own.toList()
            if (author == null) throw BadArgs("--outbox needs to know the author: add --author")
            return (own + outbox(author, flags.outbox, own)).toList()
        }

        /** Up to [count] of [author]'s write relays beyond the ones [have]. */
        private suspend fun outbox(
            author: HexKey,
            count: Int,
            have: Set<NormalizedRelayUrl>,
        ): Set<NormalizedRelayUrl> {
            val ctx = context()
            ctx.prepare()
            val relays = EventLocator.authorOutbox(NoteSupport.access(ctx), author, OUTBOX_TIMEOUT_MS, hints = have).relays
            if (relays.isEmpty()) Output.warn("no relay list found for ${NPub.create(author)}, so --outbox adds no hints")
            return (relays - have).take(count).toSet()
        }

        override fun close() {
            opened?.close()
        }
    }

    private const val OUTBOX_HINTS = 3
    private const val OUTBOX_TIMEOUT_MS = 8_000L

    private fun emit(
        key: String,
        value: String,
    ): Int {
        Output.emit(mapOf(key to value))
        return 0
    }
}
