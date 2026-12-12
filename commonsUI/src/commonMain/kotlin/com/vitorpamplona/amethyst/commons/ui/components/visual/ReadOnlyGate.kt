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
package com.vitorpamplona.amethyst.commons.ui.components.visual

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.keystorage.KeyStorageStatus
import com.vitorpamplona.amethyst.commons.keystorage.keepsKeys
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.ebook_read
import com.vitorpamplona.amethyst.commons.resources.follow
import com.vitorpamplona.amethyst.commons.resources.key_not_kept_badge
import com.vitorpamplona.amethyst.commons.resources.post
import com.vitorpamplona.amethyst.commons.resources.reactions_settings_like
import com.vitorpamplona.amethyst.commons.resources.reactions_settings_reply
import com.vitorpamplona.amethyst.commons.resources.reactions_settings_zap
import com.vitorpamplona.amethyst.commons.resources.read_only_body
import com.vitorpamplona.amethyst.commons.resources.read_only_login_with_key
import com.vitorpamplona.amethyst.commons.resources.visual_read_only
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.keystorage.LocalKeyStorage
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/** Opens the read-only sheet: what every control a public-key login can't use does on a tap. */
fun AccountViewModel.showReadOnly() = toastManager.readOnly()

/** The tint of a control a read-only account can't use: the same colour, faded, so it reads as off. */
fun Color.lockedIf(readOnly: Boolean): Color = if (readOnly) copy(alpha = alpha * 0.4f) else this

/**
 * One sheet for every action a public-key login can't do: the read-only mark, what still works and
 * what doesn't as struck chips, one sentence, and the way out. [onLogin] is null where no login
 * screen can open (a window without the account switcher); the button is left out then.
 */
@Composable
fun ReadOnlySheet(
    onLogin: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { GlyphDisc(MaterialSymbols.VisibilityOff, VisualTone.WARN, contentDescription = null, size = 48.dp) },
        title = { Text(stringRes(Res.string.visual_read_only)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ConsequenceRow(
                    listOf(
                        Consequence(MaterialSymbols.Visibility, stringRes(Res.string.ebook_read), VisualTone.GOOD),
                        Consequence(MaterialSymbols.Edit, stringRes(Res.string.post), VisualTone.NEUTRAL, struck = true),
                        Consequence(MaterialSymbols.Reply, stringRes(Res.string.reactions_settings_reply), VisualTone.NEUTRAL, struck = true),
                        Consequence(MaterialSymbols.Favorite, stringRes(Res.string.reactions_settings_like), VisualTone.NEUTRAL, struck = true),
                        Consequence(MaterialSymbols.Bolt, stringRes(Res.string.reactions_settings_zap), VisualTone.NEUTRAL, struck = true),
                        Consequence(MaterialSymbols.PersonAdd, stringRes(Res.string.follow), VisualTone.NEUTRAL, struck = true),
                    ),
                )
                Text(stringRes(Res.string.read_only_body), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            if (onLogin != null) {
                Button(onClick = {
                    onDismiss()
                    onLogin()
                }) {
                    Icon(symbol = MaterialSymbols.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringRes(Res.string.read_only_login_with_key), modifier = Modifier.padding(start = 8.dp))
                }
            } else {
                TextButton(onClick = onDismiss) { Text(stringRes(Res.string.close)) }
            }
        },
        dismissButton =
            if (onLogin != null) {
                { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.close)) } }
            } else {
                null
            },
    )
}

/**
 * The mark on the logged-in account's avatar: an eye that is off for a read-only (public key) login,
 * a key that is off where this device could not keep the account's private key (it is gone after a
 * restart). Nothing otherwise. [content] is the avatar.
 */
@Composable
fun AccountAvatarWithBadge(
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
    badgeSize: Dp = 16.dp,
    content: @Composable () -> Unit,
) {
    val readOnly = !accountViewModel.isWriteable()
    val keyNotKept = !readOnly && rememberKeyNotKept(accountViewModel)
    Box(modifier) {
        content()
        if (readOnly) {
            Box(Modifier.align(Alignment.BottomEnd)) {
                HoverTooltip(stringRes(Res.string.visual_read_only)) { ReadOnlyBadge(size = badgeSize) }
            }
        } else if (keyNotKept) {
            val label = stringRes(Res.string.key_not_kept_badge)
            Box(Modifier.align(Alignment.BottomEnd)) {
                HoverTooltip(label) { GlyphDisc(MaterialSymbols.KeyOff, VisualTone.WARN, contentDescription = label, size = badgeSize) }
            }
        }
    }
}

/** Whether this account holds a private key that the device's key storage is not keeping. */
@Composable
private fun rememberKeyNotKept(accountViewModel: AccountViewModel): Boolean {
    val storage = LocalKeyStorage.current ?: return false
    val status by storage.status.collectAsStateWithLifecycle()
    return accountViewModel.account.settings.keyPair.privKey != null &&
        status != KeyStorageStatus.Unknown &&
        !status.keepsKeys()
}
