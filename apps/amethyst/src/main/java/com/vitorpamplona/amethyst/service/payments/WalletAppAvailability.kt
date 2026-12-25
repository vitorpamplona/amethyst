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
package com.vitorpamplona.amethyst.service.payments

import android.content.Context
import com.vitorpamplona.amethyst.commons.ui.wallet.WalletAppInfo
import com.vitorpamplona.amethyst.commons.ui.wallet.WalletAppProbe
import com.vitorpamplona.amethyst.service.payments.IntentHandlers.defaultActivity
import com.vitorpamplona.amethyst.service.payments.IntentHandlers.label
import com.vitorpamplona.amethyst.service.payments.IntentHandlers.loadIcon
import com.vitorpamplona.amethyst.service.payments.IntentHandlers.packageName
import com.vitorpamplona.amethyst.service.payments.IntentHandlers.queryActivities
import com.vitorpamplona.amethyst.service.payments.IntentHandlers.viewIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Which installed app a `lightning:` hand-off ([com.vitorpamplona.amethyst.commons.ui.wallet.openWalletUri])
 * would open. The manifest's `<queries>` block declares the `lightning` scheme, so Android 11+
 * package visibility lets the query see wallet apps. Amethyst itself is left out, should it
 * ever register for the scheme: handing an invoice to ourselves is not paying in another app.
 */
class WalletAppAvailability(
    private val context: Context,
) : WalletAppProbe {
    private val state = MutableStateFlow<WalletAppInfo?>(null)
    override val lightning: StateFlow<WalletAppInfo?> = state.asStateFlow()

    override suspend fun refresh(iconPx: Int) {
        state.value = withContext(Dispatchers.IO) { probe(iconPx) }
    }

    private fun probe(iconPx: Int): WalletAppInfo {
        val pm = context.packageManager
        // Any invoice text: the filters match on the scheme alone.
        val intent = viewIntent(PROBE_URI)
        val handlers = queryActivities(pm, intent).filter { it.packageName() != context.packageName }
        if (handlers.isEmpty()) return WalletAppInfo(installed = false)

        val chosen = defaultActivity(pm, intent, handlers) ?: return WalletAppInfo(installed = true)
        return WalletAppInfo(
            installed = true,
            label = label(pm, chosen),
            icon = loadIcon(pm, chosen, iconPx),
        )
    }

    private companion object {
        const val PROBE_URI = "lightning:lnbc1"
    }
}
