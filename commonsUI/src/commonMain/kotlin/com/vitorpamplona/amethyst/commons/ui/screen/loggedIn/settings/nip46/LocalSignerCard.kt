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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.nip46

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46ClientInfo
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.localSigner.LocalSignerServerState
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.local_signer_description
import com.vitorpamplona.amethyst.commons.resources.local_signer_failed
import com.vitorpamplona.amethyst.commons.resources.local_signer_in_use
import com.vitorpamplona.amethyst.commons.resources.local_signer_log_out
import com.vitorpamplona.amethyst.commons.resources.local_signer_not_for_this_account
import com.vitorpamplona.amethyst.commons.resources.local_signer_programs
import com.vitorpamplona.amethyst.commons.resources.local_signer_retry
import com.vitorpamplona.amethyst.commons.resources.local_signer_serving
import com.vitorpamplona.amethyst.commons.resources.local_signer_title
import com.vitorpamplona.amethyst.commons.resources.local_signer_unnamed_program
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * NIP-5F: the switch for Amethyst as the signer of the other programs on this computer, its
 * status, and the programs logged in to [account]. The switch is the app's, not the account's:
 * a program picks which account to log in to when it asks.
 */
@Composable
fun LocalSignerCard(
    server: LocalSignerServerState,
    account: Account,
) {
    val enabled by server.enabled.collectAsStateWithLifecycle()
    val status by server.status.collectAsStateWithLifecycle()
    val revision by server.host.revision.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var programs by remember { mutableStateOf<Map<String, Nip46ClientInfo?>>(emptyMap()) }
    LaunchedEffect(account, status, revision) {
        programs = withContext(Dispatchers.Default) { server.host.loggedIn(account) }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(MaterialSymbols.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringRes(Res.string.local_signer_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringRes(Res.string.local_signer_description, server.socket),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = enabled, onCheckedChange = server::setEnabled)
            }

            when (val current = status) {
                is LocalSignerServerState.Status.Serving -> {
                    StatusText(stringRes(Res.string.local_signer_serving))
                }

                is LocalSignerServerState.Status.InUse -> {
                    StatusText(stringRes(Res.string.local_signer_in_use, current.socket), error = true)
                    TextButton(onClick = server::retry) { Text(stringRes(Res.string.local_signer_retry)) }
                }

                is LocalSignerServerState.Status.Failed -> {
                    StatusText(stringRes(Res.string.local_signer_failed, current.reason), error = true)
                    TextButton(onClick = server::retry) { Text(stringRes(Res.string.local_signer_retry)) }
                }

                LocalSignerServerState.Status.Off -> {}
            }

            if (account.settings.usesLocalSigner()) {
                // This account signs through a local signer itself: it can't be handed to programs.
                StatusText(stringRes(Res.string.local_signer_not_for_this_account))
            }

            if (programs.isNotEmpty()) {
                Text(stringRes(Res.string.local_signer_programs), style = MaterialTheme.typography.labelLarge)
                programs.forEach { (coordinate, info) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            info?.name?.ifBlank { null } ?: stringRes(Res.string.local_signer_unnamed_program),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(
                            onClick = {
                                scope.launch { server.host.logout(coordinate.substringAfterLast(':'), account.signer.pubKey) }
                            },
                        ) { Text(stringRes(Res.string.local_signer_log_out)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusText(
    text: String,
    error: Boolean = false,
) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
