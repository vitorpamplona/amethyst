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
package com.vitorpamplona.amethyst.desktop.napplet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_remote_app
import com.vitorpamplona.amethyst.commons.ui.connectedApps.consent.QueuedNip46Consent
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * Every NIP-46 question waiting on the user, oldest first, each in a window of its own. A question
 * brings the main window back ([onQuestion]), and its window then comes in front of every app's
 * windows and takes the focus (`bringToForeground`): the bunker answers apps while the user is
 * elsewhere, and a question nobody sees is a silent "no".
 */
@Composable
fun Nip46ConsentWindows(
    consent: QueuedNip46Consent,
    onQuestion: () -> Unit,
) {
    val connects by consent.queues.connects.pending
        .collectAsState()
    val signerOps by consent.queues.signerOps.pending
        .collectAsState()
    val waiting = connects.isNotEmpty() || signerOps.isNotEmpty()
    LaunchedEffect(waiting) { if (waiting) onQuestion() }

    val remoteApp = stringRes(Res.string.nip46_signer_remote_app)
    ConsentWindows(
        apps = { true },
        titleOf = { _, info -> consentTitle(info) ?: remoteApp },
        queues = consent.queues,
        answerWithinMs = QueuedNip46Consent.ANSWER_WITHIN_MS,
        raise = true,
    )
}
