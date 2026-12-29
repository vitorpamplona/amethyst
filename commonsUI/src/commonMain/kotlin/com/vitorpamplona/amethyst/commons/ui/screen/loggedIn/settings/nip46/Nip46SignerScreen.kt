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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip11RelayInfo.loadRelayInfo
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ActivityEntry
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState
import com.vitorpamplona.amethyst.commons.nip46RemoteSigner.ui.Nip46ActivityCard
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_activity_title
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_app_reconnect
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_app_relays_title
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_background_hint
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_cancel
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connect_button
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connect_declined
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connect_failed
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connect_hint
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connect_invalid
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connect_label
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connect_link_confirm
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connect_link_repair
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connect_no_relays
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connect_unnamed_app
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connected_count
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connected_named
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_connected_ok
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_copied
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_copy
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_explainer
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_foreground_hint
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_hero_title
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_live
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_manage_apps
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_new_secret
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_new_secret_confirm_message
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_new_secret_confirm_title
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_new_secret_done
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_paste_link
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_readonly
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_reconnecting
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_regenerate
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_regenerated
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_relays_all_live
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_relays_some_down
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_rotate_confirm_button
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_rotate_confirm_message
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_rotate_confirm_title
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_scan_caption
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_scan_connect
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_status_no_relays
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_title
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_turn_on
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.RobohashFallbackAsyncImage
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberLongNotice
import com.vitorpamplona.amethyst.commons.ui.components.rememberShortNotice
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.platform.AppBottomBar
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.QrCodeDrawer
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.SimpleQrCodeScanner
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.RelayIconFilter
import com.vitorpamplona.amethyst.commons.util.toShortDisplay
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import kotlinx.coroutines.launch

private val LiveGreen = Color(0xFF3DDC84)

@Composable
fun Nip46SignerScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
    connectUri: String? = null,
) {
    val account = accountViewModel.account
    val signer = account.nip46Signer
    val scope = rememberCoroutineScope()
    val shortNotice = rememberShortNotice()
    val longNotice = rememberLongNotice()
    val clipboard = LocalClipboard.current
    val copiedStr = stringRes(Res.string.nip46_signer_copied)
    val regeneratedStr = stringRes(Res.string.nip46_signer_regenerated)
    val newSecretStr = stringRes(Res.string.nip46_signer_new_secret_done)

    val enabled by account.settings.nip46SignerEnabled.collectAsStateWithLifecycle()
    val secret by account.settings.nip46BunkerSecret.collectAsStateWithLifecycle()
    val relays by signer.listeningRelays.collectAsStateWithLifecycle()
    val connectedRelays by account.client.connectedRelaysFlow().collectAsStateWithLifecycle()
    val liveRelayCount = remember(relays, connectedRelays) { relays.count { it in connectedRelays } }
    val activity by signer.activityLog.entries.collectAsStateWithLifecycle()
    val writeable = remember { account.signer.isWriteable() }

    var connectedCount by remember { mutableIntStateOf(0) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(false) }
    var confirmRotate by remember { mutableStateOf(false) }
    var confirmNewSecret by remember { mutableStateOf(false) }
    var showRelays by remember { mutableStateOf(false) }

    var bunkerUri by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(enabled, secret, relays) {
        bunkerUri = if (enabled && writeable && relays.isNotEmpty()) signer.bunkerUri() else null
    }
    // The log too: an app that paired or was forgotten while this is open changes the count.
    LaunchedEffect(enabled, refreshKey, activity) {
        connectedCount =
            account.signerPermissionLedger.store
                .allPolicies()
                .keys
                .count { Nip46PermissionAuthorizer.belongsTo(it, account.signer.pubKey) }
    }

    fun onConnect(uri: String) {
        scope.launch {
            val result = signer.connectViaNostrConnect(uri.trim())
            longNotice.show(describe(result))
            refreshKey++
        }
    }

    // Opened from a nostrconnect:// link: ask before pairing (which also turns the signer on). Any web
    // page can fire that link, and pairing an app approved before skips the consent prompt, so pairing
    // straight away would let a link rewrite a paired app's relays and re-enable a signer turned off.
    var linkOffer by rememberSaveable(connectUri) { mutableStateOf(connectUri?.takeIf { it.isNotBlank() }) }

    if (scanning) {
        SimpleQrCodeScanner { contents ->
            scanning = false
            contents?.let { onConnect(it) }
        }
    }

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.nip46_signer_title), nav) },
        bottomBar = {
            AppBottomBar(Route.Nip46Signer(), nav, accountViewModel) { route ->
                if (route != Route.Nip46Signer()) nav.navBottomBar(route)
            }
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    // Under the bottom bar, padded by its height at the end: a glass bar (iOS) shows
                    // the screen through it, and the last card still scrolls clear of it.
                    .padding(top = padding.calculateTopPadding())
                    // The paste field sits low: end the viewport at the keyboard. The full IME
                    // inset, not consumed against the bar, since the bar's height is already
                    // padded inside the scroll.
                    .imePaddingSafe()
                    .keyboardVerticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(top = 16.dp, bottom = 16.dp + padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (!writeable) {
                ReadOnlyNotice()
                return@Column
            }

            if (enabled) {
                LiveStatusCard(
                    relayCount = relays.size,
                    liveRelayCount = liveRelayCount,
                    connectedCount = connectedCount,
                    onShowRelays = { showRelays = true },
                    onToggleOff = { signer.setEnabled(false) },
                )

                if (relays.isEmpty()) {
                    WarningCard(stringRes(Res.string.nip46_signer_status_no_relays))
                }

                bunkerUri?.let { uri ->
                    QrHeroCard(
                        uri = uri,
                        onCopy = {
                            scope.launch { clipboard.setText(uri) }
                            shortNotice.show(copiedStr)
                        },
                        onNewSecret = { confirmNewSecret = true },
                        onRegenerate = { confirmRotate = true },
                    )
                }
            } else {
                DisabledHero(onEnable = { signer.setEnabled(true) })
            }

            // The Connect section stays reachable even while off: scanning an app's nostrconnect://
            // code pairs it and enables the signer as part of connecting (no separate "enable" step).
            ConnectSection(
                onScan = { scanning = true },
                onPaste = { onConnect(it) },
            )

            if (enabled || connectedCount > 0) {
                ConnectedAppsRow(
                    count = connectedCount,
                    onClick = { nav.nav(Route.Nip46ConnectedApps) },
                )
            }

            if (enabled && activity.isNotEmpty()) {
                ActivitySection(activity)
            }

            // NIP-5F, where the platform has a signer socket (the desktop).
            LocalAppPlatform.current.localSignerServer?.let { LocalSignerCard(it, account) }

            if (enabled) {
                Text(
                    stringRes(if (LocalAppPlatform.current.signsInBackground) Res.string.nip46_signer_background_hint else Res.string.nip46_signer_foreground_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    linkOffer?.let { uri ->
        val offer = remember(uri) { NostrConnectURI.parseNostrConnect(uri.trim()) }
        if (offer == null) {
            // Not a valid offer: let the connect path report it.
            LaunchedEffect(uri) {
                linkOffer = null
                onConnect(uri)
            }
        } else {
            // A link names itself, so the name alone could be any paired app's: show the key, and say
            // when this one is already paired (that pairing would be rewritten, without the consent prompt).
            val alreadyPaired by produceState(false, offer.clientPubKey) { value = signer.isPaired(offer.clientPubKey) }
            ConnectFromLinkDialog(
                appName = offer.name?.ifBlank { null } ?: stringRes(Res.string.nip46_signer_connect_unnamed_app),
                appKey = NPub.create(offer.clientPubKey).toShortDisplay(),
                alreadyPaired = alreadyPaired,
                onConfirm = {
                    linkOffer = null
                    onConnect(uri)
                },
                onDismiss = { linkOffer = null },
            )
        }
    }

    if (showRelays && enabled) {
        SignerRelaysDialog(
            relays = relays,
            connectedRelays = connectedRelays,
            liveRelayCount = liveRelayCount,
            onReconnect = { account.client.reconnect(ignoreRetryDelays = true) },
            onDismiss = { showRelays = false },
        )
    }

    if (confirmRotate) {
        ReplaceDialog(
            title = stringRes(Res.string.nip46_signer_rotate_confirm_title),
            message = stringRes(Res.string.nip46_signer_rotate_confirm_message),
            onConfirm = {
                confirmRotate = false
                signer.rotateAddress()
                shortNotice.show(regeneratedStr)
            },
            onDismiss = { confirmRotate = false },
        )
    }

    if (confirmNewSecret) {
        ReplaceDialog(
            title = stringRes(Res.string.nip46_signer_new_secret_confirm_title),
            message = stringRes(Res.string.nip46_signer_new_secret_confirm_message, stringRes(Res.string.nip46_signer_regenerate)),
            onConfirm = {
                confirmNewSecret = false
                // [secret] feeds the code on screen, so the new link shows at once.
                val _ = signer.regenerateSecret()
                shortNotice.show(newSecretStr)
            },
            onDismiss = { confirmNewSecret = false },
        )
    }
}

@Composable
private fun ConnectFromLinkDialog(
    appName: String,
    appKey: String,
    alreadyPaired: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.nip46_signer_connect_label)) },
        text = {
            if (alreadyPaired) {
                Text(stringRes(Res.string.nip46_signer_connect_link_repair, appName, appKey))
            } else {
                Text(stringRes(Res.string.nip46_signer_connect_link_confirm, appName, appKey))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringRes(Res.string.nip46_signer_connect_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.nip46_signer_cancel))
            }
        },
    )
}

@Composable
private fun ReplaceDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(MaterialSymbols.Refresh, contentDescription = null, modifier = Modifier.size(24.dp)) },
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringRes(Res.string.nip46_signer_rotate_confirm_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.nip46_signer_cancel))
            }
        },
    )
}

// ----------------------------------------------------------------------------

@Composable
private fun DisabledHero(onEnable: () -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(104.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                MaterialSymbols.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(52.dp),
            )
        }
        Text(
            stringRes(Res.string.nip46_signer_hero_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            stringRes(Res.string.nip46_signer_explainer),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = onEnable,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(MaterialSymbols.Key, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringRes(Res.string.nip46_signer_turn_on), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun LiveStatusCard(
    relayCount: Int,
    liveRelayCount: Int,
    connectedCount: Int,
    onShowRelays: () -> Unit,
    onToggleOff: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            LiveDot()
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    stringRes(Res.string.nip46_signer_live),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                val relayStatus = signerRelayStatus(relayCount, liveRelayCount)
                val appsStatus = pluralStringRes(Res.plurals.nip46_signer_connected_count, connectedCount, connectedCount)
                // The relay count opens the list of relays, so it reads as a link.
                val linkStyle = TextLinkStyles(SpanStyle(fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline))
                Text(
                    buildAnnotatedString {
                        append(appsStatus)
                        append(" · ")
                        if (relayCount > 0) {
                            withLink(LinkAnnotation.Clickable("relays", linkStyle) { onShowRelays() }) { append(relayStatus) }
                        } else {
                            append(relayStatus)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
            Switch(checked = true, onCheckedChange = { onToggleOff() })
        }
    }
}

@Composable
private fun signerRelayStatus(
    relayCount: Int,
    liveRelayCount: Int,
): String =
    if (liveRelayCount < relayCount) {
        pluralStringRes(Res.plurals.nip46_signer_relays_some_down, relayCount, liveRelayCount, relayCount)
    } else {
        pluralStringRes(Res.plurals.nip46_signer_relays_all_live, relayCount, relayCount)
    }

/**
 * The relays the signer listens on (the inbox relays plus the ones paired nostrconnect apps picked),
 * each with its icon, name and whether the client is connected to it right now. Offline ones lead,
 * since those are the ones an app could fail to reach the signer on.
 */
@Composable
private fun SignerRelaysDialog(
    relays: Set<NormalizedRelayUrl>,
    connectedRelays: Set<NormalizedRelayUrl>,
    liveRelayCount: Int,
    onReconnect: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shortNotice = rememberShortNotice()
    val reconnectingStr = stringRes(Res.string.nip46_signer_reconnecting)
    val sorted =
        remember(relays, connectedRelays) {
            relays.sortedWith(compareBy<NormalizedRelayUrl> { it in connectedRelays }.thenBy { it.displayUrl() })
        }
    val anyOffline = liveRelayCount < relays.size

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(MaterialSymbols.Dns, contentDescription = null, modifier = Modifier.size(24.dp)) },
        title = { Text(stringRes(Res.string.nip46_signer_app_relays_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    signerRelayStatus(relays.size, liveRelayCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp),
                        contentPadding = PaddingValues(vertical = 6.dp),
                    ) {
                        items(sorted, key = { it.url }) { relay ->
                            SignerRelayRow(relay, online = relay in connectedRelays)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.close))
            }
        },
        dismissButton = {
            if (anyOffline) {
                TextButton(
                    onClick = {
                        onReconnect()
                        shortNotice.show(reconnectingStr)
                    },
                ) {
                    Text(stringRes(Res.string.nip46_signer_app_reconnect))
                }
            }
        },
    )
}

@Composable
private fun SignerRelayRow(
    relay: NormalizedRelayUrl,
    online: Boolean,
) {
    val info = loadRelayInfo(relay).value
    val displayUrl = remember(relay) { relay.displayUrl() }
    val name = info.name?.takeIf { it.isNotBlank() && it != displayUrl }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RobohashFallbackAsyncImage(
            robot = info.id ?: displayUrl,
            model = info.icon,
            contentDescription = null,
            colorFilter = RelayIconFilter,
            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)),
            loadProfilePicture = LocalDisplaySettings.current.showProfilePictures,
            loadRobohash = LocalDisplaySettings.current.loadRobohash,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                name ?: displayUrl,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (name != null) {
                Text(
                    displayUrl,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Nip46LiveStatus(online)
    }
}

@Composable
private fun LiveDot() {
    val transition = rememberInfiniteTransition(label = "live")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse",
    )
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(18.dp)) {
        Canvas(Modifier.size(18.dp)) { drawCircle(color = LiveGreen, alpha = alpha * 0.35f) }
        Canvas(Modifier.size(9.dp)) { drawCircle(color = LiveGreen) }
    }
}

@Composable
private fun QrHeroCard(
    uri: String,
    onCopy: () -> Unit,
    onNewSecret: () -> Unit,
    onRegenerate: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = Color.White,
            ) {
                QrCodeDrawer(
                    contents = uri,
                    modifier =
                        Modifier
                            .padding(16.dp)
                            .fillMaxWidth()
                            .aspectRatio(1f),
                )
            }
            Text(
                stringRes(Res.string.nip46_signer_scan_caption),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(onClick = onCopy, modifier = Modifier.weight(1f)) {
                    Icon(MaterialSymbols.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringRes(Res.string.nip46_signer_copy))
                }
                FilledTonalButton(onClick = onRegenerate, modifier = Modifier.weight(1f)) {
                    Icon(MaterialSymbols.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringRes(Res.string.nip46_signer_regenerate))
                }
            }
            TextButton(onClick = onNewSecret) {
                Text(stringRes(Res.string.nip46_signer_new_secret))
            }
        }
    }
}

@Composable
private fun ConnectSection(
    onScan: () -> Unit,
    onPaste: (String) -> Unit,
) {
    var showPaste by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringRes(Res.string.nip46_signer_connect_label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Button(
            onClick = onScan,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(54.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(MaterialSymbols.CameraAlt, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringRes(Res.string.nip46_signer_scan_connect), fontWeight = FontWeight.SemiBold)
        }

        TextButton(onClick = { showPaste = !showPaste }, modifier = Modifier.fillMaxWidth()) {
            Text(stringRes(Res.string.nip46_signer_paste_link))
        }

        AnimatedVisibility(visible = showPaste) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FormTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = stringRes(Res.string.nip46_signer_connect_hint),
                    leadingIcon = MaterialSymbols.Link,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions =
                        KeyboardActions(
                            onGo = {
                                if (input.isNotBlank()) {
                                    onPaste(input)
                                    input = ""
                                }
                            },
                        ),
                )
                Button(
                    onClick = {
                        if (input.isNotBlank()) {
                            onPaste(input)
                            input = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = input.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(),
                ) {
                    Text(stringRes(Res.string.nip46_signer_connect_button))
                }
            }
        }
    }
}

@Composable
private fun ConnectedAppsRow(
    count: Int,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                MaterialSymbols.Apps,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringRes(Res.string.nip46_signer_manage_apps),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    pluralStringRes(Res.plurals.nip46_signer_connected_count, count, count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                MaterialSymbols.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun ActivitySection(entries: List<Nip46ActivityEntry>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringRes(Res.string.nip46_signer_activity_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Nip46ActivityCard(entries)
    }
}

@Composable
private fun WarningCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Text(
            message,
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun ReadOnlyNotice() {
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(MaterialSymbols.Key, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
            Text(
                stringRes(Res.string.nip46_signer_readonly),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private suspend fun describe(result: Nip46SignerState.ConnectResult): String =
    when (result) {
        is Nip46SignerState.ConnectResult.Connected -> {
            result.name?.let { loadStringRes(Res.string.nip46_signer_connected_named, it) }
                ?: loadStringRes(Res.string.nip46_signer_connected_ok)
        }

        Nip46SignerState.ConnectResult.InvalidUri -> {
            loadStringRes(Res.string.nip46_signer_connect_invalid)
        }

        Nip46SignerState.ConnectResult.NoRelays -> {
            loadStringRes(Res.string.nip46_signer_connect_no_relays)
        }

        Nip46SignerState.ConnectResult.NotWriteable -> {
            loadStringRes(Res.string.nip46_signer_readonly)
        }

        Nip46SignerState.ConnectResult.Declined -> {
            loadStringRes(Res.string.nip46_signer_connect_declined)
        }

        is Nip46SignerState.ConnectResult.Failed -> {
            loadStringRes(Res.string.nip46_signer_connect_failed, result.reason)
        }
    }
