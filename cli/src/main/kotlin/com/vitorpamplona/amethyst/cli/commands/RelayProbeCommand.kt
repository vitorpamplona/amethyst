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
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.commons.relays.nip66.RelayChecker
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrlOrNull
import com.vitorpamplona.quartz.nip66RelayMonitor.reachability.RelayProber
import kotlinx.coroutines.flow.toList
import java.io.File

/**
 * `amy relay probe`: which relays are alive, and how slow.
 *
 * With relays named (arguments, `-` for stdin, or `--only --file PATH`) it dials exactly those, without
 * an account, a store or a key, reports each one and records nothing ([NamedRelays]).
 *
 * Without, it is the relay census: it dials every relay the local store knows (each one advertised in
 * a stored kind:10002, deduped per host, plus everything already in the reachability cache, plus
 * `--file`) in parallel waves with a no-op REQ, so the "is this relay alive?" wait is paid once, and
 * records the verdicts with their measured `rtt-open` in the NIP-66 reachability cache (kind:30166).
 *
 * Every reachability-aware command reads that cache to skip the dead set without dialing it:
 * `graperank crawl` also pre-connects the live set in one storm. Typical flow the first time:
 * `graperank crawl --max-hops 2` (cheap, saves the relay lists), `relay probe`, full `graperank crawl`.
 * (`graperank probe` is kept as an alias.)
 */
internal object RelayProbeCommand {
    private const val STDIN = "-"

    /** [dataDir] is asked for by the census alone: probing named relays works whatever accounts there are. */
    suspend fun run(
        rest: Array<String>,
        dataDir: () -> DataDir,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("only"))
        val checks = args.flag("checks")?.let(RelayChecksCommand::parse)
        if (checks != null) {
            val relays = InputReader.lines(args, "relay-url")
            val seconds = args.timeoutMs(RelayChecker.TIMEOUT_MS / 1000)
            args.rejectUnknown()
            return RelayChecksCommand.run(relays, checks, seconds)
        }
        // Per probe WAVE, not per relay or total: a wave's stragglers are cut off together.
        val timeoutMs = args.timeoutMs(15)
        // Relays dialed at once; --relay-concurrency is how the graperank verbs spell it.
        val waveSize = args.intFlag("concurrency", args.intFlag("relay-concurrency", Context.defaultPreconnectCap))
        // Candidates, one raw url per line, run through the normalizer the app uses, so a probe doubles
        // as a census of how a corpus of relay hints normalizes (rejects are counted, not dialed).
        val fromFile = args.flag("file")
        val only = args.bool("only")
        val fromStdin = STDIN in args.positional
        val named = named(args)
        args.rejectUnknown()
        if (only && fromFile == null && named.isEmpty() && !fromStdin) throw BadArgs("--only probes the relays of --file or of the command line, and there are none")

        val file = fromFile?.let(::readCandidates)
        val counted =
            linkedMapOf<String, Any?>(
                "file_urls" to file?.raw,
                "file_normalized" to file?.relays?.size,
                "file_rejected" to file?.rejected,
                "file_onion_skipped" to file?.onion,
            )
        if (only || fromStdin || named.isNotEmpty()) {
            val relays = named + file?.relays.orEmpty()
            if (relays.isEmpty()) throw BadArgs("no relay to probe: ${if (fromStdin) "stdin" else fromFile} names none")
            return NamedRelays.probe(relays, timeoutMs, waveSize, counted)
        }
        return census(dataDir(), file?.relays.orEmpty(), timeoutMs, waveSize, counted)
    }

    /** The relays among the arguments, `-` standing for the ones on stdin. */
    private suspend fun named(args: Args): Set<NormalizedRelayUrl> {
        if (STDIN !in args.positional) return RawEventSupport.targetRelays(args)
        val flagged = RawEventSupport.relayFlag(args)
        return args.positional.flatMapTo(LinkedHashSet(flagged)) { word ->
            if (word == STDIN) {
                Stdin
                    .lines()
                    .toList()
                    .filter { it.isNotBlank() }
                    .map(RawEventSupport::relayUrl)
            } else {
                listOf(RawEventSupport.relayUrl(word))
            }
        }
    }

    private class Candidates(
        val relays: Set<NormalizedRelayUrl>,
        val raw: Int,
        val rejected: Int,
        val onion: Int,
    )

    private fun readCandidates(path: String): Candidates {
        val file = File(path)
        if (!file.isFile || !file.canRead()) throw BadArgs("cannot read --file $path")
        var raw = 0
        var rejected = 0
        var onion = 0
        val relays = LinkedHashSet<NormalizedRelayUrl>()
        file.forEachLine { line ->
            if (line.isBlank()) return@forEachLine
            raw++
            val normalized = line.normalizeRelayUrlOrNull()
            when {
                normalized == null -> rejected++
                RelayUrlNormalizer.isOnion(normalized.url) -> onion++
                else -> relays.add(normalized)
            }
        }
        System.err.println("[relay-probe] $path: $raw urls → ${relays.size} unique clearnet relays ($rejected rejected by the normalizer, $onion onion skipped)")
        return Candidates(relays, raw, rejected, onion)
    }

    private suspend fun census(
        dataDir: DataDir,
        extra: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
        waveSize: Int,
        counted: Map<String, Any?>,
    ): Int {
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            // The cache is signed by the machine's monitor key. Without that key there is still a
            // census to run: the relays of the store, with nothing remembered.
            val cache =
                try {
                    ctx.reachability
                } catch (e: Exception) {
                    System.err.println("[relay-probe] the reachability cache cannot be opened, so it is neither read nor updated: ${e.message}")
                    null
                }
            val cached = cache?.snapshot()
            val universe = RelayProber.knownRelayUniverse(ctx.store) + cached?.live.orEmpty() + cached?.dead.orEmpty() + extra
            if (universe.isEmpty()) {
                Output.emit(
                    linkedMapOf<String, Any?>(
                        "probed" to 0,
                        "note" to "no relays known locally — run `amy graperank crawl` first to gather kind:10002 relay lists, or name the relays to probe",
                    ),
                )
                return 0
            }

            System.err.println(
                "[relay-probe] probing ${universe.size} relays in waves of $waveSize " +
                    "(${timeoutMs / 1000}s per wave; open-files limit ${Context.maxFileDescriptors})",
            )
            val result = RelayProber(ctx.client) { System.err.println(it) }.probe(universe, timeoutMs, waveSize)
            cache?.recordProbed(result.reachableRttMs(), result.deadRelays())
            Output.emit(census(result, counted))
        }
        return 0
    }

    /** The numbers of a probe, [counted] after the first. */
    fun census(
        result: RelayProber.Result,
        counted: Map<String, Any?>,
    ): Map<String, Any?> {
        val rtts =
            result.reachable
                .map { it.rttOpenMs }
                .filter { it >= 0 }
                .sorted()

        fun pct(p: Int): Long? = if (rtts.isEmpty()) null else rtts[(rtts.size - 1) * p / 100]
        val slowest =
            result.reachable
                .filter { it.rttOpenMs >= 0 }
                .sortedByDescending { it.rttOpenMs }
                .take(10)
                .map { mapOf("relay" to it.relay.url, "rtt_open_ms" to it.rttOpenMs) }
        return linkedMapOf<String, Any?>("probed" to result.verdicts.size) + counted +
            linkedMapOf(
                "reachable" to result.reachable.size,
                "dead" to result.dead.size,
                "closed_by_policy" to result.reachable.count { it.error?.startsWith("closed:") == true },
                "elapsed_ms" to result.elapsedMs,
                "rtt_open_p50_ms" to pct(50),
                "rtt_open_p90_ms" to pct(90),
                "rtt_open_p99_ms" to pct(99),
                "slowest" to slowest,
            )
    }
}
