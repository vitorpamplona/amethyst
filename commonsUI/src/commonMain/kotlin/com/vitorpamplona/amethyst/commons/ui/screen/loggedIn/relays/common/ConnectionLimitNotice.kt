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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.ConnectionLimit
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.connection_limit_brave_fix
import com.vitorpamplona.amethyst.commons.resources.connection_limit_brave_notice
import com.vitorpamplona.amethyst.commons.resources.connection_limit_browser_notice
import com.vitorpamplona.amethyst.commons.resources.connection_limit_firefox_fix
import com.vitorpamplona.amethyst.commons.resources.connection_limit_other_fix
import com.vitorpamplona.amethyst.commons.resources.connection_limit_waiting
import com.vitorpamplona.amethyst.commons.resources.dismiss
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModelHost

/** From this many connections on, a limit costs readers too little to interrupt them: only the relay screens say it. */
private const val BANNER_BELOW_LIMIT = 100

private const val FIREFOX_CONFIG_PAGE = "about:config"
private const val FIREFOX_SETTING = "network.websocket.max-connections"

/**
 * Says over the app's screens that the browser allows too few relay connections, until the user
 * closes it. Emits nothing where there is no such limit, which is everywhere but in a browser. The
 * screens below it take [belowConnectionLimitBanner].
 */
@Composable
fun ConnectionLimitBanner(host: AccountViewModelHost) {
    val limit = bannerLimit(host) ?: return
    ConnectionLimitBanner(limit, host::dismissConnectionLimitNotice)
}

@Composable
private fun ConnectionLimitBanner(
    limit: ConnectionLimit,
    onDismiss: () -> Unit,
) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(MaterialSymbols.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            ConnectionLimitText(limit, Modifier.weight(1f).padding(vertical = 4.dp))
            IconButton(onClick = onDismiss) {
                Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.dismiss))
            }
        }
    }
}

/**
 * Takes back the top inset [ConnectionLimitBanner] already leaves, so a screen's top bar doesn't
 * leave it again below the banner. Changes nothing where nothing limits the connections.
 */
@Composable
fun Modifier.belowConnectionLimitBanner(host: AccountViewModelHost): Modifier {
    val limit = host.connectionLimit.collectAsStateWithLifecycle()
    val isLimited by remember(limit) { derivedStateOf { limit.value != null } }
    if (!isLimited) return this
    // Stays on, with nothing to consume, once the banner is closed: a changed value reaches the
    // screens' insets, where a removed modifier may not (see AppShellLayout's own consumption).
    val covered = if (bannerLimit(host) != null) WindowInsets.safeDrawing.only(WindowInsetsSides.Top) else WindowInsets(0, 0, 0, 0)
    return consumeWindowInsets(covered)
}

/** The limit the banner is about, if it shows. Without the waiting count, which it doesn't say and changes often. */
@Composable
private fun bannerLimit(host: AccountViewModelHost): ConnectionLimit? {
    val limit = host.connectionLimit.collectAsStateWithLifecycle()
    val dismissed = host.connectionLimitNoticeDismissed.collectAsStateWithLifecycle()
    val shown by remember(limit, dismissed) {
        derivedStateOf { limit.value?.takeIf { it.limit < BANNER_BELOW_LIMIT && !dismissed.value }?.copy(waiting = 0) }
    }
    return shown
}

/** The same on the relay screens, for as long as the limit lasts, with the relays it holds back now. */
@Composable
fun ConnectionLimitCard(
    limit: ConnectionLimit?,
    modifier: Modifier = Modifier,
) {
    if (limit == null) return
    ConnectionLimitText(
        limit,
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(24.dp))
            .padding(horizontal = 20.dp, vertical = 16.dp),
    )
}

@Composable
private fun ConnectionLimitText(
    limit: ConnectionLimit,
    modifier: Modifier = Modifier,
) {
    val notice =
        when (limit.cause) {
            ConnectionLimit.Cause.BRAVE_SHIELDS -> Res.plurals.connection_limit_brave_notice
            ConnectionLimit.Cause.FIREFOX_SETTING, ConnectionLimit.Cause.BROWSER -> Res.plurals.connection_limit_browser_notice
        }
    val fix =
        when (limit.cause) {
            ConnectionLimit.Cause.BRAVE_SHIELDS -> stringRes(Res.string.connection_limit_brave_fix)
            ConnectionLimit.Cause.FIREFOX_SETTING -> stringRes(Res.string.connection_limit_firefox_fix, FIREFOX_CONFIG_PAGE, FIREFOX_SETTING)
            ConnectionLimit.Cause.BROWSER -> stringRes(Res.string.connection_limit_other_fix)
        }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(pluralStringRes(notice, limit.limit, limit.limit), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(fix, style = MaterialTheme.typography.bodyMedium)
        if (limit.waiting > 0) {
            Text(
                text = pluralStringRes(Res.plurals.connection_limit_waiting, limit.waiting, limit.waiting),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.grayText,
            )
        }
    }
}

@Preview
@Composable
fun ConnectionLimitBannerPreview() {
    ThemeComparisonColumn {
        ConnectionLimitBanner(ConnectionLimit(30, 0, ConnectionLimit.Cause.BRAVE_SHIELDS), onDismiss = {})
    }
}

@Preview
@Composable
fun ConnectionLimitCardPreview() {
    ThemeComparisonColumn {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ConnectionLimit.Cause.entries.forEach { ConnectionLimitCard(ConnectionLimit(200, 12, it)) }
        }
    }
}
