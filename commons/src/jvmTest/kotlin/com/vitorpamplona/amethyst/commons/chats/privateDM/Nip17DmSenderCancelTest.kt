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
package com.vitorpamplona.amethyst.commons.chats.privateDM

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmMessageTemplate
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip13Pow.miner.PoWMiner
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A send mining its wraps inline (no background queue, as in amy) stops when it is cancelled. */
class Nip17DmSenderCancelTest {
    // One thread of its own, so the test can see when it is inside the miner; a miner that ignored
    // the cancel would spin here, not on a shared pool.
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "nip17-send-test").apply { isDaemon = true } }
    private val sendThread: Thread = executor.submit<Thread> { Thread.currentThread() }.get()
    private val scope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())

    @AfterTest
    fun tearDown() {
        scope.cancel()
        executor.shutdownNow()
    }

    private fun mining() = sendThread.stackTrace.any { it.className.startsWith(PoWMiner::class.qualifiedName!!) }

    @Test
    fun cancellingASendStopsInlineMining() =
        runBlocking {
            val me = KeyPair()
            val delivered = CompletableDeferred<NIP17Factory.Result>()
            val port =
                object : Nip17SendPort {
                    override val signer = NostrSignerInternal(me)

                    // Far past what a test could mine: only a cancel ends this send.
                    override fun wrapPowDifficulty(): Int = 60

                    override suspend fun deliver(result: NIP17Factory.Result) {
                        delivered.complete(result)
                    }
                }
            val template = dmMessageTemplate(message = "never mined", room = listOf(PTag(KeyPair().pubKey.toHexKey())))
            val send = scope.launch { Nip17DmSender(port).sendMessage(template) }
            // Cancel only once the seals are signed and the wrap is mining: a cancel that lands on
            // an earlier suspension would end the send without testing the miner.
            withTimeout(30_000) { while (!mining()) delay(5) }
            send.cancel()
            withTimeout(30_000) { send.join() }
            assertTrue(send.isCancelled)
            assertFalse(delivered.isCompleted, "a cancelled send delivered its wraps")
        }
}
