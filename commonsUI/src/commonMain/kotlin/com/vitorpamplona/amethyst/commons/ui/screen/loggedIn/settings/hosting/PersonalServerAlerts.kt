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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.hosting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.hosting.ServerAlert
import com.vitorpamplona.amethyst.commons.hosting.formatTransfer
import com.vitorpamplona.amethyst.commons.hosting.personalServerWatch
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dismiss
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_cpu_text
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_cpu_title
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_crashed_text
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_crashed_title
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_disk_text
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_disk_title
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_memory_text
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_memory_title
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_open
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_transfer_pace_text
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_transfer_text
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_transfer_title
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_unreachable_text
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_unreachable_title
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_update_text
import com.vitorpamplona.amethyst.commons.resources.hosting_alert_update_title
import com.vitorpamplona.amethyst.commons.resources.hosting_resize
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/**
 * Checks the account's server from time to time for as long as the signed-in app runs
 * ([com.vitorpamplona.amethyst.commons.hosting.PersonalServerWatch]); placed once, beside the
 * shell's other account-wide hosts. Nothing happens for an account without a server.
 */
@Composable
fun PersonalServerWatchHost(accountViewModel: AccountViewModel) {
    val services = LocalAppServices.current
    val account = accountViewModel.account
    val watch = remember(account) { account.personalServerWatch(services) }
    LaunchedEffect(watch) { watch.run() }
}

/**
 * What is wrong with the account's server, as cards: on top of the notifications, so the owner
 * sees it whatever they came for. Each one says what happened and when, and offers the fix
 * (a bigger size, or the server's screen) or to dismiss it.
 */
@Composable
fun PersonalServerAlertCards(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val services = LocalAppServices.current
    val account = accountViewModel.account
    val watch = remember(account) { account.personalServerWatch(services) }
    val alerts by watch.alerts.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    if (alerts.isEmpty()) return
    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        alerts.forEach { alert ->
            ServerAlertCard(
                alert = alert,
                onFix = { nav.nav(Route.PersonalServer(resize = alert.kind.needsBiggerSize)) },
                onDismiss = { scope.launch { watch.dismiss(alert) } },
            )
        }
    }
}

@Composable
internal fun ServerAlertCard(
    alert: ServerAlert,
    onFix: () -> Unit,
    onDismiss: () -> Unit,
) {
    val severe = alert.kind == ServerAlert.Kind.UNREACHABLE || alert.kind == ServerAlert.Kind.CRASHED || alert.kind == ServerAlert.Kind.DISK
    val container = if (severe) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val content = if (severe) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Surface(shape = RoundedCornerShape(16.dp), color = container, contentColor = content, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(alert.kind.icon(), contentDescription = null, modifier = Modifier.size(22.dp))
                Text(stringRes(alert.kind.title()), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
            Text(alert.text(), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text(stringRes(Res.string.dismiss), color = content) }
                Button(onClick = onFix, contentPadding = ButtonDefaults.SmallContentPadding) {
                    Text(stringRes(if (alert.kind.needsBiggerSize) Res.string.hosting_resize else Res.string.hosting_alert_open))
                }
            }
        }
    }
}

/** What happened, with when, or for the transfer, how much. */
@Composable
private fun ServerAlert.text(): String {
    if (kind == ServerAlert.Kind.TRANSFER) {
        val included = includedBytes?.let { formatTransfer(it, binaryUnits) }.orEmpty()
        val projected = projectedBytes
        return if (projected != null) {
            stringRes(Res.string.hosting_alert_transfer_pace_text, formatTransfer(projected, binaryUnits), included)
        } else {
            stringRes(Res.string.hosting_alert_transfer_text, formatTransfer(usedBytes ?: 0, binaryUnits), included)
        }
    }
    val text = kind.text()
    return if (text.second) stringRes(text.first, formatDateTime(timeShown() * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.SHORT)) else stringRes(text.first)
}

/** When the text dates it: since it started for an ongoing problem, the latest one for a crash or a failed update. */
private fun ServerAlert.timeShown(): Long =
    when (kind) {
        ServerAlert.Kind.CRASHED, ServerAlert.Kind.UPDATE_FAILED -> last
        else -> since
    }

private fun ServerAlert.Kind.title(): StringResource =
    when (this) {
        ServerAlert.Kind.MEMORY -> Res.string.hosting_alert_memory_title
        ServerAlert.Kind.CPU -> Res.string.hosting_alert_cpu_title
        ServerAlert.Kind.CRASHED -> Res.string.hosting_alert_crashed_title
        ServerAlert.Kind.DISK -> Res.string.hosting_alert_disk_title
        ServerAlert.Kind.UNREACHABLE -> Res.string.hosting_alert_unreachable_title
        ServerAlert.Kind.UPDATE_FAILED -> Res.string.hosting_alert_update_title
        ServerAlert.Kind.TRANSFER -> Res.string.hosting_alert_transfer_title
    }

/** The text, and whether it takes the time. */
private fun ServerAlert.Kind.text(): Pair<StringResource, Boolean> =
    when (this) {
        ServerAlert.Kind.MEMORY -> Res.string.hosting_alert_memory_text to true
        ServerAlert.Kind.CPU -> Res.string.hosting_alert_cpu_text to true
        ServerAlert.Kind.CRASHED -> Res.string.hosting_alert_crashed_text to true
        ServerAlert.Kind.DISK -> Res.string.hosting_alert_disk_text to false
        ServerAlert.Kind.UNREACHABLE -> Res.string.hosting_alert_unreachable_text to true
        ServerAlert.Kind.UPDATE_FAILED -> Res.string.hosting_alert_update_text to true
        ServerAlert.Kind.TRANSFER -> Res.string.hosting_alert_transfer_text to false
    }

private fun ServerAlert.Kind.icon(): MaterialSymbol =
    when (this) {
        ServerAlert.Kind.MEMORY -> MaterialSymbols.Dashboard
        ServerAlert.Kind.CPU -> MaterialSymbols.AutoMirrored.ShowChart
        ServerAlert.Kind.CRASHED -> MaterialSymbols.Error
        ServerAlert.Kind.DISK -> MaterialSymbols.Storage
        ServerAlert.Kind.UNREACHABLE -> MaterialSymbols.CloudOff
        ServerAlert.Kind.UPDATE_FAILED -> MaterialSymbols.Warning
        ServerAlert.Kind.TRANSFER -> MaterialSymbols.SwapVert
    }
