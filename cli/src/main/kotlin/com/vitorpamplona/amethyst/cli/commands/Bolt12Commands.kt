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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.Bolt12ZapActions
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.bolt12.Bolt12Bech32
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.offer.Bolt12OfferListEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ZapValidation
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent

/**
 * `amy bolt12 …` — NIP-B1 BOLT12 zaps from the command line, for headless interop
 * testing of the quartz BOLT12 stack.
 *
 * Sub-verbs:
 *   * `bolt12 decode <lno1…|lnp1…>` — decode an offer or payer proof to its fields.
 *   * `bolt12 verify <event>`       — validate a kind:9736 zap, fetching it when it isn't here.
 *   * `bolt12 offer get [user]`     — fetch + show a user's kind:10058 offers.
 *   * `bolt12 offer set|add|remove|clear` — edit your own kind:10058 offer list.
 *   * `bolt12 zap|intent …`         — send-side assembly (see [Bolt12SendCommands]).
 *
 * `amy zap --with nwc` pays a published offer and publishes the zap in one go. `intent` and `zap`
 * are for a payment made elsewhere: `bolt12 intent` signs the 9737 and prints its `payer_note`;
 * you pay the offer putting that note in the invoice request's `invreq_payer_note`; then
 * `bolt12 zap --intent <json> --proof <lnp1>` wraps that same signed intent and the settled proof
 * into a kind:9736. (The intent must be reused verbatim: re-deriving it would change its id, and
 * the `payer_note` you paid with wouldn't match.)
 */
object Bolt12Commands {
    val USAGE: String =
        """
        |BOLT12 zaps (NIP-B1):
        |  bolt12 decode LNO1|LNP1            decode an offer or payer proof to fields
        |  bolt12 verify EVENT                validate a kind:9736 zap (id, note1 or nevent1),
        |    [--timeout SECS]                   fetched when it isn't in the local store
        |  bolt12 offer get [USER]            fetch + show a user's kind:10058 offers (yours)
        |    [--timeout SECS]
        |  bolt12 offer set LNO1 [LNO1 …]     replace your own kind:10058 offer list
        |  bolt12 offer add LNO1 [LNO1 …]     add to it
        |  bolt12 offer remove LNO1 [LNO1 …]  take out of it
        |  bolt12 offer clear --yes           empty it: nobody can zap you over BOLT12
        |  bolt12 intent USER SATS --offer LNO1 [--comment X] [--anon]
        |  bolt12 intent event EVENT SATS --offer LNO1 [--comment X] [--anon]
        |                                     sign a 9737 intent; prints its id + payer_note
        |                                     (--anon: a throwaway key, printed as anon_key)
        |  bolt12 zap --intent JSON --proof LNP1 [--anon-key HEX]
        |                                     wrap a signed intent + settled proof into a
        |                                     kind:9736, validate, and publish where the app
        |                                     would; `amy zap --with nwc` does all of it
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "bolt12",
            tail,
            "bolt12 <decode|verify|offer|intent|zap> …",
            help = USAGE,
            routes =
                mapOf(
                    "decode" to { rest -> decode(rest) },
                    "verify" to { rest -> verify(dataDir, rest) },
                    "offer" to { rest -> offerDispatch(dataDir, rest) },
                    "intent" to { rest -> Bolt12SendCommands.intent(dataDir, rest) },
                    "zap" to { rest -> Bolt12SendCommands.zap(dataDir, rest) },
                ),
        )

    private fun decode(rest: Array<String>): Int {
        val args = Args(rest)
        val raw = args.positional(0, "lno1… or lnp1…")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val canonical = Bolt12Bech32.canonicalize(raw)
        when {
            Bolt12Bech32.isOffer(canonical) -> {
                val fields = Bolt12ZapActions.decodeOffer(raw) ?: return Output.error("decode_failed", "not a parseable BOLT12 offer")
                Output.emit(mapOf("type" to "offer") + fields)
            }

            Bolt12Bech32.isPayerProof(canonical) -> {
                val fields = Bolt12ZapActions.decodeProof(raw) ?: return Output.error("decode_failed", "not a parseable BOLT12 payer proof")
                Output.emit(mapOf("type" to "payer_proof") + fields)
            }

            else -> {
                return Output.error("bad_args", "not a BOLT12 offer (lno1…) or payer proof (lnp1…)")
            }
        }
        return 0
    }

    private suspend fun verify(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positional(0, "event")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        EventRef.parse(target)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = ZapReadCommands.locate(ctx, target, timeoutMs)
            val zap = event as? Bolt12ZapEvent ?: return Output.error("bad_args", "$target is a kind:${event.kind}, not a BOLT12 zap (kind:${Bolt12ZapEvent.KIND})")

            when (val result = Bolt12ZapActions.validate(zap)) {
                is Bolt12ZapValidation.Valid -> {
                    Output.emit(
                        buildMap {
                            put("event_id", zap.id)
                            put("valid", true)
                            put("crypto_verified", result.proofCryptoVerified)
                            put("recipient", result.recipient)
                            result.payer?.let { put("payer", it) }
                            put("anonymous", result.payer == null)
                            put("amount_msat", result.amountMillisats)
                            put("payment_hash", result.paymentHashHex)
                            result.zappedEventId?.let { put("zapped_event_id", it) }
                        },
                    )
                }

                is Bolt12ZapValidation.Invalid -> {
                    Output.emit(mapOf("event_id" to zap.id, "valid" to false, "reason" to result.reason.name))
                }
            }
            return 0
        }
    }

    private suspend fun offerDispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "bolt12 offer",
            tail,
            "bolt12 offer <get|set|add|remove|clear> …",
            help = USAGE,
            routes =
                mapOf(
                    "get" to { rest -> offerGet(dataDir, rest) },
                    "set" to { rest -> offerEdit(dataDir, rest) { _, given -> given.distinct() } },
                    "add" to { rest -> offerEdit(dataDir, rest) { current, given -> (current + given).distinct() } },
                    "remove" to { rest -> offerEdit(dataDir, rest) { current, given -> current - given.toSet() } },
                    "clear" to { rest -> offerClear(dataDir, rest) },
                ),
        )

    private suspend fun offerGet(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val userArg = args.positionalOrNull(0)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val user = userArg?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            // Where `offer set` publishes: the user's own write relays, besides the indexers.
            val own = if (user == ctx.identity.pubKeyHex) ctx.outboxRelays() else emptySet()
            val relays = ctx.bootstrapRelays() + ctx.relaysOf(user)?.dialableWriteRelays().orEmpty() + own
            val filter = Filter(kinds = listOf(Bolt12OfferListEvent.KIND), authors = listOf(user), limit = 1)
            val latest =
                (ctx.store.query<Bolt12OfferListEvent>(filter) + ctx.drain(relays.associateWith { listOf(filter) }, timeoutMs).mapNotNull { it.second as? Bolt12OfferListEvent })
                    .filter { it.pubKey == user }
                    .maxByOrNull { it.createdAt }

            Output.emit(mapOf("user" to user, "offers" to (latest?.offers() ?: emptyList())))
            return 0
        }
    }

    /** Publishes the user's list with the offers [change] makes of the current ones and those given. */
    private suspend fun offerEdit(
        dataDir: DataDir,
        rest: Array<String>,
        change: (current: List<String>, given: List<String>) -> List<String>,
    ): Int {
        val args = Args(rest)
        args.positional(0, "offer")
        args.rejectUnknown()
        val given = args.positional.map { raw -> Bolt12ZapActions.canonicalOfferOrNull(raw) ?: return Output.error("bad_args", "not a valid BOLT12 offer: $raw") }
        return publishOffers(dataDir) { change(it, given) }
    }

    private suspend fun offerClear(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val yes = args.bool("yes")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (!yes) return Output.error("bad_args", "this empties your BOLT12 offer list; pass --yes")
        return publishOffers(dataDir) { emptyList() }
    }

    /** Edits the newest list the relays hold, keeping its other tags; an edit that changes nothing publishes nothing. */
    private suspend fun publishOffers(
        dataDir: DataDir,
        change: (List<String>) -> List<String>,
    ): Int {
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays = RawEventSupport.requireOutbox(ctx) ?: return RawEventSupport.noRelays()
            val current = ActionSupport.newestOwn(ctx, Filter(kinds = listOf(Bolt12OfferListEvent.KIND), limit = 1)) as? Bolt12OfferListEvent
            val before = current?.offers().orEmpty()
            val offers = change(before)
            if (offers == before) {
                Output.emit(mapOf("event_id" to current?.id, "offers" to offers, "changed" to false))
                return 0
            }
            return RawEventSupport.publishAndEmit(ctx, Bolt12ZapActions.replaceOffers(ctx.signer, current, offers), relays, mapOf("offers" to offers, "changed" to true))
        }
    }
}
