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
package com.vitorpamplona.amethyst.commons.ui.components.toasts

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.notices.ActionFailed
import com.vitorpamplona.amethyst.commons.notices.Bolt12OfferNotice
import com.vitorpamplona.amethyst.commons.notices.CashuRedeemNotice
import com.vitorpamplona.amethyst.commons.notices.ConcordNotice
import com.vitorpamplona.amethyst.commons.notices.MarmotNotice
import com.vitorpamplona.amethyst.commons.notices.PostNotSent
import com.vitorpamplona.amethyst.commons.notices.SignerNotice
import com.vitorpamplona.amethyst.commons.notices.UserNotice

/** A typed [UserNotice] from headless code, worded by `NoticeDialog`. */
@Immutable
class NoticeToastMsg(
    val notice: UserNotice,
) : ToastMsg(notice.severity()) {
    /** Notices are value types, so the same notice twice is the same message. */
    override val dedupeKey: Any get() = notice
}

/** A notice that says something worked: shown as a brief snackbar, not a dialog. */
fun UserNotice.isConfirmation(): Boolean =
    when (this) {
        Bolt12OfferNotice.PaymentSent, ConcordNotice.ChannelKeyRotated, is CashuRedeemNotice.Redeemed, MarmotNotice.ResetDone -> true
        else -> false
    }

/** Confirmations read as information, failures with a cause as errors, the rest as warnings. */
private fun UserNotice.severity(): ToastSeverity =
    when {
        isConfirmation() -> ToastSeverity.INFO
        else -> severityOfFailure()
    }

private fun UserNotice.severityOfFailure(): ToastSeverity =
    when (this) {
        is SignerNotice.Failed, is ActionFailed, is PostNotSent -> ToastSeverity.ERROR
        else -> ToastSeverity.WARNING
    }
