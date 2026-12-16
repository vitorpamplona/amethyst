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
package com.vitorpamplona.amethyst.commons.napplet

import com.vitorpamplona.amethyst.commons.napplet.protocol.NappletProtocolJson
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class NappletIdentityWatchTest {
    private val account = "bb".repeat(32)

    private fun TestScope.watching(key: MutableStateFlow<String>): MutableList<String> {
        val pushes = mutableListOf<String>()
        NappletIdentityWatch(this) { key }.start("token", account) { pushes += it }
        return pushes
    }

    @Test
    fun anAccountGoneBeforeTheWatchRunsIsStillAnnounced() {
        // The watch collects on another thread; here it has not run yet when the account leaves,
        // so the first value it sees is already "". The applet only knows `account`, so that is news.
        val scope = TestScope(StandardTestDispatcher())
        val key = MutableStateFlow(account)
        val pushes = scope.watching(key)
        key.value = ""
        scope.advanceUntilIdle()
        assertEquals(listOf(NappletProtocolJson.encodeIdentityChanged("")), pushes)
        scope.cancel()
    }

    @Test
    fun theKeyTheAppletAlreadyHasIsNotAnnounced() {
        val scope = TestScope(StandardTestDispatcher())
        val key = MutableStateFlow(account)
        val pushes = scope.watching(key)
        scope.advanceUntilIdle()
        assertEquals(emptyList(), pushes)

        key.value = ""
        scope.advanceUntilIdle()
        key.value = account
        scope.advanceUntilIdle()
        assertEquals(listOf("", account).map(NappletProtocolJson::encodeIdentityChanged), pushes)
        scope.cancel()
    }
}
