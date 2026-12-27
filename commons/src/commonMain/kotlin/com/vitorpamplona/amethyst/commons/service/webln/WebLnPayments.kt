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
package com.vitorpamplona.amethyst.commons.service.webln

import com.vitorpamplona.amethyst.commons.service.InvoicePayments
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What became of a payment handed to the browser's wallet. */
sealed interface WebLnOutcome {
    /** The wallet paid: [preimage] is its receipt. */
    data class Paid(
        val preimage: String,
    ) : WebLnOutcome

    /** The user said no in the wallet. */
    data object Declined : WebLnOutcome

    /**
     * The wallet failed, answered without a receipt, or has not answered ([reason] is null then).
     * The money may still have left, so nothing pays again on its own.
     */
    data class Unconfirmed(
        val reason: String?,
    ) : WebLnOutcome

    /** The wallet was never asked to pay; the user was shown how to pay from another one. */
    data object Elsewhere : WebLnOutcome
}

/** What the screen shows while [WebLnPayments] works; the user's button calls [close]. */
sealed class WebLnPrompt(
    val invoice: String,
) {
    internal val closed = Job()

    fun close() {
        closed.complete()
    }

    /** The wallet is asked to talk to this site. [close] gives up on it and pays elsewhere. */
    class Connecting(
        invoice: String,
    ) : WebLnPrompt(invoice)

    /** The wallet has the invoice. [close] stops waiting for it; it can't take the request back. */
    class Paying(
        invoice: String,
    ) : WebLnPrompt(invoice)

    /** The wallet won't be used: the invoice shows for another one. */
    class Elsewhere(
        invoice: String,
    ) : WebLnPrompt(invoice)

    /** How a payment ended that no caller is there to report. */
    class Ended(
        invoice: String,
        val outcome: WebLnOutcome,
    ) : WebLnPrompt(invoice)
}

/**
 * Pays invoices with the wallet extension of the browser, one after another, each confirmed by the
 * user in the extension.
 *
 * It never sends an invoice twice while the wallet still owes an answer to the first time, and
 * never retries by itself. It lives as long as the page, so an answer that comes after the note or
 * dialog that asked is gone still counts. Every call and [scope] stay on one thread.
 */
class WebLnPayments(
    private val bridge: WebLnBridge,
    private val scope: CoroutineScope,
) {
    private class Payment(
        val invoice: String,
        var onOutcome: ((WebLnOutcome) -> Unit)?,
    ) {
        /** Set once the wallet was asked. */
        var answer: Deferred<WebLnOutcome>? = null

        /** The user stopped waiting for [answer]. */
        var released = false
    }

    private val running = mutableMapOf<String, Payment>()
    private val paid = mutableMapOf<String, WebLnOutcome.Paid>()
    private val turn = Mutex()

    private val currentPrompt = MutableStateFlow<WebLnPrompt?>(null)
    val prompt: StateFlow<WebLnPrompt?> = currentPrompt.asStateFlow()

    /** An extension is there and takes [invoice]: a BOLT-11 with an amount, since WebLN has no way to give one. */
    fun canPay(invoice: String): Boolean = invoice.startsWith("lnbc", ignoreCase = true) && bridge.isAvailable() && InvoicePayments.amountSats(invoice) > 0

    /**
     * Pays [invoice] when its turn comes. [onOutcome] may run twice: [WebLnOutcome.Unconfirmed]
     * when the user stops waiting, then [WebLnOutcome.Paid] if the wallet pays after all. Without
     * it, what went wrong shows as a [WebLnPrompt.Ended].
     */
    fun pay(
        invoice: String,
        onOutcome: ((WebLnOutcome) -> Unit)? = null,
    ) {
        val key = invoice.lowercase()
        paid[key]?.let {
            onOutcome?.invoke(it)
            return
        }
        val before = running[key]
        if (before != null) {
            // Already with the wallet or in line: the newest asker hears the answer.
            before.onOutcome = onOutcome
            if (before.released) {
                before.released = false
                scope.launch { turn.withLock { settle(before) } }
            }
            return
        }
        val payment = Payment(invoice, onOutcome)
        running[key] = payment
        scope.launch {
            turn.withLock {
                if (connect(invoice)) {
                    payment.answer = scope.async { send(invoice) }
                    settle(payment)
                } else {
                    val elsewhere = WebLnPrompt.Elsewhere(invoice)
                    showing(elsewhere) { elsewhere.closed.join() }
                    finish(payment, WebLnOutcome.Elsewhere)
                }
            }
        }
    }

    /** False when the wallet refused, or the user would rather not wait for it. */
    private suspend fun connect(invoice: String): Boolean {
        val enabling =
            scope.async {
                try {
                    bridge.enable()
                    true
                } catch (e: WebLnException) {
                    Log.w(TAG, "The browser wallet did not connect", e)
                    false
                }
            }
        val connecting = WebLnPrompt.Connecting(invoice)
        val connected =
            showing(connecting) {
                select {
                    // First, so a wallet that is ready and a close at once still end in "elsewhere".
                    connecting.closed.onJoin { false }
                    enabling.onAwait { it }
                }
            }
        // A late yes must not lead to a payment.
        if (!connected) enabling.cancel()
        return connected
    }

    private suspend fun send(invoice: String): WebLnOutcome =
        try {
            val preimage = bridge.sendPayment(invoice)
            if (preimage.isBlank()) WebLnOutcome.Unconfirmed(null) else WebLnOutcome.Paid(preimage)
        } catch (e: WebLnException) {
            Log.w(TAG, "The browser wallet did not pay", e)
            if (USER_DECLINED.containsMatchIn(e.message.orEmpty())) WebLnOutcome.Declined else WebLnOutcome.Unconfirmed(e.message?.ifBlank { null })
        }

    /** Waits for the wallet's answer until the user has had enough; the next payment then gets its turn. */
    private suspend fun settle(payment: Payment) {
        val answer = payment.answer ?: return
        val paying = WebLnPrompt.Paying(payment.invoice)
        val outcome =
            showing(paying) {
                select<WebLnOutcome?> {
                    answer.onAwait { it }
                    paying.closed.onJoin { null }
                }
            }
        if (outcome != null) {
            finish(payment, outcome)
            if (payment.onOutcome == null && outcome !is WebLnOutcome.Paid) {
                val ended = WebLnPrompt.Ended(payment.invoice, outcome)
                showing(ended) { ended.closed.join() }
            }
            return
        }

        payment.released = true
        payment.onOutcome?.invoke(WebLnOutcome.Unconfirmed(null))
        scope.launch {
            val late = answer.await()
            // Asked again meanwhile: whoever waits now reports it.
            if (!payment.released || running[payment.invoice.lowercase()] !== payment) return@launch
            // Anything but a payment was already told as not confirmed.
            if (late !is WebLnOutcome.Paid) payment.onOutcome = null
            finish(payment, late)
        }
    }

    private fun finish(
        payment: Payment,
        outcome: WebLnOutcome,
    ) {
        val key = payment.invoice.lowercase()
        running.remove(key)
        if (outcome is WebLnOutcome.Paid) paid[key] = outcome
        payment.onOutcome?.invoke(outcome)
    }

    private suspend fun <T> showing(
        prompt: WebLnPrompt,
        block: suspend () -> T,
    ): T {
        currentPrompt.value = prompt
        try {
            return block()
        } finally {
            currentPrompt.value = null
        }
    }

    companion object {
        private const val TAG = "WebLnPayments"

        // WebLN has no error codes; wallets say it in words ("User rejected").
        private val USER_DECLINED =
            Regex("user (has )?(rejected|denied|declined|cancell?ed|aborted)|(rejected|denied|declined|cancell?ed|aborted) by (the )?user", RegexOption.IGNORE_CASE)
    }
}
