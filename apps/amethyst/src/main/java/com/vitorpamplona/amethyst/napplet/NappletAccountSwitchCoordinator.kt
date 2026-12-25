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
package com.vitorpamplona.amethyst.napplet

import android.content.Context
import android.content.Intent
import com.vitorpamplona.amethyst.commons.account.AccountInfo
import com.vitorpamplona.amethyst.commons.connectedApps.consent.ConsentQueue
import kotlinx.coroutines.flow.StateFlow

/**
 * Bridges [NappletBrokerService] to the main-process account picker ([NappletAccountSwitchActivity]).
 * The untrusted `:napplet` process never receives account metadata or pubkeys: it asks the broker to
 * switch accounts, the broker suspends here while the main-process dialog lets the user choose, and
 * dismissing without a choice resolves to `null` (no switch).
 */
object NappletAccountSwitchCoordinator {
    private val queue = ConsentQueue<Unit, AccountInfo?>(unanswered = null)

    val pending: StateFlow<List<ConsentQueue.Request<Unit, AccountInfo?>>> = queue.pending

    fun hasPending(): Boolean = queue.pending.value.isNotEmpty()

    suspend fun requestSwitch(context: Context): AccountInfo? = queue.ask(Unit, onQueued = { show(context) })

    private fun show(context: Context) {
        val _ =
            runCatching {
                context.startActivity(
                    Intent(context, NappletAccountSwitchActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
    }

    fun complete(
        token: String,
        account: AccountInfo,
    ) = queue.answer(token, account)

    fun cancel(token: String) = queue.dismiss(token)
}
