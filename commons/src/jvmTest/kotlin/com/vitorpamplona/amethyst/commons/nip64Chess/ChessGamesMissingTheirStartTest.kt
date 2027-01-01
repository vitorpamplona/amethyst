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
package com.vitorpamplona.amethyst.commons.nip64Chess

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip64Chess.dal.chessGamesMissingTheirStart
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.HeldNotes
import com.vitorpamplona.quartz.nip64Chess.jester.JesterEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ChessGamesMissingTheirStartTest {
    private fun hex64() = (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "")

    /** The move lands after the cache was read and before its news were listened to. */
    @Test
    fun aMoveThatArrivesDuringTheFirstReadIsNotMissed() =
        runBlocking {
            val me = hex64()
            val start = hex64()
            val content = """{"version":"0","kind":1,"fen":"rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1","move":"e4","history":["e4"]}"""
            val move = JesterEvent(hex64(), hex64(), TimeUtils.now(), arrayOf(arrayOf("e", start), arrayOf("e", start), arrayOf("p", me)), content, "0".repeat(128))
            assertTrue(move.isMoveEvent())
            val held = LocalCache.getOrCreateNote(move.id)

            val mine =
                mockk<HeldNotes> {
                    every { snapshot() } answers {
                        LocalCache.live.whileConsumingOwn(listOf(move.id)) { LocalCache.justConsume(move, null, true) }
                        emptySet()
                    }
                }
            val found = withTimeoutOrNull(3_000) { chessGamesMissingTheirStart(me, mine).first { start in it } }
            assertNotNull(found)
            assertNotNull(held.event)
            Unit
        }
}
