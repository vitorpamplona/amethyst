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
package com.vitorpamplona.amethyst.cli.commands.cashu

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The double-spend fix: a spend reads the wallet's proofs only once it holds the spend lock, so
 * one that started while another was spending sees the proofs that spend took out, never the
 * snapshot from before.
 */
class LockedSpendTest {
    private val dir = Files.createTempDirectory("cashu-locked-spend").toFile()
    private val lockFile = File(dir, CashuSpendLock.FILE_NAME)
    private val mint = Mutex()

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    private suspend fun <T> spend(
        wallet: MutableList<String>,
        block: suspend (List<String>) -> T,
    ): T =
        CashuSendCommands.lockedSpend(
            lockFile = lockFile,
            mintLock = { inner -> mint.withLock { inner() } },
            readEntries = { synchronized(wallet) { wallet.toList() } },
            block = block,
        )

    @Test
    fun aSpendThatWaitedSeesTheProofsTheFirstOneTook() =
        runBlocking {
            val wallet = mutableListOf("p1", "p2", "p3")
            val firstHolds = CompletableDeferred<Unit>()
            val letFirstGo = CompletableDeferred<Unit>()
            val first =
                async {
                    spend(wallet) { proofs ->
                        firstHolds.complete(Unit)
                        letFirstGo.await()
                        // Spent: gone from the wallet before the lock is let go.
                        synchronized(wallet) { wallet.removeAll(listOf("p1", "p2")) }
                        proofs
                    }
                }
            firstHolds.await()
            // Starts while the first spend holds the lock, with the wallet still full.
            val second = async { spend(wallet) { proofs -> proofs } }
            letFirstGo.complete(Unit)
            assertEquals(listOf("p1", "p2", "p3"), first.await())
            assertEquals(listOf("p3"), second.await(), "the second spend picked proofs the first already spent")
        }
}
