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

import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.utils.toDoubleValue

/** What a BOLT11 invoice says of itself, read locally: what a verb shows before it pays one. */
internal class InvoiceInfo(
    /** Null when the invoice names no amount: the payer picks it. */
    val millisats: Long?,
    val description: String?,
    val expiresAt: Long,
) {
    val sats: Long? get() = millisats?.let { it / 1000 }

    companion object {
        /** Null when [bolt11] is not a readable invoice. */
        fun of(bolt11: String): InvoiceInfo? {
            val details = LnInvoiceUtil.parseDetails(bolt11) ?: return null
            // getAmountInSats throws on an invoice with no amount.
            val sats = runCatching { LnInvoiceUtil.getAmountInSats(bolt11).toDoubleValue() }.getOrNull()
            return InvoiceInfo(sats?.takeIf { it > 0 }?.let { (it * 1000).toLong() }, details.description?.ifBlank { null }, details.expiresAt())
        }
    }
}
