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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.commands.PayOutcome
import com.vitorpamplona.amethyst.cli.commands.route
import com.vitorpamplona.amethyst.cli.lnurlTransport
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltNotPaidException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltUnconfirmedException
import com.vitorpamplona.amethyst.commons.cashu.ops.describeMintError
import com.vitorpamplona.amethyst.commons.notices.CashuRedeemNotice
import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.describe
import com.vitorpamplona.amethyst.commons.service.cashu.melt.MeltProcessor
import com.vitorpamplona.amethyst.commons.service.http.SendOnceMintTransport
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.quartz.nip60Cashu.mintApi.CashuMintOperations
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpClient
import com.vitorpamplona.quartz.nip60Cashu.mintApi.ProofState
import com.vitorpamplona.quartz.nip60Cashu.p2pk.P2PK
import com.vitorpamplona.quartz.nip60Cashu.token.CashuToken
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenB64Parser
import kotlinx.coroutines.CancellationException

/** `amy cashu token <show|redeem>`: a cashuA/cashuB token somebody sent, without a wallet. */
internal object CashuTokenCommands {
    val USAGE: String =
        """
        |Cashu tokens (cashuA / cashuB strings):
        |  cashu token show TOKEN [--check]        mint, amount, memo and P2PK lock; --check asks the
        |                                           mint whether it was spent (no account needed)
        |  cashu token redeem TOKEN [--to LUD16]   melt it to a lightning address (your profile's by
        |        [--dry-run]                        default) without a wallet; --dry-run prints what
        |                                           arrives and the fee. `receive token` keeps it as ecash
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            name = "cashu token",
            tail = tail,
            usage = "cashu token <show|redeem>",
            help = USAGE,
            routes =
                mapOf(
                    "show" to { rest -> show(rest) },
                    "redeem" to { rest -> redeem(dataDir, rest) },
                ),
        )

    private val okhttp by lazy { LocalOnly.httpClientBuilder().build() }

    private fun parse(raw: String): List<CashuToken> = requireNotNull(CashuTokenB64Parser.parse(raw.trim().removePrefix("cashu:"))?.ifEmpty { null }) { "could not parse cashu token" }

    private suspend fun show(rest: Array<String>): Int {
        val args = Args(rest)
        val tokens = parse(args.positional(0, "token"))
        val check = args.bool("check")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val states =
            if (check) {
                try {
                    // The token names the mint, not the user: the private-address block stays on,
                    // unless this run may only reach private addresses anyway.
                    tokens.map { CashuMintOperations(MintHttpClient(it.mint, userConfigured = LocalOnly.enabled, transport = SendOnceMintTransport { okhttp })).checkStates(it.proofs) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return Output.error("mint_unreachable", describeMintError(e))
                }
            } else {
                null
            }
        Output.emit(
            mapOf(
                "amount" to tokens.sumOf { it.totalAmount },
                "unit" to (tokens.first().unit ?: "sat"),
                "memo" to tokens.firstNotNullOfOrNull { it.memo },
                "spent" to states?.let { list -> tokens.zip(list).any { (token, state) -> token.proofs.any { state[it.secret] == ProofState.SPENT } } },
                "tokens" to
                    tokens.mapIndexed { i, token ->
                        val byState = states?.get(i)
                        mapOf(
                            "mint_url" to token.mint,
                            "amount" to token.totalAmount,
                            "proofs_count" to token.proofs.size,
                            "locked_to" to token.proofs.mapNotNull { P2PK.parseSecret(it.secret)?.pubKeyHex }.distinct(),
                            "spent_amount" to byState?.let { state -> token.proofs.filter { state[it.secret] == ProofState.SPENT }.sumOf { it.amount } },
                            "pending_amount" to byState?.let { state -> token.proofs.filter { state[it.secret] == ProofState.PENDING }.sumOf { it.amount } },
                        )
                    },
            ),
        )
        return 0
    }

    private suspend fun redeem(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val tokens = parse(args.positional(0, "token"))
        val to = args.flag("to")
        val dryRun = args.bool("dry-run")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(1)
        // One melt per mint would be several payments with several outcomes.
        if (tokens.size > 1) return Output.error("bad_args", "this token holds ecash of ${tokens.size} mints or keysets; redeem it into the wallet with `amy cashu receive token`")
        val token = tokens.single()
        if (token.unit != null && token.unit != "sat") return Output.error("bad_args", "this token is in ${token.unit}, not sats")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val address =
                to ?: ctx
                    .profileOf(ctx.identity.pubKeyHex)
                    ?.contactMetaData()
                    ?.lud16
                    ?.ifBlank { null } ?: return Output.error("no_address", "your profile has no lightning address; pass --to")
            val processor = MeltProcessor()
            val ownMints =
                ctx
                    .cashuSnapshot()
                    .mints
                    .toSet() + if (LocalOnly.enabled) setOf(token.mint) else emptySet()
            val plan =
                try {
                    processor.plan(token, address, SendOnceMintTransport { ctx.okhttp }, ctx.lnurlTransport(), knownWalletMints = ownMints)
                } catch (e: LightningInvoiceResolver.LightningAddressError) {
                    return Output.error("quote_failed", describe(e))
                }
            val fields = mapOf("to" to address, "token_amount_sats" to token.totalAmount, "amount_sats" to plan.sats, "fee_reserve_sats" to plan.feeSats, "mint_url" to token.mint)
            if (dryRun) {
                Output.emit(mapOf("dry_run" to true) + fields)
                return 0
            }
            return try {
                processor.pay(plan)
                Output.emit(fields + mapOf("paid" to true, "invoice" to plan.invoice))
                0
            } catch (e: MeltUnconfirmedException) {
                PayOutcome.unconfirmed("${CashuMelt.describe(e)}; `amy cashu token show --check` tells whether the token was spent", fields)
            } catch (e: MeltNotPaidException) {
                Output.error("payment_failed", CashuMelt.describe(e), fields)
            }
        }
    }

    private fun describe(e: LightningInvoiceResolver.LightningAddressError): String =
        when (val notice = e.notice) {
            is CashuRedeemNotice.Failed -> notice.detail
            is CashuRedeemNotice.UnsafeMintUrl -> notice.detail
            is InvoiceNotice -> notice.describe()
            else -> null
        } ?: e.notice.toString()
}
