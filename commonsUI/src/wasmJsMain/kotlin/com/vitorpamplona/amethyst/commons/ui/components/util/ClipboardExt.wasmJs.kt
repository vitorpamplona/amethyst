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
package com.vitorpamplona.amethyst.commons.ui.components.util

import androidx.compose.ui.platform.Clipboard
import com.vitorpamplona.amethyst.commons.ui.platform.clipboardHoldsText
import com.vitorpamplona.amethyst.commons.ui.platform.copyText
import com.vitorpamplona.amethyst.commons.ui.platform.readClipboard
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

// Compose's own web clipboard needs HTTPS and drops a refusal, so these talk to the browser. A copy
// it refuses even so is only logged: this has no way to report it, and callers don't expect a throw.
actual suspend fun Clipboard.setText(text: String) =
    suspendCancellableCoroutine { continuation ->
        copyText(text) { if (continuation.isActive) continuation.resume(Unit) }
    }

actual suspend fun Clipboard.getText(): String? = readClipboard()

// False until the user lets the page read the clipboard for good: before that, asking would prompt.
actual suspend fun Clipboard.hasText(): Boolean = clipboardHoldsText()

// A browser can't mark a clip sensitive: an ordinary copy.
actual suspend fun Clipboard.setSensitiveText(text: String) = setText(text)
