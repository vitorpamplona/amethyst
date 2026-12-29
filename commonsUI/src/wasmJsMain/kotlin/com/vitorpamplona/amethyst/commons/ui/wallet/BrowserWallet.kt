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

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.browser_wallet
import com.vitorpamplona.amethyst.commons.resources.browser_wallet_confirm
import com.vitorpamplona.amethyst.commons.resources.browser_wallet_declined
import com.vitorpamplona.amethyst.commons.resources.browser_wallet_unconfirmed
import com.vitorpamplona.amethyst.commons.resources.browser_wallet_unconfirmed_reason
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.pay_elsewhere_title
import com.vitorpamplona.amethyst.commons.service.webln.WebLnOutcome
import com.vitorpamplona.amethyst.commons.service.webln.WebLnPayments
import com.vitorpamplona.amethyst.commons.service.webln.WebLnPrompt
import com.vitorpamplona.amethyst.commons.service.webln.WindowWebLn
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.js.ExperimentalWasmJsInterop

/** The browser's wallet extension (WebLN), for the whole page: it answers after the screen that asked may be gone. */
object BrowserWallet {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val payments = WebLnPayments(WindowWebLn, scope)

    internal val prompt: StateFlow<WebLnPrompt?> get() = payments.prompt

    /** Hands [invoice] to the extension. False when there is none, or it can't take this invoice. */
    fun pay(invoice: String): Boolean {
        if (!payments.canPay(invoice)) return false
        payments.pay(invoice)
        return true
    }

    /** As [pay], telling [onResult] what became of it; see [WebLnPayments.pay] on hearing twice. */
    internal fun pay(
        invoice: String,
        onResult: (WalletAppResult) -> Unit,
    ): Boolean {
        if (!payments.canPay(invoice)) return false
        payments.pay(invoice) { outcome -> scope.launch { onResult(outcome.toResult()) } }
        return true
    }

    private suspend fun WebLnOutcome.toResult(): WalletAppResult =
        when (this) {
            is WebLnOutcome.Paid -> {
                WalletAppResult.Paid(preimage)
            }

            WebLnOutcome.Declined -> {
                WalletAppResult.Failed(loadStringRes(Res.string.browser_wallet_declined))
            }

            is WebLnOutcome.Unconfirmed -> {
                val said = reason
                WalletAppResult.NotConfirmed(
                    if (said == null) loadStringRes(Res.string.browser_wallet_unconfirmed) else loadStringRes(Res.string.browser_wallet_unconfirmed_reason, said),
                )
            }

            WebLnOutcome.Elsewhere -> {
                WalletAppResult.Elsewhere
            }
        }
}

/** Says that the browser has a wallet extension. Without one nothing is known: something may still open `lightning:` links. */
class BrowserWalletProbe : WalletAppProbe {
    private val state = MutableStateFlow<WalletAppInfo?>(null)
    override val lightning: StateFlow<WalletAppInfo?> = state.asStateFlow()

    override suspend fun refresh(iconPx: Int) {
        // Extensions are injected late.
        var tries = 0
        while (!WindowWebLn.isAvailable() && tries++ < 30) delay(100)
        state.value = if (WindowWebLn.isAvailable()) WalletAppInfo(installed = true, label = loadStringRes(Res.string.browser_wallet)) else null
    }
}

/** What the user sees while the extension works. Shown once, over the whole app. */
@Composable
fun BrowserWalletPrompts() {
    val prompt by BrowserWallet.prompt.collectAsState()
    when (val current = prompt) {
        null -> {}

        is WebLnPrompt.Connecting -> {
            WaitingDialog(stringRes(Res.string.pay_elsewhere_title), current::close)
        }

        is WebLnPrompt.Paying -> {
            WaitingDialog(stringRes(Res.string.close), current::close)
        }

        is WebLnPrompt.Elsewhere -> {
            val uri = "lightning:${current.invoice}"
            LaunchedEffect(current) { openInWallet(uri) }
            PayElsewhereDialog(uri, onDismiss = current::close)
        }

        is WebLnPrompt.Ended -> {
            val outcome = current.outcome
            val said = (outcome as? WebLnOutcome.Unconfirmed)?.reason
            BrowserWalletDialog(
                text =
                    when {
                        outcome is WebLnOutcome.Declined -> stringRes(Res.string.browser_wallet_declined)
                        said != null -> stringRes(Res.string.browser_wallet_unconfirmed_reason, said)
                        else -> stringRes(Res.string.browser_wallet_unconfirmed)
                    },
                button = stringRes(Res.string.close),
                onButton = current::close,
                onDismissRequest = current::close,
            )
        }
    }
}

// A click beside it does nothing: that would take the wait, or the wallet, away by accident.
@Composable
private fun WaitingDialog(
    button: String,
    onButton: () -> Unit,
) = BrowserWalletDialog(stringRes(Res.string.browser_wallet_confirm), button, onButton, onDismissRequest = {})

@Composable
private fun BrowserWalletDialog(
    text: String,
    button: String,
    onButton: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringRes(Res.string.browser_wallet)) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onButton) { Text(button) } },
    )
}

// In a hidden frame: a browser with no wallet registered shows its error page there, not over the app.
internal fun openInWallet(uri: String): Unit =
    js(
        """{
            const frame = document.createElement('iframe')
            frame.style.display = 'none'
            frame.src = uri
            document.body.appendChild(frame)
            setTimeout(() => frame.remove(), 3000)
        }""",
    )
