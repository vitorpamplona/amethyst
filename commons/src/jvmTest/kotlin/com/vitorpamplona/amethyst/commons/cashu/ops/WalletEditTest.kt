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
package com.vitorpamplona.amethyst.commons.cashu.ops

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nip60Cashu.wallet.CashuWalletEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** An edit of the wallet holds the only copy of its key: it must win over the version it replaces, and be stored before it is advertised. */
class WalletEditTest {
    private val me = NostrSignerInternal(KeyPair())
    private val mints = listOf("https://mint.example.com")
    private val oldKey = KeyPair().privKey!!.toHexKey()
    private val newKey = KeyPair().privKey!!.toHexKey()

    /** Another device's clock, five minutes ahead of ours. */
    private val ahead = TimeUtils.now() + 300

    private val sent = mutableListOf<Event>()

    private fun ops(refused: (Event) -> Boolean = { false }) =
        CashuWalletOps(
            signer = me,
            publish = { sent += it },
            // No edit talks to a mint.
            mintTransport = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MintHttpTransport::class.java)) { _, method, _ -> error("asked a mint: ${method.name}") } as MintHttpTransport,
            publishConfirmed = { event -> !refused(event).also { if (!it) sent += event } },
        )

    private suspend fun wallet(): CashuWalletEvent = me.sign(CashuWalletEvent.build(mints, oldKey, me, createdAt = ahead))

    private suspend fun info(): NutzapInfoEvent = me.sign(NutzapInfoEvent.buildEmpty(ahead))

    @Test
    fun aNewVersionIsDatedAfterTheOneItReplaces() =
        runTest {
            val created = ops().publishWalletEvents(mints, newKey, emptyList(), wallet(), info())
            assertEquals(ahead + 1, created.walletEvent.createdAt)
            assertEquals(ahead + 1, created.nutzapInfo.createdAt)
            assertEquals(newKey, created.walletEvent.privkey(me))
        }

    @Test
    fun aDeletionCoversAVersionDatedAhead() =
        runTest {
            ops().deleteWallet(wallet(), info())
            assertEquals(listOf(NutzapInfoEvent.KIND, DeletionRequestEvent.KIND, DeletionRequestEvent.KIND), sent.map { it.kind })
            assertEquals(ahead + 1, sent[0].createdAt)
            assertEquals(ahead + 1, sent[1].createdAt)
            assertEquals(ahead, sent[2].createdAt)
        }

    @Test
    fun aKeyNoRelayStoredIsNotAdvertised() =
        runTest {
            val e = assertFailsWith<WalletNotPublishedException> { ops { it is CashuWalletEvent }.publishWalletEvents(mints, newKey, emptyList(), wallet(), info()) }
            assertTrue(e.event is CashuWalletEvent)
            assertTrue(sent.isEmpty())
        }
}
