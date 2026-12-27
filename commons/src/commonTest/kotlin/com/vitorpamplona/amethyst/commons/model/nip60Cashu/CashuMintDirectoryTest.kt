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
package com.vitorpamplona.amethyst.commons.model.nip60Cashu

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip87Ecash.cashu.CashuMintEvent
import com.vitorpamplona.quartz.nip87Ecash.recommendation.MintRecommendationEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The mint list the wallet's picker and `amy cashu mint list` both show. */
class CashuMintDirectoryTest {
    private val operator = NostrSignerInternal(KeyPair())
    private val friend = NostrSignerInternal(KeyPair())
    private val strangers = List(3) { NostrSignerInternal(KeyPair()) }
    private val mintA = "https://a.example.com"
    private val mintB = "https://b.example.com"

    private suspend fun announce(
        dTag: String,
        url: String,
        at: Long = 100,
        metadata: String = "",
    ): CashuMintEvent = operator.sign(CashuMintEvent.build(dTag, url, listOf("1"), metadata = metadata, createdAt = at))

    private suspend fun recommend(
        by: NostrSignerInternal,
        dTag: String,
        url: String? = null,
        address: String? = null,
    ): MintRecommendationEvent = by.sign(MintRecommendationEvent.build(dTag, CashuMintEvent.KIND, mintUrls = listOfNotNull(url), mintEventAddress = address))

    private fun url(
        entries: List<CashuMintDirectoryEntry>,
        url: String,
    ) = entries.single { it.url == url }

    @Test
    fun aFollowsWordOutranksMoreStrangers() =
        runTest {
            val recommendations = strangers.map { recommend(it, "b", mintB) } + recommend(friend, "a", mintA)
            val follows: Set<HexKey> = setOf(friend.pubKey)
            val entries = CashuMintDirectory.entries(emptyList(), recommendations, follows).sortedWith(CashuMintDirectory.ranking)
            assertEquals(listOf(mintA, mintB), entries.map { it.url })
            assertEquals(3, entries[1].recommendationCount)
            assertEquals(listOf(friend.pubKey), entries[0].followsRecommenderPubkeys)
        }

    @Test
    fun anAddressFindsTheMintAndOnePersonCountsOnce() =
        runTest {
            val address = "${CashuMintEvent.KIND}:${operator.pubKey}:key-a"
            val entries = CashuMintDirectory.entries(listOf(announce("key-a", mintA)), listOf(recommend(friend, "key-a", mintA, address)), emptySet())
            assertEquals(1, url(entries, mintA).recommendationCount)
            assertEquals(0, url(entries, mintA).followsRecommendationCount)
        }

    @Test
    fun theNewestAnnouncementIsShownAndSearched() =
        runTest {
            val entry = CashuMintDirectory.entries(listOf(announce("key-a", mintA, 100, "old"), announce("key-a", mintA, 200, """{"name":"Coffee"}""")), emptyList(), emptySet()).single()
            assertTrue(CashuMintDirectory.matches(entry, "coffee"))
            assertTrue(CashuMintDirectory.matches(entry, " A.Example "))
            assertTrue(CashuMintDirectory.matches(entry, ""))
            assertFalse(CashuMintDirectory.matches(entry, "old"))
        }
}
