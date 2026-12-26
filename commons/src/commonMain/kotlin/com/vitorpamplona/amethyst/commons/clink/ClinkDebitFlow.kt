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
package com.vitorpamplona.amethyst.commons.clink

import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.experimental.clink.client.DebitClient
import com.vitorpamplona.quartz.experimental.clink.debits.DebitEvent
import com.vitorpamplona.quartz.experimental.clink.debits.DebitFrequency
import com.vitorpamplona.quartz.experimental.clink.debits.DebitResponse
import com.vitorpamplona.quartz.experimental.clink.pointers.NDebit
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Spending through a CLINK debit pointer (`ndebit`, kind 21002): ask the wallet to pay an
 * invoice or to authorize a budget. The zap button, the offer card, the Wallet screen and
 * `amy debit`/`amy zap --with NDEBIT` all go through here. It moves real sats, so it runs only
 * after an explicit confirmation.
 *
 * Debits sign with the account's own key, unlike offer requests ([ClinkOfferFlow]): the wallet
 * authorizes against one stable identity, so a budget covers repeat debits instead of
 * prompting on every payment.
 */
object ClinkDebitFlow {
    const val DEFAULT_TIMEOUT_MS = 30_000L

    sealed interface Reply {
        data class Replied(
            val requestId: HexKey,
            val response: DebitResponse,
        ) : Reply

        data object NoReply : Reply

        /** A reply came that could not be decrypted or parsed. */
        data object Unreadable : Reply

        data object NoRelay : Reply

        /** The decrypted response, or null for every way of not getting one. */
        fun responseOrNull(): DebitResponse? = (this as? Replied)?.response
    }

    suspend fun payInvoice(
        transport: ClinkTransport,
        signer: NostrSigner,
        pointer: NDebit,
        bolt11: String,
        amountSats: Long? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Reply = send(transport, signer, pointer, timeoutMs) { it.payInvoice(bolt11, amountSats) }

    /** Omit [frequency] for a one-time budget; otherwise it recurs every `frequency`. */
    suspend fun requestBudget(
        transport: ClinkTransport,
        signer: NostrSigner,
        pointer: NDebit,
        amountSats: Long,
        frequency: DebitFrequency? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Reply = send(transport, signer, pointer, timeoutMs) { it.requestBudget(amountSats, frequency) }

    /** Builds a request with [build], sends it to the pointer's relays and reads the wallet's reply. */
    suspend fun send(
        transport: ClinkTransport,
        signer: NostrSigner,
        pointer: NDebit,
        timeoutMs: Long,
        build: suspend (DebitClient) -> DebitEvent,
    ): Reply {
        val relays = pointer.relays.toSet()
        if (relays.isEmpty()) return Reply.NoRelay
        // Off the Main thread: building the request signs and NIP-44 encrypts.
        return withContext(Dispatchers.IO) {
            val client = DebitClient(pointer, signer)
            val request = build(client)
            val reply = transport.roundTrip(request, relays, client.responseFilter(request.id), timeoutMs) ?: return@withContext Reply.NoReply
            if (reply !is DebitEvent || reply.requestId() != request.id) return@withContext Reply.Unreadable
            // An undecryptable or malformed reply is no usable answer, not a crash: an uncaught
            // decode error would leave the calling UI hung.
            try {
                Reply.Replied(request.id, client.parseResponse(reply))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Reply.Unreadable
            }
        }
    }
}
