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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.cordn

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.cordn.ui.BusyLabel
import com.vitorpamplona.amethyst.commons.cordn.ui.CordnExposureCard
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cordn_link_clear
import com.vitorpamplona.amethyst.commons.resources.cordn_link_coordinator
import com.vitorpamplona.amethyst.commons.resources.cordn_link_explainer
import com.vitorpamplona.amethyst.commons.resources.cordn_link_field
import com.vitorpamplona.amethyst.commons.resources.cordn_link_group_id
import com.vitorpamplona.amethyst.commons.resources.cordn_link_inspect
import com.vitorpamplona.amethyst.commons.resources.cordn_link_invalid
import com.vitorpamplona.amethyst.commons.resources.cordn_link_no_coordinator
import com.vitorpamplona.amethyst.commons.resources.cordn_link_not_joinable
import com.vitorpamplona.amethyst.commons.resources.cordn_link_paste
import com.vitorpamplona.amethyst.commons.resources.cordn_link_relays
import com.vitorpamplona.amethyst.commons.resources.cordn_link_request
import com.vitorpamplona.amethyst.commons.resources.cordn_link_request_disclosure
import com.vitorpamplona.amethyst.commons.resources.cordn_link_request_failed
import com.vitorpamplona.amethyst.commons.resources.cordn_link_request_sent
import com.vitorpamplona.amethyst.commons.resources.cordn_link_scan
import com.vitorpamplona.amethyst.commons.resources.cordn_link_section_input
import com.vitorpamplona.amethyst.commons.resources.cordn_link_shared_name
import com.vitorpamplona.amethyst.commons.resources.cordn_link_title
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.util.getText
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.SimpleQrCodeScanner
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.cordn.CoordinatorIdentityRow
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.cordn.client.CordnLinkInspection
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * "Someone sent me a `cordn1…` link" — what it points at, and what following it
 * would cost.
 *
 * This screen exists because of §8 of cordn-kmp's `cordn/plans/2026-09-17-cordn-interop.md`:
 * a cordn group and a Marmot group look the same and are not the same, and the
 * moment the difference can still change a decision is **before** joining. A
 * link is where that moment happens, so the disclosure lives here rather than
 * in a settings sub-page nobody opens.
 *
 * It deliberately does not join anything. Joining needs a live coordinator, and
 * Tier B of the interop plan is blocked (§7) — so the honest scope is "read the
 * link, tell the truth about it" rather than a join button whose other half has
 * never been run.
 *
 * All parsing is [CordnLinkInspection] in `commons`, which has its own tests;
 * everything here is drawing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CordnLinkScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
    /** A link this screen was opened with (a deep link or a scanned QR code), inspected on arrival. */
    initialLink: String? = null,
) {
    var input by remember { mutableStateOf(initialLink.orEmpty()) }
    var inspection by remember { mutableStateOf(initialLink?.let { CordnLinkInspection.of(it) }) }
    var requestState by remember { mutableStateOf<String?>(null) }
    var requesting by remember { mutableStateOf(false) }
    val runtime = accountViewModel.account.cordnRuntime
    val scope = rememberCoroutineScope()
    val requestFailed = stringRes(Res.string.cordn_link_request_failed)
    val asked = stringRes(Res.string.cordn_link_request_sent)
    var scanning by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.cordn_link_title), nav) },
    ) { insets ->
        FormScreenColumn(Modifier.padding(insets).consumeWindowInsets(insets).imePaddingSafe()) {
            // The field, its buttons and the scanner are one thing to do; the
            // verdict below is another. The section says where the screen asks
            // something of you, and its subtitle says why.
            FormSection(
                title = Res.string.cordn_link_section_input,
                subtitle = Res.string.cordn_link_explainer,
            ) {
                val paste = stringResource(Res.string.cordn_link_paste)
                val clear = stringResource(Res.string.cordn_link_clear)
                val scan = stringRes(Res.string.cordn_link_scan)
                FormTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        // Clearing on edit rather than re-parsing per keystroke: a
                        // half-typed ref is always invalid, and showing that while
                        // someone is still pasting is noise, not feedback.
                        inspection = null
                        requestState = null
                    },
                    placeholder = stringResource(Res.string.cordn_link_field),
                    leadingIcon = MaterialSymbols.Link,
                    // Paste while empty, clear once filled, and the scanner
                    // always: a cordn ref is a long bech32 string nobody types.
                    trailingIcon = {
                        Row {
                            if (input.isEmpty()) {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            clipboard.getText()?.let {
                                                input = it
                                                inspection = CordnLinkInspection.of(it)
                                            }
                                        }
                                    },
                                ) {
                                    Icon(MaterialSymbols.ContentPaste, contentDescription = paste, modifier = Modifier.size(20.dp))
                                }
                            } else {
                                IconButton(
                                    onClick = {
                                        input = ""
                                        inspection = null
                                    },
                                ) {
                                    Icon(MaterialSymbols.Close, contentDescription = clear, modifier = Modifier.size(20.dp))
                                }
                            }
                            IconButton(onClick = { scanning = true }) {
                                Icon(MaterialSymbols.QrCode2, contentDescription = scan, modifier = Modifier.size(20.dp))
                            }
                        }
                    },
                    isError = inspection is CordnLinkInspection.Invalid,
                    singleLine = false,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
                )

                (inspection as? CordnLinkInspection.Invalid)?.let { result ->
                    Text(
                        text = stringResource(Res.string.cordn_link_invalid, result.reason),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                Button(
                    onClick = { inspection = CordnLinkInspection.of(input) },
                    enabled = input.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(Res.string.cordn_link_inspect))
                }
            }

            if (scanning) {
                // A cordn ref is a long bech32 string nobody types twice.
                // Reusing the app's scanner rather than writing one: the
                // ref goes through exactly the same parse as a pasted link,
                // so a scanned link cannot take a shortcut a typed one
                // cannot.
                SimpleQrCodeScanner {
                    scanning = false
                    if (!it.isNullOrEmpty()) {
                        input = it
                        inspection = CordnLinkInspection.of(it)
                        requestState = null
                    }
                }
            }

            (inspection as? CordnLinkInspection.Valid)?.let { result ->
                FormSection {
                    // What the link points at, in one card: the parts someone
                    // compares against what they were told.
                    FormCard {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            // The name and icon whoever shared the link put in it (`?m=`): what
                            // the group is called before joining, as the sender saw it.
                            result.metadata?.let { preview ->
                                LabelledValue(
                                    stringResource(Res.string.cordn_link_shared_name),
                                    listOfNotNull(preview.icon, preview.name).joinToString(" "),
                                )
                            }
                            LabelledValue(stringResource(Res.string.cordn_link_group_id), result.ref.gid)

                            result.coordinator?.let { coordinator ->
                                // The screen exists to answer "should I trust this
                                // link", and the coordinator is the party being
                                // trusted -- so it is shown as whoever it is, with a
                                // face, rather than as 64 characters nobody reads.
                                LabelledCoordinator(
                                    label = stringResource(Res.string.cordn_link_coordinator),
                                    pubKey = coordinator.pubKey,
                                    coordinatorLabel = coordinator.label,
                                    accountViewModel = accountViewModel,
                                    nav = nav,
                                )
                                LabelledValue(
                                    stringResource(Res.string.cordn_link_relays),
                                    coordinator.relays.joinToString("\n") { it.url },
                                )
                            }
                        }
                    }

                    result.exposure?.let { CordnExposureCard(it) }

                    if (!result.isFollowable) {
                        // A two-sentence note, so it is body text beside the icon rather
                        // than a Banner's bold title.
                        InfoNote(stringResource(Res.string.cordn_link_no_coordinator))
                    }

                    Text(
                        // Still true, and still worth saying: reading a link
                        // is not joining, and the button below is the only
                        // thing on this screen that tells anyone anything.
                        text = stringResource(Res.string.cordn_link_not_joinable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.grayText,
                    )

                    val coordinator = result.coordinator
                    if (coordinator != null && runtime != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    requesting = true
                                    requestState = null
                                    scope.launch {
                                        requestState =
                                            try {
                                                runtime.requestToJoin(coordinator, result.ref.gid)
                                                asked
                                            } catch (e: Exception) {
                                                currentCoroutineContext().ensureActive()
                                                e.message ?: requestFailed
                                            }
                                        requesting = false
                                    }
                                },
                                enabled = !requesting,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                BusyLabel(requesting, stringRes(Res.string.cordn_link_request))
                            }

                            Text(
                                // Said before the tap, because it is the part that
                                // cannot be undone: asking to join publishes a
                                // KeyPackage under this account's own key and tells
                                // the coordinator this account wants into this
                                // group, whether or not anyone ever answers (§8.4).
                                text = stringRes(Res.string.cordn_link_request_disclosure),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.grayText,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }

                        requestState?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodyMedium,
                                color =
                                    if (it == asked) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * A [LabelledValue] whose value is a coordinator, rendered as its profile.
 *
 * The pubkey is still reachable -- tapping the avatar opens the profile, which
 * carries the npub -- so nothing is hidden by not printing it here.
 */
@Composable
private fun LabelledCoordinator(
    label: String,
    pubKey: HexKey,
    coordinatorLabel: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.grayText,
        )
        CoordinatorIdentityRow(
            pubKey = pubKey,
            label = coordinatorLabel,
            accountViewModel = accountViewModel,
            nav = nav,
            modifier = Modifier.padding(top = 2.dp),
        ) { name ->
            Text(text = name, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * A field the user may need to compare against something they were sent, so it
 * is selectable and never truncated.
 */
@Composable
private fun LabelledValue(
    label: String,
    value: String,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.grayText,
        )
        SelectionContainer {
            Text(text = value, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** An info icon beside a note in body text, on the secondary container. */
@Composable
private fun InfoNote(text: String) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            symbol = MaterialSymbols.Info,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}
