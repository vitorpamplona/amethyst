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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Asks everything [wanted] says at once, and after each answer whatever it made [wanted] add: a relay
 * list names relays, a recommendation names an app. One that never answers holds back no other, and
 * at [timeoutMs] the rest is given up. [ask] keeps what it gets, so nothing that arrived is lost.
 */
internal suspend fun <T> askAndFollow(
    timeoutMs: Long,
    wanted: () -> Set<T>,
    ask: suspend (T) -> Unit,
) {
    val lock = Mutex()
    val asked = HashSet<T>()

    suspend fun CoroutineScope.askTheNew() {
        val new = lock.withLock { wanted().filter { asked.add(it) } }
        new.forEach {
            launch {
                ask(it)
                askTheNew()
            }
        }
    }
    withTimeoutOrNull(timeoutMs) { coroutineScope { askTheNew() } }
}
