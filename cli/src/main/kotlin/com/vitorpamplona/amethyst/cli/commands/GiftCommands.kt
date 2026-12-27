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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy gift wrap --to USER [EVENT-JSON]` and `amy gift unwrap [GIFTWRAP-JSON]`
 * — the NIP-59 gift-wrap primitive (nak's `gift`).
 *
 *   wrap   seals an inner event for USER, as the account's own unsigned event
 *          whatever signature or author it came with, and wraps it in a kind:1059
 *          gift wrap (random ephemeral sender). Prints the wrap; pass
 *          `--relay URL[,URL…]` to also broadcast it. The seal and the wrap
 *          are each dated at random up to two days in the past (NIP-17's
 *          rule, which nak and nostr-tools apply to every gift wrap);
 *          `--no-backdate` stamps both with the current time instead.
 *   unwrap decrypts a kind:1059 gift wrap with the active account's key,
 *          unseals it, and prints the inner event, with `verified`: whether
 *          the seal (or a signed event the wrap carries bare) has a valid id
 *          and signature. It prints the event either way, and fails with
 *          `invalid_signature` when not, unless `--allow-unverified`.
 *
 * Inner/wrap JSON comes from the positional argument or stdin (`-`).
 *
 * Thin assembly only: seal/wrap/unwrap all live in quartz
 * (`SealEvent`, `GiftWrapEvent`).
 */
object GiftCommands {
    val USAGE: String =
        """
        |amy gift — NIP-59 gift-wrap primitives (inner/wrap JSON from arg or stdin/`-`)
        |
        |  gift wrap --to USER [EVENT-JSON]…           seal + wrap an inner event, signed or not,
        |       [--relay URL[,URL…]]                    as your own for USER (add --relay to
        |       [--no-backdate]                         broadcast the wrap). Only `kind` is needed;
        |                                               created_at defaults to now. Seal and wrap
        |                                               are dated at random up to two days back,
        |                                               --no-backdate dates them now
        |  gift unwrap [GIFTWRAP-JSON]…                decrypt + unseal a kind:1059 wrap addressed
        |       [--allow-unverified]                    to the active account; `verified` says
        |                                               whether its seal's signature checks out. A
        |                                               forged one is printed and exits 1, unless
        |                                               --allow-unverified
        |
        |  Several events, as arguments or as JSON on stdin, print one result each.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "gift",
            tail,
            "gift <wrap|unwrap>",
            mapOf(
                "wrap" to { rest -> wrap(dataDir, rest) },
                "unwrap" to { rest -> unwrap(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun wrap(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val to = args.flag("to") ?: return Output.error("bad_args", "gift wrap requires --to USER")
        val backdate = !args.bool("no-backdate")
        val targets = RawEventSupport.relayFlag(args)
        val inputs = InputReader.jsonValues(args, "inner event JSON")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val peer = ctx.requireUserHex(to)
            return forEachInput(inputs) { json -> wrapOne(ctx, json, peer, targets, backdate) }
        }
    }

    private suspend fun wrapOne(
        ctx: Context,
        json: String,
        peer: HexKey,
        targets: Set<NormalizedRelayUrl>,
        backdate: Boolean,
    ): Int {
        val inner =
            try {
                Rumor.fromJson(json)
            } catch (e: Exception) {
                return Output.error("bad_args", "could not parse inner event JSON: ${e.message}")
            }
        val kind = inner.kind ?: return Output.error("bad_args", "the inner event has no kind")
        if (inner.pubKey != null && inner.pubKey != ctx.identity.pubKeyHex) {
            System.err.println("warning: the inner event is by ${inner.pubKey}, but a gift wrap says its sealer wrote it: wrapping it as your own")
        }

        // Not ctx.signer: its client tag on the seal would tell the recipient the app, and nothing reads it there.
        val seal = SealEvent.create(rumor = ownRumor(ctx.identity.pubKeyHex, inner, kind), encryptTo = peer, signer = ctx.baseSigner, createdAt = layerCreatedAt(backdate))
        val giftWrap = GiftWrapEvent.create(event = seal, recipientPubKey = peer, createdAt = layerCreatedAt(backdate))
        val wrapNode = CliJson.parse(giftWrap.toJson())

        if (targets.isEmpty()) {
            Output.emit(mapOf("event" to wrapNode, "published" to false))
            return 0
        }
        val ack = ctx.publish(giftWrap, targets)
        RawEventSupport.publishGuard(ack, giftWrap.id)?.let { return it }
        Output.emit(
            mapOf(
                "event" to wrapNode,
                "published" to true,
            ) + RawEventSupport.ackFields(ack),
        )
        return 0
    }

    /**
     * [inner] as [author]'s own unsigned event, with the id those fields hash to: the recipient's
     * client takes the author from the seal, so any other pubkey or id would not survive the trip.
     */
    private fun ownRumor(
        author: HexKey,
        inner: Rumor,
        kind: Int,
    ): Rumor {
        val createdAt = inner.createdAt ?: TimeUtils.now()
        val tags = inner.tags ?: emptyArray()
        val content = inner.content.orEmpty()
        return Rumor(EventHasher.hashId(author, createdAt, kind, tags, content), author, createdAt, kind, tags, content)
    }

    /** A seal's or wrap's `created_at`: each layer draws its own random time up to two days back (NIP-17, NIP-59). */
    private fun layerCreatedAt(backdate: Boolean): Long = if (backdate) TimeUtils.randomWithTwoDays() else TimeUtils.now()

    private suspend fun unwrap(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val allowUnverified = args.bool("allow-unverified")
        val inputs = InputReader.jsonValues(args, "gift wrap JSON")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return forEachInput(inputs) { json -> unwrapOne(ctx, json, allowUnverified) }
        }
    }

    private suspend fun unwrapOne(
        ctx: Context,
        json: String,
        allowUnverified: Boolean,
    ): Int {
        val giftWrap =
            try {
                Event.fromJson(json) as? GiftWrapEvent
                    ?: return Output.error("bad_args", "not a kind:1059 gift wrap event")
            } catch (e: Exception) {
                return Output.error("bad_args", "could not parse gift wrap JSON: ${e.message}")
            }

        val unwrapped =
            try {
                giftWrap.unwrapThrowing(ctx.signer)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Output.error("decrypt_failed", "could not unwrap (is this gift addressed to the active account?): ${e.message}")
            }
        // The wrap holds a seal (kind:13); unseal it to recover the rumor.
        val inner =
            try {
                if (unwrapped is SealEvent) innerOf(unwrapped, ctx.signer) else unwrapped
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Output.error("decrypt_failed", "could not open the seal inside the wrap: ${e.message}")
            }
        // Unwrapping does not check what the wrap held (quartz leaves that to the caller): say
        // whether the seal, or the signed event a wrap carries bare, has a valid id and signature,
        // and print it either way. A rumor is unsigned; its author is the seal's to vouch for.
        val verified = unwrapped.verify()
        val layer = if (unwrapped is SealEvent) "seal" else "event"
        Output.emit(mapOf("event" to CliJson.parse(inner.toJson()), "verified" to verified, "layer" to layer))
        if (verified || allowUnverified) return 0
        return Output.error("invalid_signature", "the $layer has no valid signature: anyone could have written this in that name (--allow-unverified accepts it)")
    }

    /**
     * The event [seal] holds, by the seal's author, with the tags its sender gave it. Quartz also merges
     * the seal's own tags in, which the id does not cover: the printed event would then not hash to its id.
     */
    private suspend fun innerOf(
        seal: SealEvent,
        signer: NostrSigner,
    ): Event {
        val rumor = seal.unsealRumorThrowing(signer)
        val merged = seal.unsealed(rumor)
        return EventFactory.create(merged.id, merged.pubKey, merged.createdAt, merged.kind, rumor.tags ?: emptyArray(), merged.content, merged.sig)
    }
}
