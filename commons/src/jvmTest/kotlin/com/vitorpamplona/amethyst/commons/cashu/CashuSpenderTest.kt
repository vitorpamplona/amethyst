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
package com.vitorpamplona.amethyst.commons.cashu

import com.vitorpamplona.amethyst.commons.cashu.ops.TokenEntry
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip60Cashu.token.CashuProof
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenEvent
import com.vitorpamplona.quartz.nip60Cashu.token.TokenContent
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.tags.NutzapMintTag
import com.vitorpamplona.quartz.utils.Secp256k1InstanceKotlin
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The mint choices the app's wallet and `amy cashu send` share. */
class CashuSpenderTest {
    private val me = NostrSignerInternal(KeyPair())
    private val them = NostrSignerInternal(KeyPair())
    private val mintA = "https://mint-a.example.com"
    private val mintB = "https://mint-b.example.com"
    private val mintC = "https://mint-c.example.com"

    private fun entry(
        mintUrl: String,
        amount: Long,
    ): TokenEntry =
        runBlocking {
            val proof =
                CashuProof(
                    id = "009a1f293253e41e",
                    amount = amount,
                    secret = RandomInstance.bytes(32).toHexKey(),
                    c = Secp256k1InstanceKotlin.compressedPubKeyFor(RandomInstance.bytes(32)).toHexKey(),
                )
            val content = TokenContent(mint = mintUrl, proofs = listOf(proof))
            TokenEntry(me.sign(CashuTokenEvent.build(content, me)), content)
        }

    private fun info(vararg mints: String): NutzapInfoEvent = runBlocking { them.sign(NutzapInfoEvent.build(mints.map { NutzapMintTag(it, listOf("sat")) }, emptyList(), "02" + them.pubKey)) }

    @Test
    fun nutzapsFundFromTheSharedMintWithTheMostBalance() {
        val entries = listOf(entry(mintA, 8), entry(mintB, 32), entry(mintC, 64))
        val funding = CashuSpender.nutzapFunding(setOf(mintA, mintB, mintC), entries, info(mintA, mintB))!!
        assertEquals(mintB, funding.target.mintUrl, "the first shared mint holds less")
        assertEquals(32L, funding.bestSingleMintSats)
        assertEquals(104L, funding.totalWalletSats)
        assertEquals("02" + them.pubKey, funding.target.recipientP2pkPubkeyHex)
    }

    @Test
    fun mintsAreComparedByTheirExactUrl() {
        val entries = listOf(entry(mintA, 8))
        assertNull(CashuSpender.nutzapFunding(setOf(mintA), entries, info("$mintA/")), "a trailing slash is another mint to NIP-61")
    }

    @Test
    fun aPreferredMintWinsOnlyWhenShared() {
        val entries = listOf(entry(mintA, 8), entry(mintB, 32))
        assertEquals(mintA, CashuSpender.nutzapFunding(setOf(mintA, mintB), entries, info(mintA, mintB), preferredMint = mintA)!!.target.mintUrl)
        assertEquals(mintB, CashuSpender.nutzapFunding(setOf(mintA, mintB, mintC), entries, info(mintA, mintB), preferredMint = mintC)!!.target.mintUrl)
    }

    @Test
    fun aPreferredMintReportsItsOwnBalance() {
        val entries = listOf(entry(mintA, 8), entry(mintB, 32))
        val funding = CashuSpender.nutzapFunding(setOf(mintA, mintB), entries, info(mintA, mintB), preferredMint = mintA)!!
        assertEquals(mintA, funding.target.mintUrl)
        assertEquals(8L, funding.bestSingleMintSats, "the balance of the mint that pays, not of the richest one")
    }

    @Test
    fun aNamedMintIsRefusedUnlessOursAndAccepted() {
        assertNull(CashuSpender.nutzapMintRefusal(mintA, setOf(mintA, mintB), info(mintA, mintB)))
        assertEquals(CashuSpender.NutzapMintRefusal.NotAccepted, CashuSpender.nutzapMintRefusal(mintC, setOf(mintA, mintC), info(mintA, mintB)))
        assertEquals(CashuSpender.NutzapMintRefusal.NotOurs, CashuSpender.nutzapMintRefusal(mintB, setOf(mintA), info(mintA, mintB)))
        assertEquals(CashuSpender.NutzapMintRefusal.NotAccepted, CashuSpender.nutzapMintRefusal(mintA, setOf(mintA), info("$mintA/")), "exact URL, as NIP-61 compares")
    }

    @Test
    fun noSharedMintOrNoMintsIsNoNutzap() {
        assertNull(CashuSpender.nutzapFunding(setOf(mintC), listOf(entry(mintC, 8)), info(mintA)))
        assertNull(CashuSpender.nutzapFunding(emptySet(), emptyList(), info(mintA)))
    }

    @Test
    fun aMeltIsPlannedAtAMintThatCoversItWithSlack() {
        val entries = listOf(entry(mintA, 8), entry(mintB, 2048))
        assertEquals(mintB, CashuSpender.meltMintFor(1000, entries))
        assertNull(CashuSpender.meltMintFor(5000, entries))
        assertEquals(mapOf(mintA to 8L, mintB to 2048L), CashuSpender.balances(entries))
    }
}
