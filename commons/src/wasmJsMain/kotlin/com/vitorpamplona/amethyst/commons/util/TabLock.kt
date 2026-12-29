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

package com.vitorpamplona.amethyst.commons.util

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** What [TabLock.claim] found. */
enum class TabOwnership {
    /** This tab holds the lock, and keeps it until it closes or reloads. */
    OWNER,

    /** Another tab or window of this site holds it. Two tabs writing the same account corrupt it: don't run a second. */
    OTHER_TAB,

    /** This browser has no Web Locks, so nobody knows: another tab may or may not be running. */
    UNKNOWN,
}

/**
 * Whether this is the one tab of the app that may write its data, by a Web Lock, which the browser
 * takes back when the tab closes, reloads or crashes.
 */
object TabLock {
    private const val NAME = "amethyst-storage-owner"

    private val mutex = Mutex()

    /** The last answer of [claim]; null before the first. */
    var ownership: TabOwnership? = null
        private set

    /**
     * Takes the lock if no other tab has it, waiting up to [patience] for a tab that is closing: the
     * page a reload replaces may still hold it for a moment. After [TabOwnership.OTHER_TAB] it can be
     * called again, once the user closed the other tab.
     */
    suspend fun claim(patience: Duration = 1.seconds): TabOwnership =
        mutex.withLock {
            // The lock is this tab's already, and asking again would find it taken.
            if (ownership == TabOwnership.OWNER) return TabOwnership.OWNER
            val answer =
                when {
                    !hasWebLocks() -> TabOwnership.UNKNOWN
                    requestLock(NAME, patience.inWholeMilliseconds.toInt()).await() != null -> TabOwnership.OWNER
                    else -> TabOwnership.OTHER_TAB
                }
            ownership = answer
            answer
        }
}

private fun hasWebLocks(): Boolean = js("{ try { return !!globalThis.navigator.locks; } catch (e) { return false; } }")

// The lock is held for as long as the callback's promise is pending: here, for as long as the page lives.
private fun requestLock(
    name: String,
    patienceMillis: Int,
): JsPromise<JsAny?> =
    js(
        """new Promise((resolve, reject) => {
            const waiting = new AbortController()
            const timer = setTimeout(() => waiting.abort(), patienceMillis)
            globalThis.navigator.locks.request(name, { signal: waiting.signal }, lock => {
                clearTimeout(timer)
                resolve(lock)
                return new Promise(() => {})
            }).catch(error => waiting.signal.aborted ? resolve(null) : reject(error))
        })""",
    )
