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
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.bolt12.Bolt12Bech32
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.intent.Bolt12ZapIntentEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ZapValidation

/**
 * The BOLT12 send-side sub-verbs of `amy bolt12` (split from [Bolt12Commands] to keep
 * each file focused), for an offer paid outside amy (`amy zap --with nwc` does it all):
 * [intent] signs the 9737 and prints the `payer_note`; the caller pays the offer
 * out-of-band with that note; [zap] wraps the same intent + settled proof into a 9736.
 */
object Bolt12SendCommands {
    suspend fun intent(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val eventMode = rest.firstOrNull() == "event"
        val body = if (eventMode) rest.drop(1).toTypedArray() else rest
        if (body.size < 2) {
            return Output.error("bad_args", "bolt12 intent [event] <user|event> <sats> --offer <lno1> [--comment X] [--anon]")
        }
        val target = body[0]
        val sats =
            body[1].toLongOrNull()?.takeIf { it > 0 }
                ?: return Output.error("bad_args", "sats must be a positive integer (got '${body[1]}')")
        val args = Args(body.drop(2).toTypedArray())
        args.rejectExtraPositionals(0)
        val offerArg = args.flag("offer") ?: return Output.error("bad_args", "--offer <lno1…> is required")
        val offer = Bolt12ZapActions.canonicalOfferOrNull(offerArg) ?: return Output.error("bad_args", "--offer is not a valid BOLT12 offer")
        val comment = args.flag("comment") ?: ""
        // An anonymous zap, as the app sends one: the intent (and later the 9736) is signed by a
        // throwaway key, printed so `bolt12 zap --anon-key` can sign the zap with the same one.
        val anonymous = args.bool("anon")
        args.rejectUnknown()
        val amountMsat = Bolt12ZapActions.satsToMillisats(sats)
        val throwaway = if (anonymous) KeyPair() else null

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signer = throwaway?.let { NostrSignerInternal(it) } ?: ctx.signer
            val intent =
                if (eventMode) {
                    val ref =
                        try {
                            EventRef.parse(target)
                        } catch (e: IllegalArgumentException) {
                            return Output.error("bad_args", e.message)
                        }
                    val zappedEvent =
                        EventLocator.locate(NoteSupport.access(ctx), ref, refresh = false, timeoutMs = 8_000)?.event
                            ?: return Output.error("not_found", "event $target not found in the store or on relays")
                    val recipient = zappedEvent.pubKey
                    Bolt12ZapActions.buildEventIntent(signer, recipient, amountMsat, offer, zappedEvent, comment)
                } else {
                    val recipient = ctx.requireUserHex(target)
                    Bolt12ZapActions.buildProfileIntent(signer, recipient, amountMsat, offer, comment)
                }

            Output.emit(
                mapOf(
                    "intent_id" to intent.id,
                    "recipient" to intent.recipient(),
                    "amount_msat" to amountMsat,
                    "offer" to offer,
                    // Put this in the BOLT12 invoice request's invreq_payer_note when paying.
                    "payer_note" to Bolt12ZapActions.payerNote(intent),
                    // Feed this verbatim back to `bolt12 zap --intent` once you have the proof.
                    "intent_json" to intent.toJson(),
                    // Only for --anon: pass to `bolt12 zap --anon-key`; it identifies no one.
                    "anon_key" to throwaway?.privKey?.toHexKey(),
                ),
            )
            return 0
        }
    }

    suspend fun zap(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val intentJson = args.flag("intent") ?: return Output.error("bad_args", "bolt12 zap --intent <json> --proof <lnp1>")
        val proofArg = args.flag("proof") ?: return Output.error("bad_args", "--proof <lnp1…> is required")
        val anonKey = args.flag("anon-key")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        val anonSigner =
            anonKey?.let {
                runCatching { NostrSignerInternal(KeyPair(it.trim().hexToByteArray())) }.getOrNull()
                    ?: return Output.error("bad_args", "--anon-key is not a hex private key")
            }

        val proof = Bolt12Bech32.canonicalize(proofArg)
        if (!Bolt12Bech32.isPayerProof(proof)) return Output.error("bad_args", "--proof is not a BOLT12 payer proof (lnp1…)")

        val intent =
            runCatching { Event.fromJson(intentJson) as? Bolt12ZapIntentEvent }.getOrNull()
                ?: return Output.error("bad_args", "--intent is not a valid kind:9737 zap-intent event")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // Sign the 9736 with the intent's key: ours, or the --anon throwaway. The validator
            // requires the zap and the embedded intent to share a pubkey, so an intent signed by
            // another key is rejected below and nothing is published.
            val zap = Bolt12ZapActions.buildZap(anonSigner ?: ctx.signer, intent, proof, anonymous = anonSigner != null)

            when (val result = Bolt12ZapActions.validate(zap)) {
                is Bolt12ZapValidation.Invalid -> {
                    return Output.error("invalid_zap", "assembled zap failed validation: ${result.reason.name}; nothing published")
                }

                is Bolt12ZapValidation.Valid -> {
                    // Where the app publishes a 9736: its broadcast planner (our outbox, the
                    // recipient's inbox, the zapped event's relays).
                    val published = ZapCommand.publishBolt12Zap(ctx, zap, 8_000)
                    Output.emit(
                        mapOf(
                            "event_id" to zap.id,
                            "recipient" to result.recipient,
                            "amount_msat" to result.amountMillisats,
                            "payment_hash" to result.paymentHashHex,
                            "crypto_verified" to result.proofCryptoVerified,
                        ) + published,
                    )
                    return 0
                }
            }
        }
    }
}
