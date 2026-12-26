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
package com.vitorpamplona.amethyst.commons.model.marmot

import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountMarmotActions
import com.vitorpamplona.amethyst.commons.model.mediaServers.DEFAULT_MEDIA_SERVERS
import com.vitorpamplona.amethyst.commons.model.nipB7Blossom.BlossomServerListState
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The servers a new Marmot group's encrypted-media policy names. Other members upload the group's
 * media to them, so a local-only test run must not name the public defaults.
 */
class MarmotMediaPolicyServersTest {
    @After
    fun liftGate() = LocalOnlyNetwork.lift()

    private fun actions(own: List<String>): AccountMarmotActions {
        val servers =
            mockk<BlossomServerListState>().also {
                every { it.flow } returns MutableStateFlow(own)
                every { it.hostNameFlow } returns MutableStateFlow(DEFAULT_MEDIA_SERVERS)
            }
        val account = mockk<Account>().also { every { it.blossomServers } returns servers }
        return AccountMarmotActions(account)
    }

    @Test
    fun anAccountWithoutAListNamesTheDefaults() {
        val names = actions(emptyList()).marmotMediaPolicyServers()
        assertTrue(names.isNotEmpty())
        assertTrue(names.any { "blossom.primal.net" in it })
    }

    @Test
    fun aLocalOnlyRunDropsTheUnreachableDefaults() {
        LocalOnlyNetwork.restrictTo(listOfNotNull(RelayUrlNormalizer.normalizeOrNull("ws://relay.interop-lab.test:7777")))
        assertEquals(emptyList<String>(), actions(emptyList()).marmotMediaPolicyServers())
    }

    @Test
    fun aLocalOnlyRunKeepsALoopbackServer() {
        LocalOnlyNetwork.restrictTo(listOfNotNull(RelayUrlNormalizer.normalizeOrNull("ws://relay.interop-lab.test:7777")))
        val names = actions(listOf("http://127.0.0.1:3000", "https://blossom.primal.net")).marmotMediaPolicyServers()
        assertEquals(1, names.size)
        assertTrue("127.0.0.1" in names.single())
    }
}
