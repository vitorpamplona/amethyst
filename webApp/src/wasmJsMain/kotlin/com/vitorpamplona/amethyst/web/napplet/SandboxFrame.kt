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

package com.vitorpamplona.amethyst.web.napplet

import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

/**
 * The sandboxed frame one app runs in (`resources/sandbox.html`), and everything said between it and
 * this page. The frame has an opaque origin, so its messages carry the origin "null", as any other
 * sandboxed page's would: they are told apart by the window that sent them. The shell is the frame's
 * own window; the app is the one frame inside it.
 */
internal external interface SandboxFrame : JsAny {
    /** Writes [html], the shell, into the frame, once it said it is ready. */
    fun open(html: String)

    /** Hands the shell's page a batch of the broker's answers: a JSON array of strings. */
    fun deliver(batch: String)

    /** Answers the app's request [id] for one of its files; [bytes] is a `Uint8Array`'s buffer, given away. */
    fun answerFile(
        id: Int,
        status: Int,
        type: String,
        bytes: JsAny?,
    )

    /** One step back in the app's own history. */
    fun back()

    /**
     * Puts the frame at these CSS pixels of the page, showing only the part inside the clip, less
     * [holes]: an SVG path of the rectangles the app draws over it, in the frame's own pixels.
     */
    fun place(
        left: Double,
        top: Double,
        width: Double,
        height: Double,
        clipLeft: Double,
        clipTop: Double,
        clipRight: Double,
        clipBottom: Double,
        zoom: Double,
        holes: String,
    )

    /** Over the canvas, where it takes the pointer and the keyboard, or under it, where it only shows. */
    fun raise(up: Boolean)

    fun hide()

    fun remove()
}

/**
 * Makes the frame, hidden. [allow] is the frame's permissions policy: every feature it doesn't name is
 * refused to the app.
 *
 * Under the canvas the frame shows through a hole the app draws, as a video does; the canvas is the
 * page's only layer, so nothing else covers it.
 */
internal fun openSandboxFrame(
    title: String,
    allow: String,
    onReady: () -> Unit,
    onBridge: (String) -> Unit,
    onFile: (id: Int, path: String, isPage: Boolean) -> Unit,
    onStore: (changes: String) -> Unit,
    onDepth: (Int) -> Unit,
    onLink: (String) -> Unit,
    onWheel: (dx: Double, dy: Double, mode: Int, x: Double, y: Double) -> Unit,
): SandboxFrame =
    js(
        """(() => {
            document.body.style.isolation = 'isolate'
            const holder = document.createElement('div')
            holder.style.cssText = 'position:fixed;left:0;top:0;overflow:hidden;visibility:hidden;pointer-events:none;z-index:-1'
            const frame = document.createElement('iframe')
            // Never allow-same-origin: this page's origin holds the keys.
            frame.setAttribute('sandbox', 'allow-scripts allow-forms')
            frame.setAttribute('allow', allow)
            frame.setAttribute('referrerpolicy', 'no-referrer')
            frame.title = title
            frame.style.cssText = 'border:0;position:absolute;left:0;top:0;transform-origin:0 0;background:#fff'
            frame.src = 'sandbox.html'
            const wide = value => typeof value === 'number' && isFinite(value) ? value : 0
            const fromShell = data => {
                if (data.amy === 'ready') onReady()
                else if (data.amy === 'bridge' && typeof data.data === 'string') onBridge(data.data)
            }
            // The last click or key press on this page that wasn't on the frame's own place.
            let elsewhere = -Infinity
            const onGesture = event => {
                if (!event.isTrusted) return
                const place = holder.getBoundingClientRect()
                const inside = event.type === 'pointerdown' && event.clientX >= place.left && event.clientX < place.right && event.clientY >= place.top && event.clientY < place.bottom
                if (!inside) elsewhere = performance.now()
            }
            // An app may lead away right after a click or a key press of the user's in it. This page's own
            // state is also active after one anywhere else, so the frame's counts, and where the browser
            // doesn't tell it, there must have been none elsewhere for as long as one lasts.
            const isUsed = activation => activation
                ? activation.isActive
                : (!navigator.userActivation || navigator.userActivation.isActive) && performance.now() - elsewhere > 5000
            const fromApp = (data, activation) => {
                switch (data.amyFrame) {
                    case 'file':
                        if (Number.isInteger(data.id) && Math.abs(data.id) < 2147483648 && typeof data.path === 'string') onFile(data.id, data.path, data.page === true)
                        break
                    case 'store':
                        if (data.changes && typeof data.changes === 'object') onStore(JSON.stringify(data.changes))
                        break
                    case 'depth':
                        onDepth(Number.isInteger(data.depth) ? Math.max(0, Math.min(data.depth, 100000)) : 0)
                        break
                    case 'link':
                        if (typeof data.url === 'string' && data.url.length < 8192 && isUsed(activation)) onLink(data.url)
                        break
                    case 'wheel':
                        onWheel(wide(data.dx), wide(data.dy), data.mode === 1 ? 1 : data.mode === 2 ? 2 : 0, wide(data.x), wide(data.y))
                        break
                }
            }
            const onMessage = event => {
                const shell = frame.contentWindow
                const data = event.data
                if (!shell || event.origin !== 'null' || !data || typeof data !== 'object') return
                if (event.source === shell) fromShell(data)
                else if (event.source && shell.length > 0 && event.source === shell[0]) fromApp(data, event.userActivation)
            }
            window.addEventListener('message', onMessage)
            for (const name of ['pointerdown', 'keydown']) window.addEventListener(name, onGesture, true)
            holder.appendChild(frame)
            document.body.appendChild(holder)
            const say = (target, message, transfer) => { if (target) target.postMessage(message, '*', transfer || []) }
            const app = () => frame.contentWindow && frame.contentWindow.length > 0 ? frame.contentWindow[0] : null
            return {
                open: html => say(frame.contentWindow, { amy: 'open', html: html }),
                deliver: batch => say(frame.contentWindow, { amy: 'page', batch: JSON.parse(batch) }),
                answerFile: (id, status, type, bytes) => {
                    const buffer = bytes ? bytes.buffer : new ArrayBuffer(0)
                    say(app(), { amyTop: 'file', id: id, status: status, type: type, bytes: buffer }, [buffer])
                },
                back: () => say(app(), { amyTop: 'back' }),
                place: (left, top, width, height, clipLeft, clipTop, clipRight, clipBottom, zoom, holes) => {
                    holder.style.transform = 'translate(' + left + 'px,' + top + 'px)'
                    holder.style.width = width + 'px'
                    holder.style.height = height + 'px'
                    // The rounding: Chromium skips what an opaque box hides, and with it the rest of the canvas.
                    // A hole cut out of the clip, evenodd, shows the canvas there and gives it the pointer. The
                    // outline keeps the inset's 1px rounding.
                    const l = clipLeft, t = clipTop, r = width - clipRight, b = height - clipBottom
                    const arc = (x, y) => 'A1 1 0 0 1 ' + x + ' ' + y
                    holder.style.clipPath = holes
                        ? "path(evenodd, 'M" + (l + 1) + ' ' + t + 'H' + (r - 1) + arc(r, t + 1) + 'V' + (b - 1) + arc(r - 1, b) +
                            'H' + (l + 1) + arc(l, b - 1) + 'V' + (t + 1) + arc(l + 1, t) + 'Z' + holes + "')"
                        : 'inset(' + clipTop + 'px ' + clipRight + 'px ' + clipBottom + 'px ' + clipLeft + 'px round 1px)'
                    holder.style.visibility = 'visible'
                    frame.style.width = (width / zoom) + 'px'
                    frame.style.height = (height / zoom) + 'px'
                    frame.style.transform = zoom === 1 ? '' : 'scale(' + zoom + ')'
                },
                raise: up => {
                    holder.style.pointerEvents = up ? 'auto' : 'none'
                    holder.style.zIndex = up ? '1' : '-1'
                },
                hide: () => { holder.style.visibility = 'hidden' },
                remove: () => {
                    window.removeEventListener('message', onMessage)
                    for (const name of ['pointerdown', 'keydown']) window.removeEventListener(name, onGesture, true)
                    holder.remove()
                }
            }
        })()""",
    )
