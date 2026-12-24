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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointInfo
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointResolver
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlForm
import com.vitorpamplona.quartz.nip57Zaps.validate.ZapReceiptValidator

/**
 * Whether a NIP-57 receipt (kind 9735) is real: signed by the recipient's LNURL provider's
 * advertised `nostrPubkey`, for the amount its request asked (Appendix F). Anyone can publish
 * a receipt naming any zapper, so a receipt that fails is a forgery and is not counted.
 *
 * `LocalCache` judges every receipt it consumes with this; `amy notifications` judges the
 * receipts it lists the same way, so a forged zap shows as real in neither.
 */
object ZapReceiptCheck {
    sealed interface Verdict {
        /** The provider vouches for it. [lnurlMismatch]: the request's `lnurl` tag names another LNURL, which NIP-57 only says SHOULD match. */
        data class Valid(
            val lnurlMismatch: Boolean = false,
        ) : Verdict

        /** A MUST check failed: a wrong signer, a missing or unreadable invoice or request, a wrong amount. */
        data class Forged(
            val reason: ZapReceiptValidator.Result.Reason,
            val detail: String? = null,
        ) : Verdict

        /**
         * Nothing can vouch for it: the recipient has no Lightning address on file, it is
         * malformed, or the provider could not be reached. Show it, but do not count it.
         */
        data class Unverifiable(
            val why: String,
        ) : Verdict
    }

    /** Judges [receipt] against the provider's [info] for the recipient whose LNURL is [recipientLnurl]. */
    fun judge(
        receipt: ZapReceiptEvent,
        info: LnurlEndpointInfo,
        recipientLnurl: String?,
    ): Verdict =
        when (val result = ZapReceiptValidator.validate(receipt = receipt, expectedNostrPubkey = info.nostrPubkey, expectedLnurl = recipientLnurl)) {
            ZapReceiptValidator.Result.Valid -> {
                Verdict.Valid()
            }

            is ZapReceiptValidator.Result.Invalid -> {
                if (result.reason == ZapReceiptValidator.Result.Reason.MISMATCHED_LNURL) {
                    Verdict.Valid(lnurlMismatch = true)
                } else {
                    Verdict.Forged(result.reason, result.detail)
                }
            }
        }

    /**
     * Looks up the recipient's provider through [resolver] and judges [receipt]. The recipient
     * is the receipt's `p`; [recipientLnurl] is their `lud16` or `lud06` from their profile.
     */
    suspend fun verify(
        receipt: ZapReceiptEvent,
        recipientLnurl: String?,
        resolver: LnurlEndpointResolver,
    ): Verdict {
        val lnurl = recipientLnurl?.takeIf { it.isNotBlank() } ?: return Verdict.Unverifiable("recipient has no lightning address on file")
        val url = LnurlForm.toUrl(lnurl) ?: return Verdict.Unverifiable("recipient lightning address is malformed")
        val info = resolver.resolve(url) ?: return Verdict.Unverifiable("could not reach the recipient's LNURL service")
        return judge(receipt, info, lnurl)
    }
}
