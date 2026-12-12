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
package com.vitorpamplona.amethyst.commons.ui.components.toasts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.notices.UserNotice
import com.vitorpamplona.amethyst.commons.notices.ui.glyph
import com.vitorpamplona.amethyst.commons.notices.ui.loadText
import com.vitorpamplona.amethyst.commons.notices.ui.text
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor

/** A brief "it worked" message: plain [message] text, or a success [notice] worded here. */
@Immutable
class Confirmation(
    val message: String? = null,
    val notice: UserNotice? = null,
)

/**
 * Where a platform's short notice ([com.vitorpamplona.amethyst.commons.ui.components.rememberShortNotice])
 * sends its message when the platform has no toast of its own (desktop, iOS): the app's snackbar.
 */
val LocalConfirmations = staticCompositionLocalOf<ToastManager?> { null }

/** Lift above a bottom navigation bar, which a snackbar must not cover. */
private val SNACKBAR_BOTTOM_OFFSET = 96.dp

/**
 * Shows [ToastManager.confirmations] one at a time as a snackbar along the bottom of the window,
 * over whatever screen is open, with a check glyph (or the notice's own glyph). It needs no slot in a
 * Scaffold, so the app shell and any other window that shows the account's messages can host it.
 */
@Composable
fun ConfirmationSnackbarHost(toastManager: ToastManager) {
    val hostState = remember { SnackbarHostState() }
    val glyphs = remember { HashMap<String, UserNotice>() }

    LaunchedEffect(toastManager) {
        toastManager.confirmations.collect { confirmation ->
            val notice = confirmation.notice
            val text = confirmation.message ?: notice?.text()?.message?.loadText() ?: return@collect
            if (notice != null) glyphs[text] = notice
            // Suspends until this one is gone, so they queue.
            hostState.showSnackbar(text)
            glyphs.remove(text)
        }
    }

    val data = hostState.currentSnackbarData ?: return
    val offset = with(LocalDensity.current) { SNACKBAR_BOTTOM_OFFSET.roundToPx() }
    Popup(
        alignment = Alignment.BottomCenter,
        offset = IntOffset(0, -offset),
        properties = PopupProperties(focusable = false),
    ) {
        SnackbarHost(hostState) {
            val symbol = glyphs[data.visuals.message]?.glyph() ?: MaterialSymbols.CheckCircle
            Snackbar(modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(symbol = symbol, contentDescription = null, tint = MaterialTheme.colorScheme.allGoodColor, modifier = Modifier.size(20.dp))
                    Text(data.visuals.message)
                }
            }
        }
    }
}
