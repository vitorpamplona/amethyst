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

package com.vitorpamplona.amethyst.web

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.merge
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.js

/** A listener as the browser holds it, for [stopListening]. */
private external interface Listening : JsAny

/** Emits each time [target] (an expression's value) fires [event]. */
private fun events(
    target: JsAny?,
    event: String,
): Flow<Unit> =
    callbackFlow {
        val listening = if (target == null) null else listen(target, event) { trySend(Unit) }
        awaitClose { listening?.let(::stopListening) }
    }

private fun listen(
    target: JsAny,
    event: String,
    onEvent: () -> Unit,
): Listening =
    js(
        """(() => {
            const listener = () => onEvent()
            target.addEventListener(event, listener)
            return { target: target, event: event, listener: listener }
        })()""",
    )

private fun stopListening(listening: Listening): Unit = js("{ listening.target.removeEventListener(listening.event, listening.listener); }")

private fun window(): JsAny = js("globalThis")

private fun document(): JsAny = js("globalThis.document")

private fun networkInformation(): JsAny? = js("globalThis.navigator.connection || null")

/** The tab is shown, hidden (another tab, a minimized window) or about to go. */
internal fun visibilityChanges(): Flow<Unit> = events(document(), "visibilitychange")

internal fun isPageVisible(): Boolean = js("globalThis.document.visibilityState === 'visible'")

/** The window got or lost the keyboard. */
internal fun focusChanges(): Flow<Unit> = merge(events(window(), "focus"), events(window(), "blur"))

/** Whether the user is in this tab: shown, and its window the one in front. */
internal fun isPageFocused(): Boolean = js("globalThis.document.visibilityState === 'visible' && globalThis.document.hasFocus()")

/** The user moved in the browser's history, or typed another address for this page. */
internal fun historyMoves(): Flow<Unit> = events(window(), "popstate")

internal fun onlineEvents(): Flow<Unit> = events(window(), "online")

internal fun offlineEvents(): Flow<Unit> = events(window(), "offline")

/** The connection's kind or cost changed, where the browser tells (Chromium). */
internal fun networkInformationChanges(): Flow<Unit> = events(networkInformation(), "change")

internal fun isOnline(): Boolean = js("globalThis.navigator.onLine !== false")

/** The browser says this is mobile data, or the user asked it to save data. */
internal fun isMeteredConnection(): Boolean =
    js(
        """(() => {
            const connection = globalThis.navigator.connection
            return !!connection && (connection.type === 'cellular' || connection.saveData === true)
        })()""",
    )

/** What the connection runs on (`wifi`, `cellular`, …), where the browser says; most computers' don't. */
internal fun connectionType(): String = js("globalThis.navigator.connection && globalThis.navigator.connection.type || ''")

/** Whether the browser tells pages about the connection at all; Safari and Firefox don't. */
internal fun describesConnection(): Boolean = js("!!globalThis.navigator.connection")

/** Share of the page's memory limit in use, or a negative number where the browser does not say (all but Chromium). */
internal fun memoryLimitUsage(): Double =
    js(
        """(() => {
            const memory = globalThis.performance.memory
            return memory && memory.jsHeapSizeLimit > 0 ? memory.usedJSHeapSize / memory.jsHeapSizeLimit : -1
        })()""",
    )

/** Asks the browser not to clear this site's data when the disk runs low. It may say no without asking the user. */
internal fun askForPersistentStorage(): Unit =
    js(
        """{
            const storage = globalThis.navigator.storage
            if (storage && storage.persist) storage.persist().catch(() => {})
        }""",
    )

/** Opens a tab of its own, by the rules of [guardOpenedLinks]. */
internal fun openInNewTab(url: String): Unit = js("{ globalThis.open(url, '_blank'); }")

/**
 * Makes every `window.open` of this page safe for an address a stranger wrote. Compose opens links with
 * a bare one, and gives each dialog and popup that handler again, so a `LocalUriHandler` of ours would
 * not reach them all; this does.
 *
 * - Only links whose scheme [isOpenable] go to the browser: a `javascript:` one would run in this page,
 *   beside the user's keys. The browser's parser says what the scheme is, since it also reads
 *   `java\nscript:` as one. Others, and what is no whole address, only call [onRefused].
 * - The new tab gets no `opener`: with one, its page could send this tab to a copy of Amethyst that
 *   asks for the key, while the user is looking at the other.
 *
 * It answers null, as `noopener` always does.
 */
internal fun guardOpenedLinks(
    isOpenable: (String) -> Boolean,
    onRefused: () -> Unit,
): Unit =
    js(
        """{
            const open = globalThis.open
            globalThis.open = address => {
                let link = null
                try { link = new URL(address) } catch (e) {}
                if (link !== null && isOpenable(link.protocol)) open.call(globalThis, link.href, '_blank', 'noopener,noreferrer')
                else onRefused()
                return null
            }
        }""",
    )

/** Shows [message] on the start page, which stays up until [removeStartPage]. */
internal fun showOnStartPage(message: String): Unit =
    js(
        """{
            const status = document.getElementById('boot-status')
            if (status) status.textContent = message
        }""",
    )

internal fun removeStartPage(): Unit =
    js(
        """{
            const page = document.getElementById('boot')
            if (page) page.remove()
        }""",
    )

internal fun reloadPage(): Unit = js("{ globalThis.location.reload(); }")

/** The browser asks the user before it closes or reloads the page while [unsaved] says so. */
internal fun warnBeforeUnloadWhile(unsaved: () -> Boolean): Unit = js("{ globalThis.addEventListener('beforeunload', event => { if (unsaved()) event.preventDefault() }); }")

/** The page was opened as `/?debug`, for every log line in the browser's console. */
internal fun isDebugPage(): Boolean = js("new URLSearchParams(globalThis.location.search).has('debug')")

/**
 * Keeps a race in Compose's text fields (1.13.0, `DomInputStrategy.setSelectionRange`) from stopping
 * the app: when the browser already emptied the field and Compose still selects its old text, as with
 * a quick select all and delete, the browser throws on a position past the end, the exception ends
 * Compose, and the page stays frozen. The position is cut to what the field holds instead.
 */
internal fun keepSelectionInsideTextFields(): Unit =
    js(
        """{
            const selection = globalThis.Selection.prototype
            const original = selection.setBaseAndExtent
            const inside = (node, offset) =>
                Math.min(offset, node.nodeType === 3 ? node.length : node.childNodes.length)
            selection.setBaseAndExtent = function (anchor, anchorOffset, focus, focusOffset) {
                return original.call(this, anchor, inside(anchor, anchorOffset), focus, inside(focus, focusOffset))
            }
        }""",
    )

/**
 * `service-worker.js`: opens the site without a network, and shows its notifications. Needs https or
 * localhost. It keeps what the page loads from then on, so a first visit loads its files once more
 * through it (the browser still has them).
 */
internal fun registerServiceWorker(): Unit =
    js(
        """{
            const workers = globalThis.navigator.serviceWorker
            if (!workers) return
            if (!workers.controller) workers.addEventListener('controllerchange', () => {
                const files = performance.getEntriesByType('resource').map(file => file.name)
                    .filter(file => file.startsWith(globalThis.location.origin) && !file.endsWith('.wasm'))
                new Set(['./', ...files]).forEach(file => fetch(file).catch(() => {}))
            }, { once: true })
            workers.register('service-worker.js').catch(error => console.warn('No service worker:', error))
        }""",
    )
