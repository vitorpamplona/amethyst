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
package com.vitorpamplona.amethyst.commons.ui.wallet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * Pays an invoice through the browser's wallet extension when there is one ([BrowserWallet]):
 * `onPaid` then means paid. Anything else, and every payment without an extension, goes to the
 * browser as a link and, since a page never learns whether a wallet took it, also shows as a QR
 * code and text ([PayElsewhereDialog]); `onPaid` never runs for the same reason.
 */
@Composable
actual fun rememberWalletAppLauncher(): WalletAppLauncher {
    var shown by remember { mutableStateOf<ShownPayment?>(null) }

    shown?.let { payment ->
        PayElsewhereDialog(
            payment.uri,
            onDismiss = {
                shown = null
                payment.onResult(WalletAppResult.Elsewhere)
            },
        )
    }

    return remember { BrowserWalletLauncher { shown = it } }
}

private class ShownPayment(
    val uri: String,
    val onResult: (WalletAppResult) -> Unit,
)

private class BrowserWalletLauncher(
    private val show: (ShownPayment) -> Unit,
) : WalletAppLauncher {
    override fun openPaymentUri(
        uri: String,
        noWalletFound: String,
        onPaid: () -> Unit,
        onError: (String) -> Unit,
    ) = pay(uri, noWalletFound) { result ->
        when (result) {
            is WalletAppResult.Paid, WalletAppResult.HandedOver -> {
                onPaid()
            }

            is WalletAppResult.Failed -> {
                onError(result.message)
            }

            is WalletAppResult.NotConfirmed -> {
                onError(result.message)
            }

            WalletAppResult.Elsewhere -> {}
        }
    }

    override fun pay(
        uri: String,
        noWalletFound: String,
        onResult: (WalletAppResult) -> Unit,
    ) {
        if (uri.startsWith(LIGHTNING, ignoreCase = true) && BrowserWallet.pay(uri.substring(LIGHTNING.length), onResult)) return
        // Only payment links: the browser would run a `javascript:` one.
        if (PAYMENT_SCHEMES.any { uri.startsWith(it, ignoreCase = true) }) openInWallet(uri)
        show(ShownPayment(uri, onResult))
    }
}

private const val LIGHTNING = "lightning:"

private val PAYMENT_SCHEMES = listOf(LIGHTNING, "bitcoin:")
