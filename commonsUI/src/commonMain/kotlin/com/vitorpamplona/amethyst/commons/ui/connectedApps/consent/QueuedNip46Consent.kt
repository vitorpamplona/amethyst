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
package com.vitorpamplona.amethyst.commons.ui.connectedApps.consent

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.connectedApps.consent.SignerConnectInfo
import com.vitorpamplona.amethyst.commons.connectedApps.consent.SignerConsentInfo
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46ClientStore
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppConnectResult
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SignerOpGrant
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.napplet.NappletPromptQueues
import com.vitorpamplona.amethyst.commons.napplet.ui.NappletConsentDialogs
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A NIP-46 bunker's questions, worded by [Nip46ConsentPrompts], for a front end that shows them
 * inside itself: each waits in [queues] under its app's ledger coordinate (`nip46:<account>:<app>`).
 * The desktop shows the oldest in a window of its own, iOS and the web in a dialog over the screen
 * ([Nip46ConsentDialogs]).
 *
 * Every question fails closed. Once on screen it has [ANSWER_WITHIN_MS] to be answered (whatever
 * shows it dismisses it), and closing it declines it. One that is never shown, behind other
 * questions or in a hidden browser tab, gives up after [UNSHOWN_LIMIT_MS], so it can't hold the
 * signer forever.
 */
class QueuedNip46Consent(
    clientStore: () -> Nip46ClientStore,
    val queues: NappletPromptQueues = NappletPromptQueues(),
) : Nip46ConsentPrompter by Nip46ConsentPrompts(
        clientStore = clientStore,
        showConnect = { info: SignerConnectInfo ->
            withTimeoutOrNull(UNSHOWN_LIMIT_MS) { queues.connects.ask(info, info.coordinate) } ?: AppConnectResult.Cancelled
        },
        showOp = { info: SignerConsentInfo ->
            withTimeoutOrNull(UNSHOWN_LIMIT_MS) { queues.signerOps.ask(info, info.coordinate) } ?: SignerOpGrant.DenyOnce
        },
    ) {
    companion object {
        /**
         * How long a question on screen may wait. An app gives up on a signer after a minute or two,
         * and a question left open must not hold the signer for every other app; as on Android.
         */
        const val ANSWER_WITHIN_MS = 120_000L

        /**
         * The ceiling for a question still waiting its turn. Each one gets [ANSWER_WITHIN_MS] from
         * when it is shown, so this only ends one that never could be.
         */
        const val UNSHOWN_LIMIT_MS = 10 * 60_000L
    }
}

/**
 * The oldest NIP-46 question waiting on the user, for whichever account it is, in a dialog over the
 * screen. As on Android, a tap beside it does nothing; closing it declines what it shows.
 */
@Composable
fun Nip46ConsentDialogs(
    consent: QueuedNip46Consent,
    accountViewModel: AccountViewModel?,
) = NappletConsentDialogs(
    queues = consent.queues,
    apps = { true },
    accountViewModel = accountViewModel,
    answerWithinMs = QueuedNip46Consent.ANSWER_WITHIN_MS,
    dismissOnClickOutside = false,
)
