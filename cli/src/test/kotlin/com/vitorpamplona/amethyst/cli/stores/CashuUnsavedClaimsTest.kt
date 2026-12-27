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
package com.vitorpamplona.amethyst.cli.stores

import com.vitorpamplona.amethyst.cli.commands.cashu.CashuNutzaps
import com.vitorpamplona.amethyst.commons.cashu.ops.NutzapRedemption
import com.vitorpamplona.amethyst.commons.cashu.ops.SwappedNotSaved
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpException
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.ConnectException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** What `rotate-key` and `destroy` refuse over: a claim is dropped only when its proofs can't be owed. */
class CashuUnsavedClaimsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val mint = "https://mint.example"

    private fun file() = File(tmp.root, "cashu-unsaved.json")

    private fun nutzap(n: Int) =
        NutzapEvent(
            id = "$n".repeat(64),
            pubKey = "a".repeat(64),
            createdAt = 1,
            tags = arrayOf(arrayOf("u", mint), arrayOf("proof", """{"id":"00","amount":4,"secret":"s$n","C":"02"}""")),
            content = "",
            sig = "b".repeat(128),
        )

    private fun claims(vararg zaps: NutzapEvent) = zaps.associate { it.id to CashuUnsavedClaims.Claim(mint, 4, "nutzap") }

    private fun result(
        unredeemable: Map<NutzapEvent, String> = emptyMap(),
        notSaved: List<SwappedNotSaved> = emptyList(),
        failed: Map<NutzapEvent, Exception> = emptyMap(),
    ) = NutzapRedemption(emptyList(), unredeemable, emptyList(), notSaved, failed)

    /** One run of the sweep: noted, swapped with [outcome], settled. A new instance, as each amy run has. */
    private fun sweep(
        zap: NutzapEvent,
        outcome: NutzapRedemption,
    ) = CashuUnsavedClaims(file()).let { CashuNutzaps.settle(it, it.begin(claims(zap)), outcome) }

    @Test
    fun aClaimNotSavedStaysWhenTheMintLaterCallsItSpentUntilARestore() {
        val zap = nutzap(1)
        sweep(zap, result(notSaved = listOf(SwappedNotSaved(listOf(zap), mint, 4, IOException("signer")))))
        assertEquals(claims(zap), CashuUnsavedClaims(file()).all())

        repeat(2) { sweep(zap, result(unredeemable = mapOf(zap to "Already spent at the mint"))) }
        assertEquals(claims(zap), CashuUnsavedClaims(file()).all())

        CashuUnsavedClaims(file()).restored("https://other.example")
        assertEquals(claims(zap), CashuUnsavedClaims(file()).all())
        CashuUnsavedClaims(file()).restored("$mint/")
        assertTrue(CashuUnsavedClaims(file()).all().isEmpty())
    }

    @Test
    fun aLostAnswerStaysAndARefusalDoesNot() {
        val lost = nutzap(1)
        val refused = nutzap(2)
        val spentElsewhere = nutzap(3)
        sweep(lost, result(failed = mapOf(lost to IOException("unexpected end of stream"))))
        sweep(refused, result(failed = mapOf(refused to MintHttpException(429, null, null, "slow down"))))
        sweep(spentElsewhere, result(unredeemable = mapOf(spentElsewhere to "Already spent at the mint")))
        assertEquals(claims(lost), CashuUnsavedClaims(file()).all())
    }

    @Test
    fun aRunKilledMidClaimLeavesItNoted() {
        CashuUnsavedClaims(file()).begin(claims(nutzap(1)))
        assertEquals(claims(nutzap(1)), CashuUnsavedClaims(file()).all())
    }

    @Test
    fun trackKeepsOnlyWhatMayHaveBeenMade() =
        runBlocking {
            val store = CashuUnsavedClaims(file())
            val claim = CashuUnsavedClaims.Claim(mint, 4, "token")

            suspend fun fails(e: Exception) {
                assertFailsWith<Exception> { store.track("t", claim) { throw e } }
            }

            fails(ConnectException("refused"))
            fails(MintHttpException(400, "spent", 11001, "spent"))
            assertTrue(store.all().isEmpty())
            fails(IOException("no answer"))
            // The same token again: "spent" now means the first try went through.
            fails(MintHttpException(400, "spent", 11001, "spent"))
            assertEquals(mapOf("t" to claim), store.all())
            store.track("t", claim) { }
            assertTrue(store.all().isEmpty())
        }

    @Test
    fun anUnreadableFileIsNotAnEmptyOne() {
        file().writeText("{")
        assertFailsWith<IllegalStateException> { CashuUnsavedClaims(file()).all() }
    }
}
