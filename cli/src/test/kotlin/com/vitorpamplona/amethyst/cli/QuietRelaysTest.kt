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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * What one run remembers about relays that let it wait for nothing. It may only shorten a wait:
 * a relay that said nothing is never reported as having answered, and gets a full wait again.
 */
class QuietRelaysTest {
    private val live = RelayUrlNormalizer.normalize("wss://live.example.com")
    private val silent = RelayUrlNormalizer.normalize("wss://silent.example.com")
    private val dead = RelayUrlNormalizer.normalize("wss://dead.example.com")
    private val all = setOf(live, silent, dead)

    private var now = 0L
    private val quiet = QuietRelays { now }

    private fun result(
        done: Map<NormalizedRelayUrl, String>,
        stalled: Set<NormalizedRelayUrl> = emptySet(),
    ) = FetchAllResult(emptyList(), done, stalled)

    private fun learnOnce() = quiet.learn(result(mapOf(live to "eose", dead to "cannot:refused"), setOf(silent)), 8_000)

    @Test
    fun quietRelaysAreAskedApartAfterAFullWait() {
        assertEquals(all, quiet.split(all, 8_000).full)
        learnOnce()
        val split = quiet.split(all, 8_000)
        assertEquals(setOf(live), split.full)
        assertEquals(setOf(silent), split.silent)
        assertEquals(setOf(dead), split.unreachable)
    }

    @Test
    fun anAnswerClearsARelay() {
        learnOnce()
        quiet.afterShortWait(result(mapOf(silent to "eose", dead to "closed:no")))
        assertEquals(all, quiet.split(all, 8_000).full)
    }

    @Test
    fun aShortWaitNeitherAnswersForARelayNorKeepsItQuietForLonger() {
        learnOnce()
        now = 50_000
        val after = quiet.afterShortWait(result(emptyMap(), setOf(silent, dead)))
        assertFalse(after.anyRelayServed)
        assertEquals(setOf(silent), after.stalled)
        assertEquals(mapOf(dead to "cannot:refused"), after.doneReasons)
        now = QuietRelays.FORGET_MS
        assertEquals(all, quiet.split(all, 8_000).full, "a full wait again, a minute after the last one")
    }

    @Test
    fun aMuchLongerWaitIsGivenInFull() {
        learnOnce()
        assertEquals(setOf(live, silent), quiet.split(all, 30_000).full)
    }

    @Test
    fun theOnlyRelaysOfARequestGetASecondFullWait() {
        learnOnce()
        assertEquals(setOf(silent), quiet.split(setOf(silent), 8_000).full)
        quiet.missed(silent, 8_000)
        assertEquals(setOf(silent), quiet.split(setOf(silent), 8_000).silent)
    }

    @Test
    fun aPublishTeachesTheSame() {
        quiet.learn(
            mapOf(
                live to PublishResult(false, "blocked: no"),
                silent to PublishResult(false, PublishResult.NO_RESPONSE),
                dead to PublishResult(false, PublishResult.CANNOT_CONNECT_PREFIX + "refused"),
            ),
            15_000,
        )
        val split = quiet.split(all, 15_000)
        assertEquals(setOf(live), split.full)
        assertEquals(setOf(silent), split.silent)
        assertEquals(setOf(dead), split.unreachable)
    }
}
