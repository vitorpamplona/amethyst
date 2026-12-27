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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Inputs
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.relays.nip66.Nip66Check
import com.vitorpamplona.amethyst.commons.relays.nip66.RelayChecker
import java.util.concurrent.TimeUnit

/**
 * `amy relay probe URL… --checks open,read,write,nip11` (also `relay info --nip66 CHECKS`): what a
 * NIP-66 monitor would say about each relay, with the unsigned kind 30166 to sign or drop. No account
 * and no store: the relays that were named are all it contacts, and nothing is recorded.
 */
internal object RelayChecksCommand {
    private const val ALL = "all"

    fun parse(list: String): Set<Nip66Check> {
        val names = list.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) throw BadArgs("no checks named: ${choices()}")
        if (ALL in names) return Nip66Check.entries.toSet()
        return names.mapTo(LinkedHashSet()) { name -> Nip66Check.entries.find { it.label == name } ?: throw BadArgs("unknown check: $name (${choices()})") }
    }

    private fun choices() = Nip66Check.entries.joinToString("|") { it.label } + "|$ALL"

    suspend fun run(
        relays: Inputs,
        checks: Set<Nip66Check>,
        timeoutMs: Long = RelayChecker.TIMEOUT_MS,
    ): Int {
        val http = LocalOnly.httpClientBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
        return NamedRelays.client().use { client ->
            val checker = RelayChecker(client) { RelayInfoCommand.served(http, it) }
            forEachInput(relays) { input ->
                val relay = RawEventSupport.relayUrl(input)
                val found = checker.check(relay, checks, timeoutMs)
                val problem =
                    found.problems.entries
                        .joinToString("; ") { (check, reason) -> "${check.label}: $reason" }
                        .ifEmpty { null }
                val event = found.event
                if (event == null) {
                    Output.error("unreachable", problem, mapOf("relay" to relay.url, "reachable" to false))
                } else {
                    Output.emit(
                        linkedMapOf(
                            "relay" to relay.url,
                            "reachable" to true,
                            "rtt_open_ms" to found.openMs,
                            "rtt_read_ms" to found.readMs,
                            "rtt_write_ms" to found.writeMs,
                            "write_accepted" to found.writeAccepted,
                            "error" to problem,
                            "event" to CliJson.parse(event.toJson()),
                        ).filterValues { it != null },
                    )
                    0
                }
            }
        }
    }
}
