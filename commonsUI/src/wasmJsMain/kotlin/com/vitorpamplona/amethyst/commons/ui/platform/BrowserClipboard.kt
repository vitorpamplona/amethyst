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

package com.vitorpamplona.amethyst.commons.ui.platform

import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop

/** Copies [text]; [onDone] gets false when the browser refused it. */
internal fun copyText(
    text: String,
    onDone: (Boolean) -> Unit,
) = writeClipboardText(text) { copied ->
    if (!copied) Log.w("BrowserClipboard") { "The browser refused to copy" }
    onDone(copied)
}

/** The clipboard's text; null when it holds none or the user or the browser said no. */
internal suspend fun readClipboard(): String? =
    suspendCancellableCoroutine { continuation ->
        readClipboardText { text -> if (continuation.isActive) continuation.resume(text) }
    }

/** Whether there is text to paste, asked without ever showing the browser's own paste prompt. */
internal suspend fun clipboardHoldsText(): Boolean =
    suspendCancellableCoroutine { continuation ->
        hasClipboardText { held -> if (continuation.isActive) continuation.resume(held) }
    }

/** Whether this browser takes a picture onto the clipboard. */
internal fun canCopyImage(): Boolean = js("typeof globalThis.ClipboardItem === 'function' && !!globalThis.navigator.clipboard && !!globalThis.navigator.clipboard.write")

/** Copies a PNG; false when the browser refused it. */
internal suspend fun copyPng(png: ByteArray): Boolean =
    suspendCancellableCoroutine { continuation ->
        writeClipboardPng(png.toJsBytes()) { copied -> if (continuation.isActive) continuation.resume(copied) }
    }

// The old copy command stands in where there is no `navigator.clipboard` (a page not served over
// HTTPS) or it refuses. It copies the selection, so the text goes into a field for a moment, and
// the keyboard focus goes back to where it was.
private fun writeClipboardText(
    text: String,
    onDone: (Boolean) -> Unit,
): Unit =
    js(
        """{
            const copyFromField = () => {
                let focused = document.activeElement
                while (focused && focused.shadowRoot && focused.shadowRoot.activeElement) focused = focused.shadowRoot.activeElement
                const field = document.createElement('textarea')
                field.value = text
                field.style.position = 'fixed'
                field.style.opacity = '0'
                document.body.appendChild(field)
                field.select()
                let copied = false
                try { copied = document.execCommand('copy') } catch (e) {}
                field.remove()
                if (focused && focused.focus) focused.focus({ preventScroll: true })
                return copied
            }
            const clipboard = globalThis.navigator.clipboard
            if (clipboard && clipboard.writeText) {
                clipboard.writeText(text).then(() => onDone(true), () => onDone(copyFromField()))
            } else {
                onDone(copyFromField())
            }
        }""",
    )

private fun readClipboardText(onDone: (String?) -> Unit): Unit =
    js(
        """{
            const clipboard = globalThis.navigator.clipboard
            if (clipboard && clipboard.readText) {
                clipboard.readText().then(text => onDone(text || null), () => onDone(null))
            } else {
                onDone(null)
            }
        }""",
    )

// There is no way to ask what is on the clipboard without reading it. A read is silent only once
// the user allowed it for good, so anything else counts as empty.
private fun hasClipboardText(onDone: (Boolean) -> Unit): Unit =
    js(
        """{
            const navigator = globalThis.navigator
            if (navigator.permissions && navigator.clipboard && navigator.clipboard.readText) {
                navigator.permissions.query({ name: 'clipboard-read' })
                    .then(status => status.state === 'granted' ? navigator.clipboard.readText() : '')
                    .then(text => onDone(!!text), () => onDone(false))
            } else {
                onDone(false)
            }
        }""",
    )

private fun writeClipboardPng(
    png: JsBytes,
    onDone: (Boolean) -> Unit,
): Unit =
    js(
        """{
            const item = new ClipboardItem({ 'image/png': new Blob([png], { type: 'image/png' }) })
            globalThis.navigator.clipboard.write([item]).then(() => onDone(true), () => onDone(false))
        }""",
    )
