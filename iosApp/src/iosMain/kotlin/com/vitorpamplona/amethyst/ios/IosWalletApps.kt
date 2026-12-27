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
package com.vitorpamplona.amethyst.ios

import com.vitorpamplona.amethyst.commons.ui.wallet.WalletAppInfo
import com.vitorpamplona.amethyst.commons.ui.wallet.WalletAppProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

/**
 * Whether an installed app opens `lightning:` links, for the screens that offer to pay in a
 * wallet app. `canOpenURL` answers only for a scheme listed in `LSApplicationQueriesSchemes`
 * (project.yml lists `lightning`), and iOS never says which app would open it, so the answer
 * carries no name or icon.
 */
internal class IosWalletApps : WalletAppProbe {
    private val state = MutableStateFlow<WalletAppInfo?>(null)
    override val lightning: StateFlow<WalletAppInfo?> = state.asStateFlow()

    // UIApplication is main-thread only.
    override suspend fun refresh(iconPx: Int) {
        val installed =
            withContext(Dispatchers.Main) {
                val url = NSURL.URLWithString("lightning:") ?: return@withContext false
                UIApplication.sharedApplication.canOpenURL(url)
            }
        state.value = WalletAppInfo(installed = installed)
    }
}
