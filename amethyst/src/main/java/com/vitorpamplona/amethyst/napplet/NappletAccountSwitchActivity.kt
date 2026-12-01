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
package com.vitorpamplona.amethyst.napplet

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.Amethyst
import com.vitorpamplona.amethyst.commons.account.AccountInfo
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.account_switch_active_account
import com.vitorpamplona.amethyst.commons.resources.account_switch_select_account
import com.vitorpamplona.amethyst.commons.resources.browser_pill_switch_account_desc
import com.vitorpamplona.amethyst.commons.resources.profile_image
import com.vitorpamplona.amethyst.commons.ui.components.RobohashFallbackAsyncImage
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.toShortDisplay
import com.vitorpamplona.amethyst.ui.theme.AmethystTheme
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull

/**
 * Translucent main-process dialog that lets the user pick a saved account when tapping "Switch
 * account" inside a full-screen `:napplet` browser or napplet window. Runs exclusively in the
 * trusted main process so the keyless `:napplet` sandbox never learns about saved accounts.
 */
class NappletAccountSwitchActivity : ComponentActivity() {
    private var shown: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val pending by NappletAccountSwitchCoordinator.pending.collectAsStateWithLifecycle()
            val request = pending.firstOrNull()
            LaunchedEffect(request == null) { if (request == null) finish() }
            if (request != null) {
                SideEffect { shown = request.token }
                key(request.token) {
                    AmethystTheme {
                        NappletAccountSwitchDialog(
                            onSelect = { account -> NappletAccountSwitchCoordinator.complete(request.token, account) },
                            onDismiss = { NappletAccountSwitchCoordinator.cancel(request.token) },
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) shown?.let(NappletAccountSwitchCoordinator::cancel)
        super.onDestroy()
    }
}

@Composable
private fun NappletAccountSwitchDialog(
    onSelect: (AccountInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.75f
    val sessionManager = Amethyst.instance.sessionManager
    val accounts by sessionManager.localPreferences
        .accountsFlow()
        .collectAsStateWithLifecycle()
    val activeNpub = remember { sessionManager.currentAccountNPub() }

    LaunchedEffect(Unit) {
        if (accounts == null) {
            sessionManager.localPreferences.allSavedAccounts()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .heightIn(max = maxHeight),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier =
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 20.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                    Text(
                        text = stringRes(Res.string.account_switch_select_account),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringRes(Res.string.browser_pill_switch_account_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(12.dp))
                accounts?.forEach { acc ->
                    key(acc.npub) {
                        NappletAccountRow(
                            acc = acc,
                            isCurrent = acc.npub == activeNpub,
                            onClick = { onSelect(acc) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NappletAccountRow(
    acc: AccountInfo,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val hex = remember(acc.npub) { decodePublicKeyAsHexOrNull(acc.npub) }
    val user = remember(hex) { hex?.let { LocalCache.getUserIfExists(it) } }
    val bestName = remember(user) { user?.metadataOrNull()?.bestName() }
    val picture = remember(user) { user?.profilePicture() }
    val shortNpub = remember(acc.npub) { acc.npub.toShortDisplay() }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RobohashFallbackAsyncImage(
            robot = hex ?: acc.npub,
            model = picture,
            contentDescription = stringRes(Res.string.profile_image),
            modifier = Modifier.size(44.dp).clip(CircleShape),
            loadProfilePicture = true,
            loadRobohash = true,
            autoPlayGif = false,
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            if (!bestName.isNullOrBlank()) {
                Text(
                    text = bestName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = shortNpub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isCurrent) {
            Spacer(Modifier.width(12.dp))
            Icon(
                symbol = MaterialSymbols.RadioButtonChecked,
                contentDescription = stringRes(Res.string.account_switch_active_account),
                tint = MaterialTheme.colorScheme.secondary,
            )
        }
    }
}
