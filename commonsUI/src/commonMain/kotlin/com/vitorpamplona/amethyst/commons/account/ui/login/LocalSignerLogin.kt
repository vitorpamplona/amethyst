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
package com.vitorpamplona.amethyst.commons.account.ui.login

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.login_with_local_signer
import com.vitorpamplona.amethyst.commons.resources.login_with_local_signer_waiting
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * Logs in through a NIP-5F local signer: a signer app on this computer, reached over its Unix
 * socket. The signer asks the user which account to hand over; this waits for that answer.
 */
@Composable
fun LocalSignerLoginButton(loginViewModel: LoginViewModel) {
    val ownSigner = LocalAppPlatform.current.localSignerServer
    LoggedOffSecondaryButton(
        text =
            if (loginViewModel.localSignerPending) {
                stringRes(Res.string.login_with_local_signer_waiting)
            } else {
                stringRes(Res.string.login_with_local_signer)
            },
        symbol = MaterialSymbols.DesktopWindows,
        enabled = loginViewModel.acceptedTerms && !loginViewModel.processingLogin,
        // With Amethyst's own signer on, the socket answers with this app, which has no account to give.
        onClick = { loginViewModel.loginWithLocalSigner(ownSignerServing = ownSigner?.isServing == true) },
    )
}
