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
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.service.pow.PoWEstimator
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip13Pow.commitedPoW
import com.vitorpamplona.quartz.nip13Pow.miner.PoWMiner
import com.vitorpamplona.quartz.nip13Pow.miner.PoWRankEvaluator
import com.vitorpamplona.quartz.nip13Pow.pow
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.Hex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToLong

/**
 * `amy pow <check|mine|bench>` — NIP-13 proof-of-work primitives.
 *
 * `check` and `bench` are stateless (no account, no network). `mine` works on
 * an UNSIGNED template: because the NIP-01 id does not commit to the
 * signature, amy can mine on behalf of any pubkey (NIP-13's delegated PoW) —
 * pass `--pubkey`, or omit it to mine for the active account.
 */
object PowCommands {
    // Deliberately above PoWPolicy.MAX_DIFFICULTY (the app's UI ceiling, 40):
    // amy is a power tool that may mine on beefy hardware or run deliberate
    // long jobs. Still bounded well under the miner's hard 256-bit limit.
    private const val MAX_DIFFICULTY = 64

    val USAGE: String =
        """
        |NIP-13 proof of work:
        |  pow check [EVENT-JSON…|-]    leading-zero bits, committed target,
        |                                effective PoW (capped at the commitment);
        |                                reads stdin without one, a result per event
        |  pow mine --target N [--pubkey HEX] [--timeout SECS] [--threads N] [TEMPLATE-JSON…|-]
        |                               mine an UNSIGNED template (delegated PoW:
        |                                ids don't commit to sigs, so amy can mine
        |                                for any pubkey: --pubkey, else the template's own,
        |                                else yours); exit 124 on timeout, which is per
        |                                template. Sign its template_json with
        |                                `amy event --template -`. With --jsonl, the unsigned event
        |                                alone: `… | amy pow mine --target 20 --jsonl | amy event -`
        |  pow bench                    hash rate + expected seconds at 16/20/24/28 bits
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "pow",
            tail,
            "pow <check|mine|bench> …",
            help = USAGE,
            routes =
                mapOf(
                    "check" to { rest -> check(rest) },
                    "mine" to { rest -> mine(dataDir, rest) },
                    "bench" to { rest -> bench(rest) },
                ),
        )

    /**
     * `amy pow check <event-json | ->` — difficulty of a SIGNED event, with the
     * NIP-13 commitment rule applied: `effective_pow` is capped at the committed
     * target and `valid` covers id+signature (a forged id can claim any PoW).
     */
    private suspend fun check(rest: Array<String>): Int {
        val args = Args(rest)
        val inputs = InputReader.jsonValues(args, "event JSON")
        args.rejectUnknown()
        return forEachInput(inputs, ::checkOne)
    }

    private fun checkOne(json: String): Int {
        val event =
            try {
                Event.fromJson(json)
            } catch (e: Exception) {
                return Output.error("invalid_event", e.message)
            }

        val commitment = event.tags.commitedPoW()
        Output.emit(
            mapOf(
                "event_id" to event.id,
                "valid" to event.verify(),
                "actual_bits" to PoWRankEvaluator.calculatePowRankOf(event.id),
                "committed_target" to commitment,
                "has_commitment" to (commitment != null),
                "effective_pow" to event.pow(),
            ),
        )
        return 0
    }

    /**
     * `amy pow mine --target N [--pubkey HEX] [--timeout SECS] <template-json | ->`
     * — mines an unsigned template and prints it back with the nonce tag, ready
     * to be signed by whoever owns the pubkey.
     */
    private suspend fun mine(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "pow mine --target N [--pubkey HEX] [--timeout SECS] [--threads N] <template-json | ->"

        val target = args.intFlagOrNull("target") ?: return Output.error("bad_args", usage)
        if (target < 1 || target > MAX_DIFFICULTY) {
            return Output.error("bad_args", "--target must be between 1 and $MAX_DIFFICULTY")
        }

        val threads = args.intFlag("threads", defaultThreads())
        if (threads < 1) {
            return Output.error("bad_args", "--threads must be >= 1")
        }
        val pubKeyFlag = args.flag("pubkey")
        val timeoutSec = args.longFlagOrNull("timeout", min = 0)
        val inputs = InputReader.jsonValues(args, "template JSON")
        args.rejectUnknown()

        var own: HexKey? = null
        return forEachInput(inputs) { json ->
            val draft = parseTemplate(json)
            // normalized to lowercase: the pubkey is serialized verbatim into the
            // id preimage, and NIP-01 ids/keys are lowercase hex — an uppercase
            // pubkey would mine an id that never matches the signed event.
            val pubKey = (pubKeyFlag ?: draft.pubKey ?: own ?: accountKey(dataDir).also { own = it }).lowercase()
            if (pubKey.length != 64 || !Hex.isHex(pubKey)) throw BadArgs("the pubkey to mine for must be 64 hex characters")
            mineOne(EventTemplate(draft.createdAt!!, draft.kind!!, draft.tags!!, draft.content!!), pubKey, target, threads, timeoutSec)
        }
    }

    private suspend fun accountKey(dataDir: DataDir): HexKey =
        try {
            Context.open(dataDir).use { it.signer.pubKey }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw BadArgs("no account available; pass --pubkey (${e.message})")
        }

    private suspend fun mineOne(
        template: EventTemplate<Event>,
        pubKey: HexKey,
        target: Int,
        threads: Int,
        timeoutSec: Long?,
    ): Int {
        val deadlineNanos = timeoutSec?.let { System.nanoTime() + it * 1_000_000_000L }

        System.err.println("mining $target bits for ${pubKey.take(8)}… ($threads threads)")
        val startedAt = System.nanoTime()

        val mined =
            try {
                withContext(Dispatchers.Default) {
                    PoWMiner.mine(template, pubKey, target, threads, isActive = {
                        deadlineNanos == null || System.nanoTime() < deadlineNanos
                    })
                }
            } catch (e: CancellationException) {
                return Output.error("timeout", "pow: did not reach $target bits within ${timeoutSec}s")
            }

        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        val id = EventHasher.hashId(pubKey, mined.createdAt, mined.kind, mined.tags, mined.content)
        val result =
            mapOf(
                "event_id" to id,
                "pubkey" to pubKey,
                "pow" to PoWRankEvaluator.calculatePowRankOf(id),
                "pow_target" to target,
                "pow_millis" to elapsedMs,
                "threads" to threads,
            )
        if (Output.mode == Output.Mode.JSONL) {
            // Unsigned, for `amy event -` to sign.
            val rumor = Rumor(id, pubKey, mined.createdAt, mined.kind, mined.tags, mined.content)
            Output.event(EventFactory.create(id, pubKey, mined.createdAt, mined.kind, mined.tags, mined.content, ""), result, json = Rumor.toJson(rumor))
        } else {
            Output.emit(result + ("template_json" to mined.toJson()))
        }
        return 0
    }

    /**
     * `amy pow bench` — single-core and all-cores hash rate, plus expected
     * mining time per common target at the all-cores rate (what `pow mine`
     * uses by default).
     */
    private suspend fun bench(rest: Array<String>): Int {
        Args(rest).rejectUnknown()
        val threads = defaultThreads()
        val singleRate = PoWEstimator.hashesPerSecond()
        val parallelRate = PoWEstimator.hashesPerSecond(threads)
        Output.emit(
            mapOf(
                "hashes_per_second" to parallelRate.roundToLong(),
                "hashes_per_second_single_core" to singleRate.roundToLong(),
                "threads" to threads,
                "expected_seconds" to
                    listOf(16, 20, 24, 28).associate { bits ->
                        bits.toString() to PoWEstimator.estimateSeconds(bits, parallelRate)
                    },
            ),
        )
        return 0
    }

    private fun defaultThreads(): Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
}
