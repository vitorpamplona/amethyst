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
import com.vitorpamplona.quartz.nip51Lists.relayLists.BlockedRelayListEvent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The blocked relay list (kind 10006) decrypts on IO after the account loads. Every dial and
 * publish asks [Context.blockedRelays], which also reads the stored list itself, so a relay the
 * user blocked is never dialed, even before the account state shows the list.
 */
class BlockedRelaysReadyTest {
    private fun run(vararg argv: String) {
        val r = amy("--json", "--secret-backend", "plaintext", "--account", "T", *argv)
        assertEquals(0, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
    }

    /** The account [run] made under [home], opened directly: no `amy.home` property to set. */
    private fun dataDir(home: File): DataDir {
        val root = File(home, ".amy")
        return DataDir(File(root, "T").absoluteFile, DataDir.sharedEventsDir(root), "T", SecretStore.from("plaintext", null))
    }

    private val blocked = RelayUrlNormalizer.normalizeOrNull("ws://127.0.0.9:7/")!!
    private val later = RelayUrlNormalizer.normalizeOrNull("ws://127.0.0.9:8/")!!

    @Test
    fun theLoadedAccountKnowsTheBlockedRelays() {
        withSharedAmyHome { home ->
            run("init")
            run("relay", "blocked", "add", "ws://127.0.0.9:7/")

            Context.open(dataDir(home)).use { ctx ->
                runBlocking {
                    val account = ctx.account()
                    // Never dialed, whether or not the account state has decrypted the list yet.
                    assertTrue(blocked in ctx.blockedRelays())
                    assertTrue(ctx.dialable(listOf(blocked)).isEmpty())
                    // The state catches up (it decrypts on IO; a loaded machine can take a while).
                    val shown = withTimeoutOrNull(STATE_TIMEOUT_MS) { account.blockedRelayList.flow.first { blocked in it } }
                    assertNotNull(shown, "the account state never showed the list: ${account.blockedRelayList.flow.value}")
                }
            }
        }
    }

    @Test
    fun aNewerListStoredDuringTheRunIsReadBeforeTheNextDial() {
        withSharedAmyHome { home ->
            run("init")
            run("relay", "blocked", "add", "ws://127.0.0.9:7/")

            Context.open(dataDir(home)).use { ctx ->
                runBlocking {
                    assertEquals(setOf(blocked), ctx.blockedRelays())
                    val newer = BlockedRelayListEvent.create(listOf(blocked, later), ctx.signer, createdAt = System.currentTimeMillis() / 1000 + 10)
                    // Kept in memory: an insert that skips verifyAndStore (no run path does) is not seen.
                    ctx.store.insert(newer)
                    assertFalse(later in ctx.blockedRelays(), "read the store again on every call")
                    // A list the run stores the way every path does is read before the next dial.
                    val newest = BlockedRelayListEvent.create(listOf(blocked, later), ctx.signer, createdAt = System.currentTimeMillis() / 1000 + 20)
                    assertTrue(ctx.verifyAndStore(newest))
                    assertTrue(later in ctx.blockedRelays())
                    assertTrue(ctx.dialable(listOf(later)).isEmpty())
                }
            }
        }
    }

    private companion object {
        const val STATE_TIMEOUT_MS = 30_000L
    }
}
