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

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.event_sync_cancel
import com.vitorpamplona.amethyst.commons.resources.event_sync_mobile_data_dialog_title
import com.vitorpamplona.amethyst.commons.resources.event_sync_start_anyway
import com.vitorpamplona.amethyst.commons.resources.event_sync_wifi_warning
import com.vitorpamplona.amethyst.commons.ui.stringRes
import org.jetbrains.compose.resources.StringResource

/**
 * "Use mobile data?": asked before a relay tool that moves a lot of data starts on a metered
 * connection. Relay Sync and the Relay Checkup share it; each passes its own [message] and
 * [confirmLabel].
 */
@Composable
fun MobileDataConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    message: StringResource = Res.string.event_sync_wifi_warning,
    confirmLabel: StringResource = Res.string.event_sync_start_anyway,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.event_sync_mobile_data_dialog_title)) },
        text = { Text(stringRes(message)) },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(stringRes(confirmLabel))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.event_sync_cancel))
            }
        },
    )
}
