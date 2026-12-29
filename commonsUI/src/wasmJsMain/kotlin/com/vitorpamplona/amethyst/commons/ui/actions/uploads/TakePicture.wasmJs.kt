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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.ui.actions.uploads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlin.js.ExperimentalWasmJsInterop

// A phone's browser opens the camera app for a file field marked `capture`, and asks for whatever
// permission it needs. A computer's browser has no such field, so the button is left out there.

actual val canCaptureFromCamera: Boolean get() = hasCaptureField()

@Composable
actual fun TakePicture(onPictureTaken: (ImmutableList<SelectedMedia>) -> Unit) {
    val onTaken by rememberUpdatedState(onPictureTaken)
    LaunchedEffect(Unit) { onTaken(pickMedia(listOf("image/*"), multiple = false, camera = true).toImmutableList()) }
}

@Composable
actual fun TakeVideo(onVideoTaken: (ImmutableList<SelectedMedia>) -> Unit) {
    val onTaken by rememberUpdatedState(onVideoTaken)
    LaunchedEffect(Unit) { onTaken(pickMedia(listOf("video/*"), multiple = false, camera = true).toImmutableList()) }
}

private fun hasCaptureField(): Boolean = js("'capture' in document.createElement('input')")
