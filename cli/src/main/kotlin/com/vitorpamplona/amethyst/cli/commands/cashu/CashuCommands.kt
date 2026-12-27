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
package com.vitorpamplona.amethyst.cli.commands.cashu

import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.commands.route

/**
 * `amy cashu …` — NIP-60 Cashu wallet + NIP-61 nutzaps, driven entirely
 * through the shared `commons` wallet code (CashuWalletOps + CashuWalletReader)
 * so amy exercises the exact path the Android app runs.
 *
 * See `cli/plans/2026-05-28-cashu-cli.md` for the full command surface and the
 * stable `--json` contract.
 */
object CashuCommands {
    val USAGE: String =
        """
        |Cashu wallet (NIP-60 / NIP-61):
        |  cashu wallet create|edit|show|export-key        kind:17375 wallet + kind:10019 nutzap info
        |  cashu wallet stop-nutzaps|start-nutzaps
        |  cashu wallet rotate-key|destroy
        |  cashu mint ping URL / info URL                  stateless /v1/info probe (no account)
        |  cashu mint list [--search TEXT] [--limit N]     mints announced or recommended (NIP-87)
        |  cashu sync [--scrub]                            page every NIP-60/61 event off the relays
        |                                                  into the local store, then report balance;
        |                                                  --scrub drops proofs their mint calls spent
        |  cashu balance [--mint URL] [--sync]             spendable balance from the local store
        |  cashu history [--limit N] [--since TS]          what came in and went out
        |        [--until TS] [--sync]
        |  cashu nutzaps [--pending] [--limit N] [--sync]  nutzaps received, and whether redeemed
        |  cashu receive ln|quotes|complete|cancel         lightning in, through a mint quote
        |  cashu receive token|nutzap-sweep                redeem a cashuB… token, or your nutzaps
        |  cashu send ln|token|nutzap                      pay an invoice, export a token, nutzap
        |  cashu move SATS --from MINT --to MINT           move ecash between mints, over lightning;
        |        [--dry-run]                                --dry-run prints the fee
        |  cashu token show|redeem                         look at a token, or melt it to an address
        |  cashu maintenance scrub|restore|migrate-keysets wallet hygiene
        |  cashu mint-rec show|add|remove                  NIP-87 mint recommendations
        |
        |  `amy cashu GROUP --help` lists each group's flags.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            name = "cashu",
            tail = tail,
            usage = "cashu <wallet|mint|sync|balance|history|nutzaps|receive|send|move|token|maintenance|mint-rec>",
            help = USAGE,
            routes =
                mapOf(
                    "wallet" to { rest -> CashuWalletCommands.dispatch(dataDir, rest) },
                    "mint" to { rest -> CashuMintCommands.dispatch(dataDir, rest) },
                    "sync" to { rest -> CashuSyncCommand.run(dataDir, rest) },
                    "balance" to { rest -> CashuBalanceCommand.run(dataDir, rest) },
                    "receive" to { rest -> CashuReceiveCommands.dispatch(dataDir, rest) },
                    "send" to { rest -> CashuSendCommands.dispatch(dataDir, rest) },
                    "history" to { rest -> CashuHistoryCommand.run(dataDir, rest) },
                    "nutzaps" to { rest -> CashuNutzaps.list(dataDir, rest) },
                    "move" to { rest -> CashuMoveCommand.run(dataDir, rest) },
                    "token" to { rest -> CashuTokenCommands.dispatch(dataDir, rest) },
                    "maintenance" to { rest -> CashuMaintenanceCommands.dispatch(dataDir, rest) },
                    "mint-rec" to { rest -> CashuMintRecCommands.dispatch(dataDir, rest) },
                ),
        )
}
