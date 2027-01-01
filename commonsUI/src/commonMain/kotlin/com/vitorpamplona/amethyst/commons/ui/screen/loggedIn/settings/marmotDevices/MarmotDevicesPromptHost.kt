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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotDevices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.marmot.devices.DeviceGroupAttention
import com.vitorpamplona.amethyst.commons.marmot.devices.MarmotDevicesViewModel
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceLinkPrompt
import com.vitorpamplona.amethyst.commons.model.marmot.devices.SignIn
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserName
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dismiss
import com.vitorpamplona.amethyst.commons.resources.marmot_compromise_body
import com.vitorpamplona.amethyst.commons.resources.marmot_compromise_dismiss
import com.vitorpamplona.amethyst.commons.resources.marmot_compromise_title
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_unlinked_body
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_unlinked_title
import com.vitorpamplona.amethyst.commons.resources.marmot_link_offer_body
import com.vitorpamplona.amethyst.commons.resources.marmot_link_offer_link
import com.vitorpamplona.amethyst.commons.resources.marmot_link_offer_title
import com.vitorpamplona.amethyst.commons.resources.marmot_link_request_body
import com.vitorpamplona.amethyst.commons.resources.marmot_link_request_compare
import com.vitorpamplona.amethyst.commons.resources.marmot_link_request_ignore
import com.vitorpamplona.amethyst.commons.resources.marmot_link_request_title
import com.vitorpamplona.amethyst.commons.resources.marmot_not_now
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_before_body
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_before_title
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_body
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_mine
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_not_me
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_not_mine
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_still_have
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_title
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.dateAndTimeOfDay
import com.vitorpamplona.amethyst.commons.ui.note.durationPhrase
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The device-group prompts that can show on any screen, one at a time: a sibling's link request
 * (leading into the emoji comparison), a sign-in this device does not know, and the notice that a
 * sibling removed this device. Draws nothing while device groups are off.
 */
@Composable
fun MarmotDevicesPromptHost(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val devices = accountViewModel.account.marmotDevices ?: return
    val viewModel: MarmotDevicesViewModel =
        viewModel(
            key = "MarmotDevicesPrompts" + accountViewModel.account.signer.pubKey,
            factory = MarmotDevicesViewModel.Factory(accountViewModel.account),
        )
    val attentionState = accountViewModel.marmotDeviceAttention
    val attentionFlow = remember(devices, attentionState) { attentionState.attention(devices.state) }
    val attention by attentionFlow.collectAsStateWithLifecycle(DeviceGroupAttention.NONE)
    // Several accounts can be logged in, so the sign-in prompt names the one it is about.
    val accountName by observeUserName(accountViewModel.userProfile(), accountViewModel)

    MarmotDevicesPrompts(
        attention = attention,
        accountName = accountName,
        onCompare = { prompt ->
            attentionState.dismissRequest(prompt.sessionId)
            nav.nav(Route.MarmotDeviceLink(asNewDevice = false, sessionId = prompt.sessionId))
        },
        onIgnore = { prompt ->
            attentionState.dismissRequest(prompt.sessionId)
            viewModel.rejectLink(prompt.sessionId)
        },
        onSignInMine = {
            attentionState.dismissSignIn(it.slot)
            viewModel.acceptSignIn(it.slot)
        },
        onSignInNotMe = {
            attentionState.dismissSignIn(it.slot)
            viewModel.rejectSignIn(it.slot)
        },
        onUnlinkedSeen = {
            attentionState.dismissUnlinked()
            viewModel.dismissUnlinked()
        },
        onCompromiseSeen = viewModel::dismissCompromiseWarning,
        onLinkOffer = {
            viewModel.dismissLinkOffer()
            nav.nav(Route.MarmotDeviceLink(asNewDevice = true))
        },
        onLinkOfferNotNow = viewModel::dismissLinkOffer,
    )
}

/** The dialogs for [attention], the most urgent first. [accountName] names the account a sign-in is about. */
@Composable
fun MarmotDevicesPrompts(
    attention: DeviceGroupAttention,
    accountName: String,
    onCompare: (DeviceLinkPrompt) -> Unit,
    onIgnore: (DeviceLinkPrompt) -> Unit,
    onSignInMine: (SignIn) -> Unit,
    onSignInNotMe: (SignIn) -> Unit,
    onUnlinkedSeen: () -> Unit,
    onCompromiseSeen: () -> Unit = {},
    onLinkOffer: () -> Unit = {},
    onLinkOfferNotNow: () -> Unit = {},
) {
    val request = attention.linkRequest
    val signIn = attention.signIn
    // "It wasn't me" asks once more before it rejects (`device-group.md` "Rejections").
    var rejecting by remember { mutableStateOf<SignIn?>(null) }
    rejecting?.let { pending ->
        RejectSignInDialog(
            onDismiss = { rejecting = null },
            onConfirm = {
                rejecting = null
                onSignInNotMe(pending)
            },
        )
        return
    }
    when {
        attention.unlinked -> {
            AlertDialog(
                onDismissRequest = onUnlinkedSeen,
                icon = { Icon(symbol = MaterialSymbols.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                title = { Text(stringRes(Res.string.marmot_devices_unlinked_title)) },
                text = { Text(stringRes(Res.string.marmot_devices_unlinked_body)) },
                confirmButton = { TextButton(onClick = onUnlinkedSeen) { Text(stringRes(Res.string.dismiss)) } },
            )
        }

        attention.compromise.isNotEmpty() -> {
            AlertDialog(
                onDismissRequest = {},
                icon = { Icon(symbol = MaterialSymbols.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                title = { Text(stringRes(Res.string.marmot_compromise_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringRes(Res.string.marmot_compromise_body))
                        CompromiseItems(attention.compromise, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = { TextButton(onClick = onCompromiseSeen) { Text(stringRes(Res.string.marmot_compromise_dismiss)) } },
            )
        }

        request != null -> {
            AlertDialog(
                onDismissRequest = {},
                icon = { Icon(symbol = MaterialSymbols.PhonelinkLock, contentDescription = null) },
                title = { Text(stringRes(Res.string.marmot_link_request_title)) },
                text = { Text(stringRes(Res.string.marmot_link_request_body)) },
                confirmButton = { TextButton(onClick = { onCompare(request) }) { Text(stringRes(Res.string.marmot_link_request_compare)) } },
                dismissButton = { TextButton(onClick = { onIgnore(request) }) { Text(stringRes(Res.string.marmot_link_request_ignore)) } },
            )
        }

        signIn != null && signIn.beforeThisDevice -> {
            AlertDialog(
                onDismissRequest = {},
                icon = { Icon(symbol = MaterialSymbols.Security, contentDescription = null) },
                title = { Text(stringRes(Res.string.marmot_sign_in_before_title)) },
                text = {
                    Text(
                        stringRes(
                            Res.string.marmot_sign_in_before_body,
                            accountName,
                            dateAndTimeOfDay(signIn.publishedAt),
                            durationPhrase(TimeUtils.now() - signIn.publishedAt),
                        ),
                    )
                },
                confirmButton = { TextButton(onClick = { onSignInMine(signIn) }) { Text(stringRes(Res.string.marmot_sign_in_still_have)) } },
                dismissButton = {
                    TextButton(onClick = { rejecting = signIn }) { Text(stringRes(Res.string.marmot_sign_in_not_mine), color = MaterialTheme.colorScheme.error) }
                },
            )
        }

        signIn != null -> {
            AlertDialog(
                onDismissRequest = {},
                icon = { Icon(symbol = MaterialSymbols.Security, contentDescription = null) },
                title = { Text(stringRes(Res.string.marmot_sign_in_title)) },
                text = {
                    Text(
                        stringRes(
                            Res.string.marmot_sign_in_body,
                            accountName,
                            dateAndTimeOfDay(signIn.publishedAt),
                            durationPhrase(TimeUtils.now() - signIn.publishedAt),
                        ),
                    )
                },
                confirmButton = { TextButton(onClick = { onSignInMine(signIn) }) { Text(stringRes(Res.string.marmot_sign_in_mine)) } },
                dismissButton = {
                    TextButton(onClick = { rejecting = signIn }) { Text(stringRes(Res.string.marmot_sign_in_not_me), color = MaterialTheme.colorScheme.error) }
                },
            )
        }

        attention.linkOffer -> {
            AlertDialog(
                onDismissRequest = onLinkOfferNotNow,
                icon = { Icon(symbol = MaterialSymbols.PhonelinkLock, contentDescription = null) },
                title = { Text(stringRes(Res.string.marmot_link_offer_title)) },
                text = { Text(stringRes(Res.string.marmot_link_offer_body)) },
                confirmButton = { TextButton(onClick = onLinkOffer) { Text(stringRes(Res.string.marmot_link_offer_link)) } },
                dismissButton = { TextButton(onClick = onLinkOfferNotNow) { Text(stringRes(Res.string.marmot_not_now)) } },
            )
        }
    }
}
