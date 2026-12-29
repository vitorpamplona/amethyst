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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.amethyst.commons.hosting.digitalocean.DigitalOceanProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** With tokens for several hosts, the host list shows each one's pick so the user can compare. */
class HostComparisonTest {
    private val owner = "a".repeat(64)
    private val settings = PersonalServerSettings(owner, "b".repeat(64), "wss://nip85.brainstorm.world", 7)
    private val http = ScriptedHttp { _, _, _ -> HostingHttpResponse(404, "") }

    /** A host whose plans are [prices] (cents, one plan each, NVMe), or that fails to list them. */
    private class Host(
        override val id: String,
        private val prices: List<Long>?,
        private val currency: String = "USD",
        base: HostingProvider,
    ) : HostingProvider by base {
        val asked = AtomicInteger()
        override val name = id

        override suspend fun account(token: String) = HostingAccount(id, canCreate = true)

        override suspend fun plans(
            token: String,
            minMemoryMb: Int,
        ): List<HostingPlan> {
            asked.incrementAndGet()
            val prices = prices ?: throw HostingException(503, "$id is down")
            return prices.mapIndexed { i, cents ->
                HostingPlan("$id-$i", 2048 * (i + 1), 1, 40, 1000, cents, currency, listOf(HostingRegion("nyc1", "New York")), disk = DiskKind.NVME)
            }
        }
    }

    private fun host(
        id: String,
        prices: List<Long>?,
        currency: String = "USD",
    ) = Host(id, prices, currency, DigitalOceanProvider(http))

    @Test
    fun eachSignedInHostShowsItsPickAndTheCheapestStandsOut() =
        runTest {
            val pricey = host("pricey", listOf(1200))
            val cheap = host("cheap", listOf(400, 900))
            val down = host("down", null)
            val stranger = host("stranger", listOf(100))
            val secrets = HostingSecrets(InMemoryVault())
            listOf(pricey, cheap, down).forEach { secrets.saveToken(it.id, owner, "token-${it.id}") }
            val hosting = PersonalServerHosting(owner, listOf(pricey, stranger, cheap, down), secrets, http, { settings }, { Result.failure(IllegalStateException()) }, pollMs = 1, zoneId = { "America/New_York" })

            withContext(Dispatchers.Default) { hosting.compareHosts() }

            val offers = hosting.offers.value
            // Only the hosts with a token, in the list's order; the one without stays a plain row.
            assertEquals(listOf("pricey", "cheap", "down"), offers.map { it.provider.id })
            assertEquals(1200L, offers[0].recommendation?.plan?.monthlyPriceCents)
            assertEquals(400L, offers[1].recommendation?.plan?.monthlyPriceCents)
            assertTrue(offers[2].failed && offers[2].recommendation == null)
            assertEquals("cheap", offers.cheapest()?.provider?.id)
            assertEquals(0, stranger.asked.get())

            // A second look reuses the fresh answers and asks again only the one that failed.
            withContext(Dispatchers.Default) { hosting.compareHosts() }
            assertEquals(1, pricey.asked.get())
            assertEquals(1, cheap.asked.get())
            assertEquals(2, down.asked.get())

            // Opening a host goes to its plans with the same pick, without asking it again.
            withContext(Dispatchers.Default) { hosting.pickProvider(cheap) }
            val pick = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)
            assertEquals("cheap-0", pick.recommendation?.plan?.id)
            assertEquals(1, cheap.asked.get())
        }

    @Test
    fun pricesInDifferentCurrenciesArentRanked() =
        runTest {
            val dollars = host("dollars", listOf(600))
            val euros = host("euros", listOf(400), currency = "EUR")
            val secrets = HostingSecrets(InMemoryVault())
            listOf(dollars, euros).forEach { secrets.saveToken(it.id, owner, "token") }
            val hosting = PersonalServerHosting(owner, listOf(dollars, euros), secrets, http, { settings }, { Result.failure(IllegalStateException()) }, pollMs = 1)
            withContext(Dispatchers.Default) { hosting.compareHosts() }
            assertEquals(2, hosting.offers.value.count { it.recommendation != null })
            assertNull(hosting.offers.value.cheapest())
        }
}
