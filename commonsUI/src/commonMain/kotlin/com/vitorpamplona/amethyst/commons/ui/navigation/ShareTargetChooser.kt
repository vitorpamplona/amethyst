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
package com.vitorpamplona.amethyst.commons.ui.navigation

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.accessibility_scan_qr_code
import com.vitorpamplona.amethyst.commons.resources.new_highlight_title
import com.vitorpamplona.amethyst.commons.resources.new_picture
import com.vitorpamplona.amethyst.commons.resources.new_post
import com.vitorpamplona.amethyst.commons.resources.new_short_video
import com.vitorpamplona.amethyst.commons.resources.share_received_as_dm
import com.vitorpamplona.amethyst.commons.resources.share_received_as_video
import com.vitorpamplona.amethyst.commons.resources.share_received_title
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionRow
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionSection
import com.vitorpamplona.amethyst.commons.ui.stringRes
import org.jetbrains.compose.resources.StringResource

/**
 * Asks what to do with something another app shared, where the system's share sheet can't: Android
 * lists each [ShareTarget] there, a web app has a single entry. [preview] shows what came, since any
 * site can send something here, and [warning] what is wrong with it.
 */
@Composable
fun ShareTargetChooser(
    targets: List<ShareTarget>,
    preview: String?,
    warning: String?,
    onChoose: (ShareTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    M3ActionDialog(title = stringRes(Res.string.share_received_title), onDismiss = onDismiss) {
        preview?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        warning?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        if (targets.isNotEmpty()) {
            M3ActionSection {
                targets.forEach { target ->
                    M3ActionRow(icon = target.icon(), text = stringRes(target.label())) { onChoose(target) }
                }
            }
        }
    }
}

private fun ShareTarget.icon(): MaterialSymbol =
    when (this) {
        ShareTarget.NEW_POST -> MaterialSymbols.Edit
        ShareTarget.DIRECT_MESSAGE -> MaterialSymbols.Mail
        ShareTarget.HIGHLIGHT -> MaterialSymbols.FormatQuote
        ShareTarget.PICTURE -> MaterialSymbols.Image
        ShareTarget.SHORT_VIDEO -> MaterialSymbols.Movie
        ShareTarget.VIDEO -> MaterialSymbols.Videocam
        ShareTarget.SCAN_QR -> MaterialSymbols.QrCode2
    }

private fun ShareTarget.label(): StringResource =
    when (this) {
        ShareTarget.NEW_POST -> Res.string.new_post
        ShareTarget.DIRECT_MESSAGE -> Res.string.share_received_as_dm
        ShareTarget.HIGHLIGHT -> Res.string.new_highlight_title
        ShareTarget.PICTURE -> Res.string.new_picture
        ShareTarget.SHORT_VIDEO -> Res.string.new_short_video
        ShareTarget.VIDEO -> Res.string.share_received_as_video
        ShareTarget.SCAN_QR -> Res.string.accessibility_scan_qr_code
    }
