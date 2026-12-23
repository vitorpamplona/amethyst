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

import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The blocked relay list (kind 10006) decrypts on IO after the account loads. Every dial and
 * publish asks [Context.blockedRelays], so the loaded account must already show the list, or the
 * first verb of a run could dial a relay the user blocked.
 */
class BlockedRelaysReadyTest {
    private fun run(vararg argv: String) {
        val r = amy("--json", "--secret-backend", "plaintext", "--account", "T", *argv)
        assertEquals(0, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
    }

    @Test
    fun theLoadedAccountKnowsTheBlockedRelays() {
        withSharedAmyHome { home ->
            run("init")
            run("relay", "blocked", "add", "ws://127.0.0.9:7/")
            val blocked = RelayUrlNormalizer.normalizeOrNull("ws://127.0.0.9:7/")!!

            val previous = System.getProperty("amy.home")
            System.setProperty("amy.home", home.absolutePath)
            try {
                Context.open(DataDir.resolve("T", SecretStore.from("plaintext", null))).use { ctx ->
                    runBlocking {
                        val account = ctx.account()
                        assertTrue(blocked in account.blockedRelayList.flow.value, "the account state is behind: ${account.blockedRelayList.flow.value}")
                        assertTrue(blocked in ctx.blockedRelays())
                        assertTrue(ctx.dialable(listOf(blocked)).isEmpty())
                    }
                }
            } finally {
                if (previous == null) System.clearProperty("amy.home") else System.setProperty("amy.home", previous)
            }
        }
    }
}
