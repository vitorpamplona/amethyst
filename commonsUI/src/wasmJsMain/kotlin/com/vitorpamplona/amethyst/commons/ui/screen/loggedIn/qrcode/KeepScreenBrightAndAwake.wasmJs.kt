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

package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

/** Keeps the screen on while a QR code shows. A page can't change the brightness. */
@Composable
actual fun KeepScreenBrightAndAwake() {
    DisposableEffect(Unit) {
        val wakeLock = holdWakeLock()
        onDispose { releaseWakeLock(wakeLock) }
    }
}

// The browser drops the lock whenever the page is hidden, so it is asked for again on the way back.
private fun holdWakeLock(): JsAny =
    js(
        """(() => {
            const held = { released: false, lock: null, request: null }
            held.request = () => {
                const wakeLock = globalThis.navigator.wakeLock
                if (!wakeLock || held.released || document.visibilityState !== 'visible') return
                wakeLock.request('screen').then(lock => {
                    if (held.released) lock.release().catch(() => {})
                    else held.lock = lock
                }, () => {})
            }
            document.addEventListener('visibilitychange', held.request)
            held.request()
            return held
        })()""",
    )

private fun releaseWakeLock(held: JsAny): Unit =
    js(
        """{
            held.released = true
            document.removeEventListener('visibilitychange', held.request)
            if (held.lock) held.lock.release().catch(() => {})
        }""",
    )
