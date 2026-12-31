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
package com.vitorpamplona.amethyst.commons.frontpage

import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import com.vitorpamplona.amethyst.commons.defaults.Constants
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The press reads Brainstorm's search relay; a local-only run must not plan it (audit R6, the press half). */
class PressRelayLocalOnlyTest {
    private val lab = RelayUrlNormalizer.normalize("ws://relay.interop-lab.test:7777")

    @AfterTest
    fun liftGate() {
        LocalOnlyNetwork.lift()
        PressRelayOverride.relay = null
    }

    @Test
    fun aTestRunsPressRelayIsReadInsteadEvenLocalOnly() {
        LocalOnlyNetwork.restrictTo(listOf(lab))
        PressRelayOverride.relay = lab
        assertEquals(lab, pressRelay())
    }

    @Test
    fun thePressReadsBrainstormWithNoGate() {
        assertEquals(Constants.brainstorm, pressRelay())
    }

    @Test
    fun aLocalOnlyRunRefusesThePressAsUnreachable() {
        LocalOnlyNetwork.restrictTo(listOf(lab))
        val refused = assertFailsWith<WriterException> { pressRelay() }
        assertEquals(WriterFailure.UNREACHABLE, refused.failure)
    }

    @Test
    fun aGateThatAllowsBrainstormStillReadsIt() {
        LocalOnlyNetwork.restrictTo(listOf(lab, Constants.brainstorm))
        assertEquals(Constants.brainstorm, pressRelay())
    }
}
