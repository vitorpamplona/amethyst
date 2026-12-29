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

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.copyToTemp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch

/**
 * Compose hands no pasted or dropped file to a text field on the web, so the page's own events do
 * ([PageFiles]). While files are dragged over the page, the field that would take them is outlined.
 */
actual fun Modifier.imageContentReceiver(onMedia: (ImmutableList<SelectedMedia>) -> Unit): Modifier =
    composed {
        val currentOnMedia by rememberUpdatedState(onMedia)
        val scope = rememberCoroutineScope()
        val field =
            remember(scope) {
                FileField { files ->
                    scope.launch {
                        val media = files.copyToTemp()
                        if (media.isNotEmpty()) currentOnMedia(media.toImmutableList())
                    }
                }
            }
        DisposableEffect(field) {
            PageFiles.add(field)
            onDispose { PageFiles.remove(field) }
        }
        val highlight = MaterialTheme.colorScheme.primary

        onGloballyPositioned { field.bounds = it.boundsInWindow() }
            .onFocusEvent { field.focused = it.hasFocus }
            // Takes no drag: Compose asks it, and only when no dialog or menu covers it, if it would.
            .dragAndDropTarget(shouldStartDragAndDrop = { field.answerProbe() }, target = field)
            .drawWithContent {
                drawContent()
                if (field.hovered) {
                    val stroke = 2.dp.toPx()
                    val corner = CornerRadius(12.dp.toPx())
                    drawRoundRect(highlight, cornerRadius = corner, alpha = 0.08f)
                    drawRoundRect(
                        color = highlight,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = corner,
                        style = Stroke(stroke),
                    )
                }
            }
    }

/** The page hands a paste to the focused field itself ([PageFiles]). */
@Composable
actual fun mediaPasteProviders(
    editable: Boolean,
    onMedia: ((ImmutableList<SelectedMedia>) -> Unit)?,
): Array<out ProvidedValue<*>> = emptyArray()
