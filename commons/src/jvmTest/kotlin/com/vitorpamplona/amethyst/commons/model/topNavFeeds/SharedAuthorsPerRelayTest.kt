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
package com.vitorpamplona.amethyst.commons.model.topNavFeeds

import com.vitorpamplona.amethyst.commons.model.StubCache
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedAuthorsPerRelayTest {
    private val cache = StubCache()

    private suspend fun collectOnce(author: HexKey) {
        val key = SharedAuthorsPerRelay.Key(cache, false, emptySet(), setOf(author))
        SharedAuthorsPerRelay.flow(key) { MutableStateFlow(emptyMap<NormalizedRelayUrl, Set<HexKey>>()) }.first()
    }

    @Test
    fun droppedEntriesStopTheirSharing() =
        runBlocking {
            // One key per follow-list version, as a session that follows and unfollows makes.
            repeat(20) { collectOnce("author$it") }
            // Past the idle time, so the next collect lets go of every one of them.
            delay(5_600)
            collectOnce("trigger")
            assertEquals(
                SharedAuthorsPerRelay.size(),
                SharedAuthorsPerRelay.sharingCount(),
                "a sharing coroutine outlived its entry",
            )
        }
}
