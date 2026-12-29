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

package com.vitorpamplona.amethyst.commons.ui.layouts

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.pointer.PointerEvent
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

/** The browser's own event class. */
private external class WheelEvent : JsAny

private val redispatchWheel: (event: PointerEvent, dxPx: Float) -> Unit = { event, dxPx ->
    (event.nativeEvent as? WheelEvent)?.let { sendWheelAgain(it, dxPx.toDouble()) }
}

/** Dispatches a copy of the browser's wheel event, after the current one is handled, to the same canvas. */
@Composable
internal actual fun rememberWheelRedispatcher(): (event: PointerEvent, dxPx: Float) -> Unit = redispatchWheel

// Read while the event is being handled: its target is gone afterwards. A browser measures in CSS
// pixels. The move back is for Compose, which takes a wheel event's position as the pointer's and
// would otherwise hover what sits mid-column.
private fun sendWheelAgain(
    event: WheelEvent,
    dxPx: Double,
): Unit =
    js(
        """{
            const target = event.composedPath ? event.composedPath()[0] : null
            if (target) {
                const at = {
                    bubbles: true, cancelable: true, composed: true, view: globalThis,
                    clientY: event.clientY, screenY: event.screenY, buttons: event.buttons,
                    ctrlKey: event.ctrlKey, shiftKey: event.shiftKey, altKey: event.altKey, metaKey: event.metaKey
                }
                const dx = dxPx / globalThis.devicePixelRatio
                const wheel = Object.assign({}, at, {
                    clientX: event.clientX + dx, screenX: event.screenX + dx,
                    deltaX: event.deltaX, deltaY: event.deltaY, deltaZ: event.deltaZ, deltaMode: event.deltaMode
                })
                const back = Object.assign({}, at, { clientX: event.clientX, screenX: event.screenX, pointerType: 'mouse', isPrimary: true })
                setTimeout(() => {
                    target.dispatchEvent(new WheelEvent('wheel', wheel))
                    target.dispatchEvent(new PointerEvent('pointermove', back))
                }, 0)
            }
        }""",
    )
