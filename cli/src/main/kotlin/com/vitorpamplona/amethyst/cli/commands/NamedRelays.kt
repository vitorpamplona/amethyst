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

import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip66RelayMonitor.reachability.RelayProber

/**
 * Probing the relays someone named, and nothing else. It opens no account, no store and no operator
 * key, so it cannot reach a relay from a list, sign in to one, or leave a record behind.
 */
internal object NamedRelays {
    /** A relay client that holds no key: it leaves NIP-42 challenges unanswered. */
    fun client(): NostrClient {
        val http = LocalOnly.httpClientBuilder().build()
        return NostrClient(BasicOkHttpWebSocket.Builder { http }).also { it.connect() }
    }

    /**
     * Dials [relays] and reports each in the order it was named. [counted] goes between the numbers of
     * the census and the list. Exit 1 when any could not be reached: they were asked for by name.
     */
    suspend fun probe(
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
        waveSize: Int,
        counted: Map<String, Any?>,
    ): Int {
        val result = client().use { RelayProber(it) { line -> System.err.println(line) }.probe(relays, timeoutMs, waveSize) }
        val byRelay = result.verdicts.associateBy { it.relay }
        Output.emit(
            RelayProbeCommand.census(result, counted) +
                mapOf(
                    "relays" to
                        relays.mapNotNull(byRelay::get).map { verdict ->
                            linkedMapOf(
                                "relay" to verdict.relay.url,
                                "reachable" to verdict.reachable,
                                "rtt_open_ms" to verdict.rttOpenMs.takeIf { it >= 0 },
                                "error" to (verdict.error ?: if (verdict.reachable) null else "no answer"),
                            )
                        },
                ),
        )
        return if (result.dead.isEmpty()) 0 else 1
    }
}
