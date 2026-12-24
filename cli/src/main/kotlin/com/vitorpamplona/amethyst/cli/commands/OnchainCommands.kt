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
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.BitcoinExplorerEndpoint
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendResult
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSender
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.CachingOnchainBackend
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.EsploraClient
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.OkHttpEsploraTransport

/**
 * `amy onchain zap`: a NIP-BC on-chain zap through the app's [OnchainZapSender] (load UTXOs,
 * build and sign the PSBT, broadcast, publish the kind:8333 receipt where the app would). The
 * explorer is the app's default ([BitcoinExplorerEndpoint]) unless `--explorer` names another,
 * a regtest Esplora for tests.
 */
object OnchainCommands {
    val USAGE: String =
        """
        |On-chain zaps (NIP-BC):
        |  onchain zap user USER SATS                 pay USER's Taproot address from yours and
        |    [--fee-rate SAT/VB] [--comment X]          publish the kind:8333 receipt
        |    [--explorer URL] [--timeout SECS]
        |  onchain zap event EVENT SATS [...]         same, attributed to an event
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "onchain",
            tail,
            "onchain zap <user|event> <target> <sats>",
            help = USAGE,
            routes = mapOf("zap" to { rest -> zap(dataDir, rest) }),
        )

    private suspend fun zap(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val mode = rest.firstOrNull()
        if ((mode != "user" && mode != "event") || rest.size < 3) return Output.error("bad_args", "onchain zap <user|event> <target> <sats> [--fee-rate N] [--comment X] [--explorer URL]")
        val target = rest[1]
        val sats = rest[2].toLongOrNull()?.takeIf { it > 0 } ?: return Output.error("bad_args", "sats must be a positive integer (got '${rest[2]}')")
        val args = Args(rest.drop(3).toTypedArray())
        val feeRate = (args.flag("fee-rate") ?: "2").toDoubleOrNull()?.takeIf { it > 0 } ?: return Output.error("bad_args", "--fee-rate must be a positive number of sat/vB")
        val comment = args.flag("comment") ?: ""
        val explorer = args.flag("explorer")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val zapped: Event?
            val recipient: String
            if (mode == "event") {
                val ref =
                    try {
                        EventRef.parse(target)
                    } catch (e: IllegalArgumentException) {
                        return Output.error("bad_args", e.message)
                    }
                zapped = EventLocator.locate(NoteSupport.access(ctx), ref, refresh = false, timeoutMs = timeoutMs)?.event
                    ?: return Output.error("not_found", "event $target not found in the store or on relays")
                recipient = zapped.pubKey
            } else {
                zapped = null
                recipient = ctx.requireUserHex(target)
            }

            val backend =
                CachingOnchainBackend(
                    EsploraClient(
                        baseUrl = { BitcoinExplorerEndpoint.resolveNormalized(customExplorerUrl = explorer, usingTor = false) },
                        transport = OkHttpEsploraTransport { ctx.okhttp },
                    ),
                )
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            notes.addUsers(listOf(recipient), fetchMissing = true)
            val planner = NoteSupport.planner(ctx, notes)

            val result =
                OnchainZapSender.send(
                    backend = backend,
                    signer = ctx.signer,
                    senderPubKey = ctx.signer.pubKey,
                    recipientPubKey = recipient,
                    amountSats = sats,
                    feeRateSatPerVByte = feeRate,
                    comment = comment,
                    zappedEvent = zapped?.let { EventHintBundle(it) },
                ) { template ->
                    // The receipt goes where the app's broadcaster sends it.
                    val signed = ctx.signer.sign(template)
                    notes.addMine(signed)
                    ctx.publish(signed, planner.computeRelayListToBroadcast(signed))
                    signed
                }

            return when (result) {
                is OnchainZapSendResult.Success -> {
                    Output.emit(
                        mapOf(
                            "txid" to result.txid,
                            "receipt_event_id" to result.receiptEventId,
                            "amount_sats" to sats,
                            "fee_sats" to result.feeSats,
                            "change_sats" to result.changeSats,
                            "recipient" to recipient,
                            "zapped_event_id" to zapped?.id,
                        ),
                    )
                    0
                }

                is OnchainZapSendResult.Failure -> {
                    // A broadcast transaction is money that moved: never let a caller retry it blind.
                    val code = if (result.broadcastTxid != null) "paid_unrecorded" else "payment_failed"
                    Output.error(
                        code,
                        result.message,
                        mapOf("stage" to result.stage.name, "error" to result.error.name, "broadcast_txid" to result.broadcastTxid),
                    )
                }
            }
        }
    }
}
