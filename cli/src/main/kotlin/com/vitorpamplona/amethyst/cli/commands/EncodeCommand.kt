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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.NamedUser
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.core.isReplaceable
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.toNsec

/**
 * `amy encode …` — build NIP-19 bech32 entities from raw parts (the inverse
 * of `amy decode`; nak's `encode`). Local and accountless, unless a person is
 * given by name or `--outbox` asks where an author writes: those two open a
 * [Context], anonymous when there is no account.
 *
 * Thin assembly only: every encoder lives in quartz's NIP-19 entities; this
 * file parses flags and calls them.
 */
object EncodeCommand {
    val USAGE: String =
        """
        |amy encode — build a NIP-19 entity from raw parts (local, no account)
        |
        |  encode npub USER             encode a public key
        |  encode nsec HEX              encode a private key
        |  encode note ID               encode an event id
        |  encode nevent ID [--author USER] [--kind K] [--relay URL[,URL…]] [--outbox[=N]]
        |  encode nprofile USER [--relay URL[,URL…]] [--outbox[=N]]
        |  encode naddr [D] --kind K --pubkey USER [--identifier D] [--relay URL[,URL…]] [--outbox[=N]]
        |
        |  USER is an npub, nprofile, hex key, name@domain, bare domain, '~/petname' or alias; a
        |  name is looked up on the network. ID is hex, a note or an nevent, whose own relays,
        |  author and kind are kept. naddr needs an addressable kind (30000-39999) and its
        |  identifier, `--identifier ''` for an empty one; a replaceable kind (0, 3, 10000-19999)
        |  has none. --outbox adds up to N (3 when bare) of the author's own write relays as hints.
        """.trimMargin()

    suspend fun run(
        dataDir: () -> DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        if (rest.isEmpty()) return Output.error("bad_args", "encode <npub|nsec|note|nevent|nprofile|naddr> …")
        val args = Args(rest, sensitive = true)
        val type = args.positional(0, "type")

        return Network(dataDir).use { network ->
            when (type) {
                "npub" -> {
                    val user = onlyValue(args, "user")
                    emit("npub", NPub.create(network.user(user).pubKey))
                }

                "nsec" -> {
                    emit("nsec", hex32(onlyValue(args, "private-key-hex")).hexToByteArray().toNsec())
                }

                "note" -> {
                    emit("note", NNote.create(eventOf(onlyValue(args, "event-id")).id))
                }

                "nevent" -> {
                    nevent(args, network)
                }

                "nprofile" -> {
                    val relays = RawEventSupport.relayFlag(args)
                    val hints = args.switchNumber("outbox", OUTBOX_HINTS)
                    val user = network.user(onlyValue(args, "user"))
                    emit("nprofile", NProfile.create(user.pubKey, (relays + user.relays + network.outbox(user.pubKey, hints, relays + user.relays)).toList()))
                }

                "naddr" -> {
                    naddr(args, network)
                }

                else -> {
                    Output.error("bad_args", "encode $type (expected npub|nsec|note|nevent|nprofile|naddr)")
                }
            }
        }
    }

    private suspend fun nevent(
        args: Args,
        network: Network,
    ): Int {
        val authorTyped = args.flag("author")
        val kindGiven = args.kindFlag()
        val relays = RawEventSupport.relayFlag(args)
        val hints = args.switchNumber("outbox", OUTBOX_HINTS)
        val event = eventOf(onlyValue(args, "event-id"))
        val author = authorTyped?.let { network.user(it).pubKey } ?: event.author
        if (authorTyped != null && event.author != null && author != event.author) throw BadArgs("--author is not the author this nevent names")
        if (kindGiven != null && event.kind != null && kindGiven != event.kind) throw BadArgs("--kind $kindGiven is not the kind this nevent names (${event.kind})")
        if (hints != null && author == null) throw BadArgs("--outbox needs to know the author: add --author")
        val own = relays + event.relays
        val outbox = if (author == null) emptySet() else network.outbox(author, hints, own)
        return emit("nevent", NEvent.create(idHex = event.id, author = author, kind = kindGiven ?: event.kind, relays = (own + outbox).toList()))
    }

    private suspend fun naddr(
        args: Args,
        network: Network,
    ): Int {
        val kind = args.kindFlag() ?: throw BadArgs("missing required flag: --kind")
        val userTyped = args.flag("pubkey") ?: throw BadArgs("missing required flag: --pubkey")
        val relays = RawEventSupport.relayFlag(args)
        val hints = args.switchNumber("outbox", OUTBOX_HINTS)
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
        val user = network.user(userTyped)
        return emit("naddr", NAddress.create(kind = kind, pubKeyHex = user.pubKey, dTag = identifier.orEmpty(), relays = (relays + network.outbox(user.pubKey, hints, relays)).toList()))
    }

    /** The one value of a form that takes just that, once its flags are read. */
    private fun onlyValue(
        args: Args,
        name: String,
    ): String {
        val value = args.positional(1, name)
        args.rejectUnknown()
        return value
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

    /** Validate a 64-char hex key/id; bare-hex only — bech32 inputs go through `decode` first. Never echoed: it may be a secret. */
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

        /** Up to [count] of [author]'s write relays beyond the ones [have]; none without `--outbox`. */
        suspend fun outbox(
            author: HexKey,
            count: Int?,
            have: Set<NormalizedRelayUrl>,
        ): Set<NormalizedRelayUrl> {
            if (count == null) return emptySet()
            val ctx = context()
            ctx.prepare()
            val relays = EventLocator.authorOutbox(NoteSupport.access(ctx), author, OUTBOX_TIMEOUT_MS, hints = have).relays
            if (relays.isEmpty()) System.err.println("warning: no relay list found for ${NPub.create(author)}, so --outbox adds no hints")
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
