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
package com.vitorpamplona.amethyst.commons.model.nip47WalletConnect

import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** A backup holds spending secrets: encrypted to the owner, read back whole, and gone once deleted. */
class NwcBackupActionsTest {
    private val me = NostrSignerInternal(KeyPair())
    private val secret = KeyPair().privKey!!.toHexKey()
    private val wallet =
        NwcWalletEntryNorm(
            "w1",
            "Main",
            Nip47WalletConnect.Nip47URINorm(KeyPair().pubKey.toHexKey(), RelayUrlNormalizer.normalizeOrNull("wss://nwc.example.com")!!, secret),
        )

    @Test
    fun aBackupIsReadBackAndDoesNotLeakTheSecret() =
        runTest {
            val event = NwcBackupActions.backup(me, NwcBackupFormat.encode(listOf(wallet), wallet.id))
            assertFalse(secret in event.toJson())
            val found = NwcBackupActions.open(listOf(event), me)!!
            assertEquals(
                secret,
                found.wallets
                    .single()
                    .wallet.uri.secret,
            )
            assertEquals(wallet.id, found.defaultId)
            assertNull(NwcBackupActions.open(listOf(event), NostrSignerInternal(KeyPair())), "another account reads nothing")
        }

    @Test
    fun aTombstoneIsNoBackup() =
        runTest {
            val gone = NwcBackupActions.tombstone(me)
            assertEquals(NwcBackupFormat.D_TAG, NwcBackupFormat.dTagOf(gone.tags))
            assertNull(NwcBackupActions.open(listOf(gone), me))
        }
}
