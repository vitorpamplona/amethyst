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

import com.vitorpamplona.amethyst.cli.commands.NwcBackupCommands
import com.vitorpamplona.amethyst.cli.commands.PayOutcome
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcBackupState
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The exit code is what a script decides a retry from: 124 must win over 1, and never be 0. */
class PayOutcomeTest {
    private val paid = PayOutcome.paid("nwc", "aa", 1_500)
    private val failed = PayOutcome.failed("no route")
    private val unknown = PayOutcome.unknown("no answer")

    @Test
    fun feesAreReportedExactly() {
        assertEquals(1L, paid["fees_paid_sats"])
        assertEquals(1_500L, paid["fees_paid_msat"])
    }

    @Test
    fun theExitCodeTellsFailedFromUnknown() {
        assertEquals(0, PayOutcome.exit(listOf(paid, paid)))
        assertEquals(1, PayOutcome.exit(listOf(paid, failed)))
        assertEquals(124, PayOutcome.exit(listOf(paid, unknown)))
        assertEquals(124, PayOutcome.exit(listOf(failed, unknown)), "a retry of the whole command could pay twice")
        assertEquals(1, PayOutcome.exit(listOf(mapOf("invoice_error" to "404"))))
    }

    @Test
    fun aShareThatThrowsDoesNotHideTheOthers() =
        runBlocking {
            val beforePaying = PayOutcome.share(paying = true) { error("the bunker did not sign") }.orEmpty()
            assertEquals("the bunker did not sign", beforePaying["pay_error"])
            assertEquals(1, PayOutcome.exit(listOf(paid, beforePaying)))

            val whilePaying = PayOutcome.share(paying = true) { PayOutcome.orUnknown { error("socket closed") } }.orEmpty()
            assertTrue(PayOutcome.isUnknown(whilePaying))
            assertEquals(124, PayOutcome.exit(listOf(paid, whilePaying)))

            assertEquals("no key", PayOutcome.share(paying = false) { error("no key") }?.get("invoice_error"))
        }

    @Test
    fun aRelayNutzapsAreSentToMustAnswerBeforeTheKeyGoes() {
        val (a, b, c) = listOf("a", "b", "c").map { RelayUrlNormalizer.normalizeOrNull("wss://$it.example.com")!! }
        val synced = CashuContext.Synced(0, setOf(a, b, c), setOf(b))
        assertEquals(setOf(b), synced.missing(listOf(a, b)))
        assertEquals(emptySet(), synced.missing(listOf(a)))
        assertEquals(emptySet(), synced.missing(emptyList()))
        assertEquals(setOf(a, b), CashuContext.Synced(0, setOf(a, b), setOf(a, b)).missing(emptyList()))
    }

    @Test
    fun aBackupIsComparedByConnectionNotByName() {
        fun wallet(name: String) =
            NwcWalletEntryNorm(
                name,
                name,
                Nip47WalletConnect.Nip47URINorm(KeyPair().pubKey.toHexKey(), RelayUrlNormalizer.normalizeOrNull("wss://nwc.example.com")!!, KeyPair().privKey!!.toHexKey()),
            )
        val (kept, lost) = wallet("a") to wallet("b")
        val backup = listOf(kept.copy(name = "renamed"), lost).map { NwcBackupState.RestorableWallet(it.denormalize()!!, "amethyst-nwc-backup", 1L) }
        assertEquals(listOf("b"), NwcBackupCommands.missingHere(backup, listOf(kept)).map { it.wallet.name })
    }
}
