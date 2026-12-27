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

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Input
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.UnaskedEvents
import com.vitorpamplona.amethyst.cli.collectJson
import com.vitorpamplona.amethyst.commons.relays.eventsync.MissingEvents
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.NegentropySyncException
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropyReconcile
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/**
 * The two fetches that compare sets over NIP-77 instead of asking for events:
 *
 * - `--only-missing FILE`: the events a JSONL export lacks, without downloading the ones it has. They
 *   are verified and passed on, not kept in amy's store: the file is the store here.
 * - `--ids-only`: the ids of the matching events, each once over all relays. With `--only-missing`,
 *   those the file lacks.
 *
 * A relay that doesn't speak NIP-77 is an error for that relay (`unsupported`), never "nothing missing".
 */
internal class FetchDifference(
    private val ctx: Context,
    private val relays: Set<NormalizedRelayUrl>,
    private val known: File?,
    private val timeoutMs: Long,
) {
    /** Streams the events matching [filter] that [known] lacks into [round]. */
    suspend fun events(
        filter: Filter,
        round: EventSink.Round,
    ): Errors {
        val local = knownIn(filter)
        val dialable = ctx.dialable(relays)
        val unasked = UnaskedEvents(listOf(filter))
        return round
            .untilFull {
                val outcomes = MissingEvents(ctx.client, timeoutMs, RELAYS_AT_ONCE).download(dialable, filter, local, { relay, event -> unasked.asked(relay, event) && event.verify() }, onEvent = round::offer)
                val failed = outcomes.mapNotNull { (relay, outcome) -> outcome.failure?.let { relay to outcome } }
                Errors(
                    notDialed(dialable) + failed.associate { (relay, outcome) -> relay to errorOf(outcome.failure!!) },
                    failed.filter { it.second.delivered > 0 }.associate { (relay, outcome) -> relay to outcome.delivered },
                )
            }.also { unasked.warn() } ?: Errors()
    }

    /** Hands [onId] each id matching [filter] that [known] lacks, once. */
    suspend fun ids(
        filter: Filter,
        onId: (HexKey) -> Unit,
    ): Errors {
        val local = knownIn(filter)
        val named = ConcurrentHashMap.newKeySet<HexKey>()
        return eachRelay { relay, heard ->
            ctx.client.negentropyReconcile(relay = relay, filter = filter, localEntries = local, idleTimeoutMs = timeoutMs) { ids ->
                ids.filter(named::add).forEach {
                    heard()
                    onId(it)
                }
            }
        }
    }

    /** The relays that failed, and those among them that had delivered something: how many. */
    class Errors(
        val failed: Map<NormalizedRelayUrl, RelayError> = emptyMap(),
        val incomplete: Map<NormalizedRelayUrl, Int> = emptyMap(),
    )

    private suspend fun eachRelay(work: suspend (NormalizedRelayUrl, heard: () -> Unit) -> Unit): Errors {
        val failed = ConcurrentHashMap<NormalizedRelayUrl, RelayError>()
        val incomplete = ConcurrentHashMap<NormalizedRelayUrl, Int>()
        val dialable = ctx.dialable(relays)
        failed += notDialed(dialable)
        val slots = Semaphore(RELAYS_AT_ONCE)
        coroutineScope {
            val _ =
                dialable
                    .map { relay ->
                        async {
                            slots.withPermit {
                                var count = 0
                                try {
                                    work(relay) { count++ }
                                } catch (e: NegentropySyncException) {
                                    failed[relay] = errorOf(e)
                                    if (count > 0) incomplete[relay] = count
                                }
                            }
                        }
                    }.awaitAll()
        }
        return Errors(failed, incomplete)
    }

    private fun notDialed(dialable: Set<NormalizedRelayUrl>) = (relays - dialable).associateWith { RelayError(UNREACHABLE, "not dialed: blocked, or outside AMY_LOCAL_ONLY") }

    private fun errorOf(e: NegentropySyncException): RelayError =
        when (e.failure) {
            NegentropySyncException.Failure.CONNECT_TIMEOUT, NegentropySyncException.Failure.DISCONNECTED -> RelayError(UNREACHABLE, e.detail)

            // Answers neither with a NEG-MSG nor with a refusal: how most relays without NIP-77 behave.
            NegentropySyncException.Failure.SILENT, NegentropySyncException.Failure.REFUSED -> if ((e.rounds ?: 0) == 0) RelayError(UNSUPPORTED, "no NIP-77 (negentropy) answer: ${e.detail}") else RelayError(TIMEOUT, e.detail)

            else -> RelayError(INCOMPLETE, e.detail)
        }

    /** What [known] holds of [filter], read again for each: a filter that isn't the file's whole content would report the rest as missing. */
    private suspend fun knownIn(filter: Filter): List<IdAndTime> {
        if (known == null) return emptyList()
        val entries = LinkedHashMap<HexKey, IdAndTime>()
        var unreadable = 0
        (if (known.name.endsWith(".gz")) GZIPInputStream(known.inputStream(), 1 shl 16) else known.inputStream()).bufferedReader().use { reader ->
            reader.lineSequence().asFlow().collectJson { input ->
                val event = (input as? Input.Value)?.let { runCatching { Event.fromJson(it.text) }.getOrNull() }
                when {
                    event == null -> unreadable++
                    filter.match(event) -> entries[event.id] = IdAndTime(event.createdAt, event.id)
                }
            }
        }
        if (unreadable > 0) Output.warn("$unreadable entries of $known are not events and were not compared")
        return entries.values.toList()
    }

    companion object {
        private const val RELAYS_AT_ONCE = 8

        /** [path] as a file to compare with; the shell's `>> FILE` makes it before amy starts, so a first run finds it empty. */
        fun knownFile(path: String): File = File(path).takeIf { it.isFile } ?: throw BadArgs("--only-missing: no such file: $path")

        /** A filter as NIP-77 takes it. `limit` has no meaning in a set comparison and `search` can't be checked against the file. */
        fun comparable(filter: Filter): Filter {
            if (filter.search != null) throw BadArgs("--only-missing and --ids-only compare sets, which a search can't: leave --search out")
            return filter.copy(limit = null)
        }
    }
}
