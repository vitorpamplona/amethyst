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
package com.vitorpamplona.amethyst.commons.ui.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.local_network_permission_allow
import com.vitorpamplona.amethyst.commons.resources.local_network_permission_message
import com.vitorpamplona.amethyst.commons.resources.local_network_permission_not_now
import com.vitorpamplona.amethyst.commons.resources.local_network_permission_title
import com.vitorpamplona.amethyst.commons.service.connectivity.LocalNetworkAccess
import com.vitorpamplona.amethyst.commons.service.connectivity.firstBlockedHost
import com.vitorpamplona.amethyst.commons.ui.components.rememberLocalNetworkPermission
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * Asks for the local network permission when the OS dropped a connection to one of the user's
 * own relays or media servers (see [LocalNetworkAccess]). Android 17 is the only platform that
 * ever reports one, so this composes nothing everywhere else.
 *
 * It asks once per run: after "Not now", or a refusal in the system dialog, it stays quiet
 * until the app starts again.
 */
@Composable
fun LocalNetworkPermissionPrompt(account: Account) {
    val permission = rememberLocalNetworkPermission()
    val blocked by LocalNetworkAccess.blockedHosts.collectAsStateWithLifecycle()
    var answered by rememberSaveable { mutableStateOf(false) }

    // Granted, here or in the system settings: the relays that timed out get dialed again now
    // instead of at the end of their backoff.
    val unblocked = permission.isGranted && blocked.isNotEmpty()
    LaunchedEffect(unblocked) {
        if (unblocked) {
            LocalNetworkAccess.clear()
            account.client.reconnect(ignoreRetryDelays = true)
        }
    }

    if (answered || permission.isGranted || blocked.isEmpty()) return

    val relays by account.trustedRelays.flow.collectAsStateWithLifecycle()
    val mediaServers by account.blossomServers.flow.collectAsStateWithLifecycle()
    val host =
        remember(blocked, relays, mediaServers) {
            firstBlockedHost(blocked, relays.map { it.url } + mediaServers)
        } ?: return

    AlertDialog(
        onDismissRequest = { answered = true },
        title = { Text(stringRes(Res.string.local_network_permission_title)) },
        text = { Text(stringRes(Res.string.local_network_permission_message, host)) },
        confirmButton = {
            TextButton(
                onClick = {
                    answered = true
                    permission.launchRequest()
                },
            ) {
                Text(stringRes(Res.string.local_network_permission_allow))
            }
        },
        dismissButton = {
            TextButton(onClick = { answered = true }) {
                Text(stringRes(Res.string.local_network_permission_not_now))
            }
        },
    )
}
