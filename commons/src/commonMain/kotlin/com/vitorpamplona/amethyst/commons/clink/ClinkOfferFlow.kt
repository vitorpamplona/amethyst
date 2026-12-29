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
import com.vitorpamplona.quartz.experimental.clink.client.OfferClient
import com.vitorpamplona.quartz.experimental.clink.offers.OfferErrorCode
import com.vitorpamplona.quartz.experimental.clink.offers.OfferEvent
import com.vitorpamplona.quartz.experimental.clink.offers.OfferResponse
import com.vitorpamplona.quartz.experimental.clink.pointers.ClinkPointerParser
import com.vitorpamplona.quartz.experimental.clink.pointers.NOffer
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Paying a CLINK offer (`noffer`), the payer side: ask the service for an invoice (kind 21001),
 * follow a moved offer, and check the invoice's amount before anything pays it. The offer
 * card, the Send Payment screen and `amy offer` all go through here.
 *
 * Consume-only: Amethyst never answers offer requests, it only asks.
 */
object ClinkOfferFlow {
    const val DEFAULT_TIMEOUT_MS = 30_000L

    /** What one request got back. */
    sealed interface Reply {
        data class Answered(
            val requestId: HexKey,
            val response: OfferResponse,
        ) : Reply

        /** Nothing came back in time. */
        data object NoReply : Reply

        /** A reply came that could not be decrypted or parsed (a buggy or hostile service). */
        data object Unreadable : Reply

        /** The pointer names no relay to reach. */
        data object NoRelay : Reply
    }

    /**
     * Asks [offer]'s service for an invoice of [amountSats] (null: the pointer's own price).
     *
     * The request is signed with a fresh throwaway key, as the reference SDK, Zeus and Stacker
     * News do: the round-trip is self-contained (the reply is encrypted back to that key), so
     * there is no reason to show the user's identity to every service they pay. Payer identity,
     * when needed, travels in [payerData], not in the transport key.
     */
    suspend fun request(
        transport: ClinkTransport,
        offer: NOffer,
        amountSats: Long?,
        payerData: Map<String, Any?>? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Reply {
        val relays = offer.relays.toSet()
        if (relays.isEmpty()) return Reply.NoRelay

        // Off the Main thread: the keygen, NIP-44 encryption and signing are crypto-heavy and
        // the UI calls this from a Compose scope.
        return withContext(Dispatchers.IO) {
            val client = OfferClient(offer, NostrSignerInternal(KeyPair()))
            val request = client.requestInvoice(amountSats = amountSats, payerData = payerData)
            val reply = transport.roundTrip(request, relays, client.responseFilter(request.id), timeoutMs) ?: return@withContext Reply.NoReply
            if (reply !is OfferEvent || !reply.isReplyFrom(offer, request.id)) return@withContext Reply.Unreadable
            try {
                Reply.Answered(request.id, client.parseResponse(reply))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Reply.Unreadable
            }
        }
    }

    /** Where fetching an invoice ended. [offer] is the pointer last asked, after any move. */
    sealed interface Result {
        val offer: NOffer

        /** An invoice, with [check] saying whether it may be paid as is. */
        data class Invoice(
            override val offer: NOffer,
            val requestId: HexKey,
            val bolt11: String,
            val amountSats: Long?,
            val check: OfferInvoiceAmount,
            val moves: Int,
        ) : Result

        /** The service said no; [response] carries its code, message and, for a bad amount, the range it takes. */
        data class Refused(
            override val offer: NOffer,
            val requestId: HexKey,
            val response: OfferResponse,
        ) : Result {
            val invalidAmount get() = response.code == OfferErrorCode.INVALID_AMOUNT
        }

        data class NoReply(
            override val offer: NOffer,
        ) : Result

        data class Unreadable(
            override val offer: NOffer,
        ) : Result

        data class NoRelay(
            override val offer: NOffer,
        ) : Result

        /** Moved more than the caller follows; [response] is the last "Expired or Moved" reply, its message included. */
        data class TooManyMoves(
            override val offer: NOffer,
            val requestId: HexKey,
            val response: OfferResponse,
        ) : Result
    }

    /**
     * Requests an invoice from [offer], following an "Expired or Moved" reply's replacement
     * pointer up to [maxMoves] times, and checks the invoice against the amount asked: the
     * service picks the invoice, so its amount is not trusted ([OfferInvoiceAmount.check]).
     * [amountFor] is the amount to ask each pointer for (null: its own price).
     */
    suspend fun fetchInvoice(
        transport: ClinkTransport,
        offer: NOffer,
        amountFor: (NOffer) -> Long?,
        payerData: Map<String, Any?>? = null,
        maxMoves: Int = 1,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result {
        var current = offer
        var moves = 0
        while (true) {
            val amount = amountFor(current)
            val answered =
                when (val reply = request(transport, current, amount, payerData, timeoutMs)) {
                    is Reply.Answered -> reply
                    Reply.NoReply -> return Result.NoReply(current)
                    Reply.Unreadable -> return Result.Unreadable(current)
                    Reply.NoRelay -> return Result.NoRelay(current)
                }
            val response = answered.response
            val bolt11 = response.bolt11
            if (bolt11 != null) {
                return Result.Invoice(current, answered.requestId, bolt11, amount, OfferInvoiceAmount.check(current, amount, bolt11), moves)
            }
            val movedTo = movedTo(response)
            if (movedTo == null) return Result.Refused(current, answered.requestId, response)
            if (moves >= maxMoves) return if (maxMoves == 0) Result.Refused(current, answered.requestId, response) else Result.TooManyMoves(current, answered.requestId, response)
            current = movedTo
            moves++
        }
    }

    /** The replacement pointer an "Expired or Moved" reply names, if it parses. */
    fun movedTo(response: OfferResponse): NOffer? =
        if (response.code == OfferErrorCode.EXPIRED_OR_MOVED) {
            response.latest?.let { ClinkPointerParser.parse(it) as? NOffer }
        } else {
            null
        }
}
