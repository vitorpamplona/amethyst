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
package com.vitorpamplona.amethyst.commons.ui.actions.mediaServers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.mediaServers.ServerHealth
import com.vitorpamplona.amethyst.commons.mediaServers.cachedMediaServerHealth
import com.vitorpamplona.amethyst.commons.mediaServers.probeMediaServer
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.file_server
import com.vitorpamplona.amethyst.commons.resources.upload_no_server_title
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.ui.components.visual.HealthDot
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.warningColor
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/**
 * Where a composer's files will go, shown before Publish: the server's name with its health
 * dot, tap to pick another of the account's media servers. With none picked it turns amber, so
 * the missing server is seen on the form instead of in a toast after Publish.
 */
@Composable
fun UploadServerChip(
    selected: ServerName?,
    onSelect: (ServerName) -> Unit,
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val servers by accountViewModel.account.blossomServers.hostNameFlow
        .collectAsState()
    var expanded by remember { mutableStateOf(false) }
    val builder = accountViewModel.httpClientBuilder

    Box(modifier) {
        AssistChip(
            onClick = { expanded = true },
            enabled = enabled,
            label = {
                Text(
                    text = selected?.name ?: stringRes(Res.string.upload_no_server_title),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
            },
            leadingIcon = {
                Icon(
                    symbol = if (selected == null) MaterialSymbols.Warning else MaterialSymbols.CloudUpload,
                    contentDescription = stringRes(Res.string.file_server),
                    modifier = Modifier.size(AssistChipDefaults.IconSize),
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (selected != null) {
                        HealthDot(rememberServerHealth(selected, builder).toHealthLevel())
                    }
                    Icon(
                        symbol = MaterialSymbols.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                }
            },
            colors =
                if (selected == null) {
                    AssistChipDefaults.assistChipColors(
                        labelColor = MaterialTheme.colorScheme.warningColor,
                        leadingIconContentColor = MaterialTheme.colorScheme.warningColor,
                    )
                } else {
                    AssistChipDefaults.assistChipColors()
                },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            servers.forEach { server ->
                DropdownMenuItem(
                    text = { Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { HealthDot(rememberServerHealth(server, builder).toHealthLevel()) },
                    trailingIcon =
                        if (server == selected) {
                            { Icon(symbol = MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        } else {
                            null
                        },
                    onClick = {
                        expanded = false
                        onSelect(server)
                    },
                )
            }
        }
    }
}

/** The server's last known health, probing it once when nothing fresh is cached. */
@Composable
private fun rememberServerHealth(
    server: ServerName,
    builder: IRoleBasedHttpClientBuilder,
): ServerHealth {
    val health by produceState(cachedMediaServerHealth(server.baseUrl) ?: ServerHealth.Checking, server.baseUrl) {
        if (cachedMediaServerHealth(server.baseUrl) == null) {
            value = withContext(Dispatchers.IO) { builder.probeMediaServer(server.baseUrl) }
        }
    }
    return health
}
