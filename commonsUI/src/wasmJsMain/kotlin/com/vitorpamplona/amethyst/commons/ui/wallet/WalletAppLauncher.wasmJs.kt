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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.ui.wallet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.js.ExperimentalWasmJsInterop

/**
 * Hands the payment link to the browser and, since a page never learns whether a wallet took it,
 * also shows the payment as a QR code and text ([PayElsewhereDialog]). `onPaid` never runs for the
 * same reason.
 */
@Composable
actual fun rememberWalletAppLauncher(): WalletAppLauncher {
    var shown by remember { mutableStateOf<String?>(null) }

    shown?.let { uri -> PayElsewhereDialog(uri, onDismiss = { shown = null }) }

    return remember {
        WalletAppLauncher { uri, _, _, _ ->
            // Only payment links: the browser would run a `javascript:` one.
            if (PAYMENT_SCHEMES.any { uri.startsWith(it, ignoreCase = true) }) openInWallet(uri)
            shown = uri
        }
    }
}

private val PAYMENT_SCHEMES = listOf("lightning:", "bitcoin:")

// In a hidden frame: a browser with no wallet registered shows its error page there, not over the app.
private fun openInWallet(uri: String): Unit =
    js(
        """{
            const frame = document.createElement('iframe')
            frame.style.display = 'none'
            frame.src = uri
            document.body.appendChild(frame)
            setTimeout(() => frame.remove(), 3000)
        }""",
    )
