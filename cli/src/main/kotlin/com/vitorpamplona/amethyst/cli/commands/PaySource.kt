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

import com.vitorpamplona.amethyst.cli.AmyNwcStore
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.DebitWalletStore
import com.vitorpamplona.amethyst.cli.commands.cashu.CashuMelt
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
import com.vitorpamplona.quartz.experimental.clink.pointers.ClinkPointerParser
import com.vitorpamplona.quartz.experimental.clink.pointers.NDebit

/**
 * The wallet a money verb settles a BOLT11 invoice with, as `--with` names it: an `ndebit1…`
 * pointer or a stored one, a stored NWC wallet, or this account's Cashu wallet.
 */
internal sealed interface PaySource {
    /** What the output reports as `paid_with`. */
    val label: String

    data class Debit(
        override val label: String,
        val pointer: NDebit,
    ) : PaySource

    data class Nwc(
        val wallet: NwcWalletEntryNorm,
    ) : PaySource {
        override val label get() = wallet.name
    }

    /** [mint] null: the mint that covers the invoice with fee slack. */
    data class Cashu(
        val mint: String?,
    ) : PaySource {
        override val label get() = "cashu"
    }

    companion object {
        const val SYNTAX = "NDEBIT|debit[:NAME]|nwc[:WALLET]|cashu[:MINT]"

        /** What `--with` [raw] names, checked before anything is sent. Throws [CliFailure]. */
        fun parse(
            dataDir: DataDir,
            raw: String,
        ): PaySource {
            val with = raw.trim()
            val kind = with.substringBefore(':')
            val name = with.substringAfter(':', "").ifBlank { null }
            return when (kind) {
                "nwc" -> nwc(dataDir, name)
                "debit" -> storedDebit(dataDir, name)
                "cashu" -> Cashu(name)
                else -> (ClinkPointerParser.parse(with) as? NDebit)?.takeIf { it.relays.isNotEmpty() }?.let { Debit("debit", it) } ?: throw CliFailure("bad_args", "--with must be $SYNTAX; an ndebit pointer needs a relay")
            }
        }

        private fun nwc(
            dataDir: DataDir,
            name: String?,
        ): PaySource {
            val store = AmyNwcStore(dataDir)
            val stored = store.find(name) ?: throw CliFailure("no_wallet", if (name == null) "no NWC wallet stored; run `amy nwc add URI`" else "no stored NWC wallet named $name")
            return when (val usable = store.usable(stored)) {
                is AmyNwcStore.Usable.Broken -> throw CliFailure("bad_wallet", usable.message)
                is AmyNwcStore.Usable.Ok -> Nwc(usable.entry)
            }
        }

        private fun storedDebit(
            dataDir: DataDir,
            name: String?,
        ): PaySource {
            val stored = DebitWalletStore(dataDir).find(name) ?: throw CliFailure("no_wallet", if (name == null) "no debit pointer stored; run `amy debit add NDEBIT`" else "no stored debit pointer named $name")
            val pointer = stored.normalize()?.pointer?.takeIf { it.relays.isNotEmpty() } ?: throw CliFailure("bad_wallet", "stored debit pointer ${stored.name} is not valid; remove it and add it again")
            return Debit(stored.name, pointer)
        }
    }

    /**
     * Pays [bolt11] once and never again: the fields of [PayOutcome]. [nwc] is the service a
     * command that pays several invoices shares, required for [Nwc]. [metadata] names the payee to
     * an NWC wallet that keeps it.
     */
    suspend fun pay(
        ctx: Context,
        dataDir: DataDir,
        bolt11: String,
        timeoutMs: Long,
        nwc: NwcWalletService?,
        metadata: Map<String, Any?>? = null,
    ): Map<String, Any?> =
        when (this) {
            is Debit -> DebitCommands.settleFields(DebitCommands.settle(ctx, pointer, timeoutMs) { it.payInvoice(bolt11, null) }, label)
            is Nwc -> NwcCommands.settleFields(checkNotNull(nwc), wallet, bolt11, metadata)
            is Cashu -> CashuMelt.pay(ctx, dataDir, bolt11, mint).fields()
        }
}
