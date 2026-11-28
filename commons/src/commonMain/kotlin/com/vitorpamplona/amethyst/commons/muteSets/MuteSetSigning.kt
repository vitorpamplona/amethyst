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
package com.vitorpamplona.amethyst.commons.muteSets

import androidx.compose.runtime.MutableState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions

/**
 * Starts a signing action and reports a signer failure to the user, as
 * [BaseAccountViewModel.launchSigner] does. The mute set screens' view models take one so a test
 * can run their actions without an account view model.
 */
typealias SignerLauncher = (action: suspend () -> Unit) -> Unit

/** This account view model's [BaseAccountViewModel.launchSigner], as a [SignerLauncher]. */
fun BaseAccountViewModel.signerLauncher(): SignerLauncher = { action -> launchSigner { action() } }

/**
 * Throws the signer's exception from a [MuteSetSubscriptionResult.Failed], so the `launchSigner`
 * running the edit reports it the way it reports every other signer failure. A cause that
 * reporting does not sort (an I/O error from a signer app, say) is wrapped as a failed action
 * rather than left to escape the launch and end the app.
 */
fun MuteSetSubscriptionResult.throwIfFailed() {
    if (this !is MuteSetSubscriptionResult.Failed) return
    throw when (cause) {
        is SignerExceptions, is UserNoticeException, is IllegalStateException, is IllegalArgumentException, is Error -> cause
        else -> IllegalStateException(cause.message, cause)
    }
}

/**
 * Runs [action] through [launchSigner] with this flag up, unless the action it already guards is
 * still running: a second tap while a write is in flight sends nothing more.
 */
internal fun MutableState<Boolean>.launchOnce(
    launchSigner: SignerLauncher,
    action: suspend () -> Unit,
) {
    if (value) return
    value = true
    launchSigner {
        try {
            action()
        } finally {
            value = false
        }
    }
}
