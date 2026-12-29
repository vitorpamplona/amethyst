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
package com.vitorpamplona.amethyst.web

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.account.ui.login.LoggedOffPrimaryButton
import com.vitorpamplona.amethyst.commons.account.ui.login.LoginViewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.notices.SignerNotice
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.login_browser_extension_failed
import com.vitorpamplona.amethyst.commons.resources.login_with_browser_extension
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip07BrowserSigner.Nip07Exception
import com.vitorpamplona.quartz.nip07BrowserSigner.NostrSignerNip07
import com.vitorpamplona.quartz.nip07BrowserSigner.WindowNostrBridge
import com.vitorpamplona.quartz.nip07BrowserSigner.awaitAvailable
import com.vitorpamplona.quartz.nip07BrowserSigner.isAvailable
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.launch

/**
 * Accounts whose key is in a browser extension (NIP-07, `window.nostr`). They are saved the way
 * Android saves the accounts of its signer apps, with [ID] where the app's package name goes.
 */
object WebExtensionSigner {
    const val ID = "nip07"

    fun signerFor(
        pubKey: HexKey,
        packageName: String,
    ): NostrSigner? = if (packageName == ID) NostrSignerNip07(pubKey, WindowNostrBridge) else null

    /** What the user can do about a request the extension could not take. */
    fun noticeFor(e: SignerExceptions): SignerNotice? =
        when (e.cause) {
            is Nip07Exception.AccountChanged -> SignerNotice.OtherExtensionAccount
            is Nip07Exception.PrivateZapNotSupported -> SignerNotice.NoPrivateZaps
            else -> null
        }
}

/** Whether the page has an extension: false at first, since one can arrive after the app has started. */
@Composable
internal fun rememberHasBrowserExtension(): Boolean =
    produceState(WindowNostrBridge.isAvailable()) {
        if (!value) value = WindowNostrBridge.awaitAvailable()
    }.value

/** Asks the extension for its account, which prompts the user, and logs in to it. */
@Composable
internal fun BrowserExtensionLoginButton(loginViewModel: LoginViewModel) {
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }

    LoggedOffPrimaryButton(
        text = stringRes(Res.string.login_with_browser_extension),
        enabled = !asking,
        onClick = {
            asking = true
            scope.launch {
                try {
                    val signer = NostrSignerNip07.connect(WindowNostrBridge)
                    loginViewModel.updateKey(TextFieldValue(signer.pubKey), false)
                    loginViewModel.loginWithExternalSigner(WebExtensionSigner.ID)
                } catch (e: SignerExceptions) {
                    Log.w("BrowserExtensionLogin", "The extension gave no account", e)
                    loginViewModel.signerErrorManager.error(Res.string.login_browser_extension_failed, e.message.orEmpty())
                } finally {
                    asking = false
                }
            }
        },
        icon = { Icon(MaterialSymbols.Security, contentDescription = null, modifier = Modifier.size(20.dp)) },
    )
}
