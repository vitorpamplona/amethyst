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

package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.runtime.Composable
import kotlin.js.ExperimentalWasmJsInterop

private val shortNotice = ShortNotice { message -> showToast(message, 2000) }

private val longNotice = ShortNotice { message -> showToast(message, 5000) }

@Composable
actual fun rememberShortNotice(): ShortNotice = shortNotice

@Composable
actual fun rememberLongNotice(): ShortNotice = longNotice

/** For code outside composition. */
internal fun showNotice(message: String) = showToast(message, 5000)

// An element over the canvas, like Android's toast: it takes no clicks, and a new one replaces the
// last. The message is set as text, never as HTML.
private fun showToast(
    message: String,
    millis: Int,
): Unit =
    js(
        """{
            const old = document.getElementById('amethyst-notice')
            if (old) old.remove()
            const notice = document.createElement('div')
            notice.id = 'amethyst-notice'
            notice.setAttribute('role', 'status')
            notice.textContent = message
            notice.style.cssText = 'position:fixed;left:50%;bottom:96px;transform:translateX(-50%);max-width:80vw;' +
                'padding:10px 18px;border-radius:24px;background:rgba(50,50,50,0.95);color:#fff;' +
                'font:14px system-ui,sans-serif;text-align:center;overflow-wrap:anywhere;pointer-events:none;z-index:2147483647'
            document.body.appendChild(notice)
            setTimeout(() => notice.remove(), millis)
        }""",
    )
