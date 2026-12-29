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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import kotlinx.collections.immutable.ImmutableList

/**
 * Accepts the media the platform hands to a field as content, all of one paste or drop in one call.
 * Android: anything pasted, dropped or sent by the keyboard (GIFs, stickers). Desktop: files and
 * images dropped on the field. Web: files pasted into it or dropped on it. iOS: nothing yet. Desktop and iOS take a paste through
 * [mediaPasteProviders], which the same field must provide too.
 */
expect fun Modifier.imageContentReceiver(onMedia: (ImmutableList<SelectedMedia>) -> Unit): Modifier

/**
 * What to provide around a text field so that a paste into it (key, menu or accessibility action)
 * hands an image on the clipboard to [onMedia] instead of doing nothing. Text pastes as always.
 *
 * Compose implements `Modifier.contentReceiver` on Android only (CMP-1263; elsewhere it throws), but
 * every paste of a text field goes through its LocalClipboard, so desktop and iOS swap that one. Empty
 * on Android and on the web, whose page gets the paste itself, and when [onMedia] is null; keep that constant for a field. [editable] is whether the
 * field takes a paste now.
 */
@Composable
expect fun mediaPasteProviders(
    editable: Boolean,
    onMedia: ((ImmutableList<SelectedMedia>) -> Unit)?,
): Array<out ProvidedValue<*>>
