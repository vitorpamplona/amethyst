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
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthDecision
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrlOrNull

/**
 * `amy relay auth …`: the per-relay NIP-42 login exceptions of the app's relay login settings
 * (`Account.relayAuthLedger`), which outrank `settings set relay-auth-policy`. Kept on this
 * machine; every amy run of the account obeys them.
 */
internal object RelayAuthCommands {
    suspend fun dispatch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val verb = rest.firstOrNull() ?: "list"
        val args = Args(rest.drop(1).toTypedArray())
        args.rejectUnknown()
        if (verb == "list") {
            args.rejectExtraPositionals(0)
            return Context.open(dataDir).use { ctx ->
                val account = ctx.account()
                val decisions = account.relayAuthLedger.allDecisions().toSortedMap()
                Output.emit(
                    mapOf(
                        "policy" to
                            account.settings.defaultRelayAuthPolicy.value.name
                                .lowercase(),
                        "relays" to decisions.map { (relay, decision) -> mapOf("relay" to relay, "decision" to decision.name.lowercase()) },
                    ),
                )
                0
            }
        }

        val decision =
            when (verb) {
                "allow" -> RelayAuthDecision.ALLOW
                "deny" -> RelayAuthDecision.DENY
                "forget" -> null
                else -> return Output.error("bad_args", "relay auth $verb (list|allow|deny|forget)")
            }
        val raw = args.positional(0, "relay-url")
        args.rejectExtraPositionals(1)
        val relay = raw.normalizeRelayUrlOrNull() ?: return Output.invalidRelayUrl(raw)
        return Context.open(dataDir).use { ctx ->
            val ledger = ctx.account().relayAuthLedger
            val before = ledger.allDecisions()[relay.url]
            if (decision == null) ledger.clearDecision(relay.url) else ledger.setDecision(relay.url, decision)
            val now = ledger.allDecisions()[relay.url]
            Output.emit(mapOf("relay" to relay.url, "decision" to now?.name?.lowercase(), "changed" to (now != before)))
            0
        }
    }
}
