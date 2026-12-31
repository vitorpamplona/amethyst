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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** One brief confirmation on screen: [id] tells two equal messages shown in a row apart. */
data class InAppNotice(
    val message: String,
    val durationMs: Long,
    val id: Long,
)

/**
 * The brief confirmations ("Copied to clipboard") of a platform with no system toast (Desktop,
 * iOS): [ShortNotice] there posts here and [InAppShortNoticeHost] shows the newest one for a
 * moment. A new one replaces the one on screen, as a toast does.
 */
object InAppShortNotices {
    const val SHORT_MS = 2_000L
    const val LONG_MS = 4_000L

    private val _current = MutableStateFlow<InAppNotice?>(null)
    val current: StateFlow<InAppNotice?> = _current

    private var nextId = 0L

    fun show(
        message: String,
        durationMs: Long = SHORT_MS,
    ) {
        _current.update { InAppNotice(message, durationMs, nextId++) }
    }

    /** Takes [notice] off screen, unless a newer one already replaced it. */
    fun dismiss(notice: InAppNotice) {
        _current.update { if (it?.id == notice.id) null else it }
    }
}

/** Shows [InAppShortNotices]' message, near the bottom of the window, over everything. */
@Composable
fun InAppShortNoticeHost() {
    val notice by InAppShortNotices.current.collectAsStateWithLifecycle()
    val shown = notice ?: return

    LaunchedEffect(shown.id) {
        delay(shown.durationMs)
        InAppShortNotices.dismiss(shown)
    }

    Popup(alignment = Alignment.BottomCenter, offset = IntOffset(0, -96)) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 4.dp,
        ) {
            Text(shown.message, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}
