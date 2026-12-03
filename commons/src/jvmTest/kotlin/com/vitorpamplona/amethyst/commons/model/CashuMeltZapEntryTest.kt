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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcRequestEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcResponseEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Notes are cached for every account of the app at once, so a melt registered on a note by
 * one account must count as that account's zap only. [Note.isZappedBy] reads the same
 * entries through the same [paidBy] filter.
 */
class CashuMeltZapEntryTest {
    private val noCtx = UserContext { Note("addr") }

    private val signerState =
        object : INwcSignerState {
            override suspend fun decryptResponse(event: NwcResponseEvent): Response? = null

            override suspend fun decryptRequest(event: NwcRequestEvent): Request? = null

            override fun isNIP47Author(pubKey: String?): Boolean = false
        }

    private fun user(initial: Char) = User(initial.toString().repeat(64), noCtx)

    @Test
    fun `a melted zap counts for the account that paid it and for no other`() =
        runBlocking {
            val alice = user('a')
            val bob = user('b')
            val note = Note("0".repeat(64))
            note.addCashuMeltZap(CashuMeltZapEntry("lnbc21alice", "preimage", 21, 100, alice.pubkeyHex))
            note.addCashuMeltZap(CashuMeltZapEntry("lnbc50bob", "preimage", 50, 101, bob.pubkeyHex))

            assertEquals(21, note.zappedAmountWithNWCPayments(signerState, alice).toInt())
            assertEquals(50, note.zappedAmountWithNWCPayments(signerState, bob).toInt())
            assertEquals(0, note.zappedAmountWithNWCPayments(signerState, user('c')).toInt())
        }
}
