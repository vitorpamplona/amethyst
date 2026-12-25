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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.CallTurnServer
import com.vitorpamplona.amethyst.commons.model.CallVideoResolution
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.call_settings
import com.vitorpamplona.amethyst.commons.resources.call_settings_add_turn
import com.vitorpamplona.amethyst.commons.resources.call_settings_bitrate_default
import com.vitorpamplona.amethyst.commons.resources.call_settings_custom_turn
import com.vitorpamplona.amethyst.commons.resources.call_settings_default_servers
import com.vitorpamplona.amethyst.commons.resources.call_settings_enable_calls
import com.vitorpamplona.amethyst.commons.resources.call_settings_enable_calls_description
import com.vitorpamplona.amethyst.commons.resources.call_settings_max_bitrate
import com.vitorpamplona.amethyst.commons.resources.call_settings_no_custom_turn
import com.vitorpamplona.amethyst.commons.resources.call_settings_off_with_nip17
import com.vitorpamplona.amethyst.commons.resources.call_settings_remove_turn
import com.vitorpamplona.amethyst.commons.resources.call_settings_turn_credential
import com.vitorpamplona.amethyst.commons.resources.call_settings_turn_description
import com.vitorpamplona.amethyst.commons.resources.call_settings_turn_servers
import com.vitorpamplona.amethyst.commons.resources.call_settings_turn_url
import com.vitorpamplona.amethyst.commons.resources.call_settings_turn_username
import com.vitorpamplona.amethyst.commons.resources.call_settings_video_quality
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormControlRow
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormRadioRow
import com.vitorpamplona.amethyst.commons.ui.components.FormRowPadding
import com.vitorpamplona.amethyst.commons.ui.components.FormSecretField
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/** STUN/TURN servers every call uses, whatever the user adds. Shown read-only. */
private val DEFAULT_ICE_SERVERS =
    listOf(
        "stun:stun.l.google.com:19302",
        "stun:stun1.l.google.com:19302",
        "stun:stun.cloudflare.com:3478",
        "turn:openrelay.metered.ca:80",
        "turn:openrelay.metered.ca:443",
        "turn:openrelay.metered.ca:443?transport=tcp",
    )

@Composable
fun CallSettingsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Scaffold(
        topBar = {
            TopBarWithBackButton(stringRes(id = Res.string.call_settings), nav)
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePaddingSafe()
                .fillMaxSize()
                .keyboardVerticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            CallSettingsContent(accountViewModel, nav)
        }
    }
}

@Composable
private fun CallSettingsContent(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val settings = accountViewModel.account.settings
    val callsEnabled by settings.callsEnabled.collectAsState()
    val chatFeeds by accountViewModel.account.chatFeedToggles.applied
        .collectAsStateWithLifecycle()

    // Calls signal over NIP-17's gift-wrap inbox (ChatFeedToggles.isCallingActive): with NIP-17 off
    // they stay off whatever the switch below says, so say why and where to turn it back on.
    if (ChatFeedType.NIP17 !in chatFeeds) {
        Nip17OffNotice(
            text = stringRes(Res.string.call_settings_off_with_nip17),
            onOpenMessagesSettings = { nav.nav(Route.MessagesSettings) },
        )
    }

    FormCard {
        SettingsSwitchTile(
            icon = MaterialSymbols.Call,
            title = Res.string.call_settings_enable_calls,
            description = Res.string.call_settings_enable_calls_description,
            checked = callsEnabled,
            onCheckedChange = { settings.changeCallsEnabled(it) },
        )
    }

    // When calls are disabled the remaining settings (video quality,
    // TURN servers, etc.) have no effect, so hide them to keep the
    // screen focused on the single meaningful toggle.
    if (!callsEnabled) return

    SettingsSection(Res.string.call_settings_video_quality) {
        VideoResolutionOptions(
            currentResolution = settings.callVideoResolution,
            onResolutionChanged = { settings.changeCallVideoResolution(it) },
        )
    }

    SettingsSection(Res.string.call_settings_max_bitrate) {
        BitrateOptions(
            currentBitrate = settings.callMaxBitrateBps,
            onBitrateChanged = { settings.changeCallMaxBitrateBps(it) },
        )
    }

    SettingsSection(Res.string.call_settings_turn_servers) {
        FormControlRow(
            title = stringRes(Res.string.call_settings_default_servers),
            subtitle = DEFAULT_ICE_SERVERS.joinToString("\n"),
            icon = MaterialSymbols.Dns,
        ) {}
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSection(Res.string.call_settings_custom_turn) {
            CustomTurnServers(
                servers = settings.callTurnServers,
                onServersChanged = { settings.changeCallTurnServers(it) },
            )
        }
        // Footer of the custom list: what the defaults cover and when a custom server helps.
        Text(
            text = stringRes(Res.string.call_settings_turn_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun VideoResolutionOptions(
    currentResolution: CallVideoResolution,
    onResolutionChanged: (CallVideoResolution) -> Unit,
) {
    Column(Modifier.selectableGroup()) {
        CallVideoResolution.entries.forEachIndexed { index, resolution ->
            if (index > 0) FormDivider()
            FormRadioRow(
                title = resolution.label,
                subtitle = "${resolution.width}x${resolution.height} @ ${resolution.fps}fps",
                selected = currentResolution == resolution,
                onClick = { onResolutionChanged(resolution) },
            )
        }
    }
}

@Composable
private fun BitrateOptions(
    currentBitrate: Int,
    onBitrateChanged: (Int) -> Unit,
) {
    val bitrateOptions =
        listOf(
            750_000 to "750 kbps",
            1_500_000 to stringRes(Res.string.call_settings_bitrate_default),
            3_000_000 to "3 Mbps",
        )

    Column(Modifier.selectableGroup()) {
        bitrateOptions.forEachIndexed { index, (bitrate, label) ->
            if (index > 0) FormDivider()
            FormRadioRow(
                title = label,
                selected = currentBitrate == bitrate,
                onClick = { onBitrateChanged(bitrate) },
            )
        }
    }
}

@Composable
private fun CustomTurnServers(
    servers: List<CallTurnServer>,
    onServersChanged: (List<CallTurnServer>) -> Unit,
) {
    val editableServers = remember(servers) { mutableStateListOf(*servers.toTypedArray()) }
    var showAddForm by remember { mutableStateOf(false) }

    editableServers.forEachIndexed { index, server ->
        if (index > 0) FormDivider(FormDividerIconIndent)
        TurnServerRow(
            server = server,
            onDelete = {
                editableServers.removeAt(index)
                onServersChanged(editableServers.toList())
            },
        )
    }

    if (editableServers.isEmpty() && !showAddForm) {
        Text(
            text = stringRes(Res.string.call_settings_no_custom_turn),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.grayText,
            modifier = Modifier.padding(FormRowPadding),
        )
    }

    // Only between rows: an open form with no saved servers starts the card.
    if (editableServers.isNotEmpty() || !showAddForm) {
        FormDivider(if (editableServers.isNotEmpty()) FormDividerIconIndent else 16.dp)
    }

    if (showAddForm) {
        AddTurnServerForm(
            onAdd = { server ->
                editableServers.add(server)
                onServersChanged(editableServers.toList())
                showAddForm = false
            },
            onCancel = { showAddForm = false },
        )
    } else {
        FormControlRow(
            title = stringRes(Res.string.call_settings_add_turn),
            icon = MaterialSymbols.Add,
            modifier = Modifier.clickable(role = Role.Button) { showAddForm = true },
        ) {}
    }
}

@Composable
private fun TurnServerRow(
    server: CallTurnServer,
    onDelete: () -> Unit,
) {
    FormControlRow(
        title = server.url,
        subtitle = "${server.username} / ****",
        icon = MaterialSymbols.Dns,
    ) {
        IconButton(onClick = onDelete) {
            Icon(
                MaterialSymbols.Delete,
                contentDescription = stringRes(Res.string.call_settings_remove_turn),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun AddTurnServerForm(
    onAdd: (CallTurnServer) -> Unit,
    onCancel: () -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var credential by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
    ) {
        LabeledField(Res.string.call_settings_turn_url) {
            FormTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = "turn:your-server.com:443",
                leadingIcon = MaterialSymbols.Dns,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            )
        }
        LabeledField(Res.string.call_settings_turn_username) {
            FormTextField(
                value = username,
                onValueChange = { username = it },
                leadingIcon = MaterialSymbols.Person,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            )
        }
        LabeledField(Res.string.call_settings_turn_credential) {
            FormSecretField(
                value = credential,
                onValueChange = { credential = it },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onCancel) {
                Text(stringRes(Res.string.cancel))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    if (url.isNotBlank()) {
                        onAdd(CallTurnServer(url.trim(), username.trim(), credential.trim()))
                    }
                },
                enabled = url.isNotBlank(),
            ) {
                Text(stringRes(Res.string.call_settings_add_turn))
            }
        }
    }
}
