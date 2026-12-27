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

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import kotlinx.coroutines.launch

/**
 * A modal that fits the window: a bottom sheet on a phone, where the thumb is, and a centered
 * dialog on a tablet, laptop or desktop window, where a sheet rising from the bottom edge of a
 * wide window reads as a phone app stretched out. The window size comes from [LocalScreenLayout],
 * the same signal that picks the bottom bar or the drawer.
 *
 * [content] gets `close`, which dismisses the modal the way it opened: the sheet slides away
 * first, the dialog just goes. Call it after a choice instead of [onDismissRequest] directly.
 *
 * While [dismissible] is false (a payment going out) the user can't close it: the sheet refuses to
 * be swiped, tapped or backed away, and the dialog ignores Escape and clicks outside. Gating only
 * [onDismissRequest] isn't enough for the sheet, which would slide away first and leave an
 * invisible modal blocking the screen.
 *
 * The dialog animates its size, so content that swaps for a shorter or taller one (Send turning
 * into an address payment) resizes smoothly instead of jumping to a new center.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdaptiveModal(
    onDismissRequest: () -> Unit,
    dismissible: Boolean = true,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    if (LocalScreenLayout.current.isLargeScreen) {
        Dialog(
            onDismissRequest = { if (dismissible) onDismissRequest() },
            properties =
                DialogProperties(
                    dismissOnBackPress = dismissible,
                    dismissOnClickOutside = dismissible,
                    usePlatformDefaultWidth = false,
                ),
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 6.dp,
                modifier = Modifier.padding(24.dp).widthIn(min = 360.dp, max = 520.dp).heightIn(max = 720.dp),
            ) {
                Column(Modifier.animateContentSize().padding(top = 24.dp, bottom = 8.dp)) { content(onDismissRequest) }
            }
        }
        return
    }

    // Read at the moment of the gesture, so a send that starts after the sheet opened still holds it.
    val canDismiss by rememberUpdatedState(dismissible)
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden || canDismiss })
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = { if (canDismiss) onDismissRequest() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.navigationBarsPadding()) {
            content { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismissRequest() } }
        }
    }
}
