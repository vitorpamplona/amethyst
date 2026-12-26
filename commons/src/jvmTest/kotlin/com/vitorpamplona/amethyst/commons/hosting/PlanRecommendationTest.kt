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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanRecommendationTest {
    private fun plan(
        id: String,
        cents: Long,
        vararg regions: String,
        memoryMb: Int = 1024,
        disk: DiskKind = DiskKind.UNKNOWN,
    ) = HostingPlan(id, memoryMb, 1, 25, 1000, cents, "USD", regions.map { HostingRegion(it, it) }, disk = disk)

    private val digitalOcean =
        listOf(
            plan("s-1vcpu-1gb", 600, "nyc1", "nyc3", "sfo3", "ams3", "fra1", "sgp1", "blr1", "syd1"),
            plan("s-1vcpu-2gb", 1200, "nyc1", "nyc3", "sfo3", "ams3", "fra1", "sgp1", "blr1", "syd1", memoryMb = 2048),
        )

    @Test
    fun picksTheCheapestPlanInTheNearestRegionAndItsNewestDataCenter() {
        val pick = assertNotNull(PlanRecommendation.of(digitalOcean, "America/New_York"))
        assertEquals("s-1vcpu-1gb", pick.plan.id)
        assertEquals("nyc3", pick.region.id)
        assertTrue(pick.nearYou)
    }

    @Test
    fun followsTheZoneAcrossTheWorld() {
        assertEquals("sfo3", PlanRecommendation.of(digitalOcean, "America/Los_Angeles")?.region?.id)
        assertEquals("ams3", PlanRecommendation.of(digitalOcean, "Europe/Amsterdam")?.region?.id)
        assertEquals("fra1", PlanRecommendation.of(digitalOcean, "Europe/Berlin")?.region?.id)
        assertEquals("sgp1", PlanRecommendation.of(digitalOcean, "Asia/Jakarta")?.region?.id)
        assertEquals("syd1", PlanRecommendation.of(digitalOcean, "Australia/Melbourne")?.region?.id)
        // An old name a phone may still report.
        assertEquals("blr1", PlanRecommendation.of(digitalOcean, "Asia/Calcutta")?.region?.id)
    }

    @Test
    fun aZoneWithNoPlaceFallsBackToTheCheapestPlanWithoutClaimingNearness() {
        for (zone in listOf("UTC", "Etc/GMT+3", "", null)) {
            val pick = assertNotNull(PlanRecommendation.of(digitalOcean, zone))
            assertEquals("s-1vcpu-1gb", pick.plan.id)
            assertEquals("nyc1", pick.region.id)
            assertFalse(pick.nearYou)
        }
    }

    @Test
    fun nearnessBeatsPriceAcrossAnOcean() {
        // Hetzner: the cheapest price is European; the US locations charge more for the same type.
        val hetzner =
            listOf(
                plan("cx22", 400, "fsn1", "nbg1", "hel1"),
                plan("cpx11", 500, "ash", "hil"),
            )
        val pick = assertNotNull(PlanRecommendation.of(hetzner, "America/New_York"))
        assertEquals("cpx11", pick.plan.id)
        assertEquals("ash", pick.region.id)
        assertEquals("hil", PlanRecommendation.of(hetzner, "America/Los_Angeles")?.region?.id)
        assertEquals("cx22", PlanRecommendation.of(hetzner, "Europe/Paris")?.plan?.id)
    }

    @Test
    fun aFarCheaperRegionAcrossAnOceanWins() {
        // Hetzner's live prices: the US sites asked 20.49 EUR for 2 GB, Europe 6.49 EUR for 4 GB.
        val hetzner =
            listOf(
                plan("cx23", 649, "nbg1", "hel1", memoryMb = 4096),
                plan("cpx12", 2049, "ash", "hil", memoryMb = 2048),
            )
        for (zone in listOf("America/New_York", "America/Los_Angeles")) {
            val pick = assertNotNull(PlanRecommendation.of(hetzner, zone))
            assertEquals("cx23", pick.plan.id, zone)
            assertFalse(pick.nearYou, "it says the lowest price, not near you")
        }
        // Not around the world: from Sydney the near price stands.
        val far = listOf(plan("eu", 649, "nbg1"), plan("au", 2049, "syd1"))
        assertEquals("au", PlanRecommendation.of(far, "Australia/Melbourne")?.plan?.id)
    }

    @Test
    fun withinAShortHopTheLowerPriceWins() {
        val plans =
            listOf(
                plan("cheap", 500, "ams3"),
                plan("dear", 900, "fra1"),
            )
        // Frankfurt is nearer to Berlin, but Amsterdam is within the same distance band and cheaper.
        assertEquals("ams3", PlanRecommendation.of(plans, "Europe/Berlin")?.region?.id)
    }

    @Test
    fun aRegionTheHostLocatesWinsOverTheTable() {
        val plans = listOf(HostingPlan("x", 1024, 1, 25, null, 500, "EUR", listOf(HostingRegion("new9", "Somewhere", Coordinates(-23.5, -46.6)), HostingRegion("fsn1", "Falkenstein"))))
        assertEquals("new9", PlanRecommendation.of(plans, "America/Sao_Paulo")?.region?.id)
    }

    @Test
    fun noPlansNoRecommendation() {
        assertNull(PlanRecommendation.of(emptyList(), "America/New_York"))
    }

    @Test
    fun everyZoneInTheTableHasSaneCoordinates() {
        val saoPaulo = assertNotNull(ZoneCoordinates.of("America/Sao_Paulo"))
        assertEquals(-23.5, saoPaulo.latitude, 0.2)
        assertEquals(-46.6, saoPaulo.longitude, 0.2)
        val auckland = assertNotNull(ZoneCoordinates.of("Pacific/Auckland"))
        assertTrue(auckland.latitude < -36 && auckland.longitude > 174)
        assertNull(ZoneCoordinates.of("Mars/Olympus_Mons"))
    }

    @Test
    fun distancesAreGreatCircles() {
        val newYork = Coordinates(40.7, -74.0)
        val london = Coordinates(51.5, -0.1)
        assertEquals(5570.0, newYork.kmTo(london), 50.0)
        assertEquals(0.0, london.kmTo(london), 0.001)
    }

    @Test
    fun theFastestDiskWinsOverAcheaperOne() {
        // Sovereign Hybrid's Starters: HDD is the cheapest, NVMe what the relay wants.
        val shc =
            listOf(
                plan("hdd", 729, "nyc3", disk = DiskKind.HDD),
                plan("ssd", 750, "nyc3", disk = DiskKind.SSD),
                plan("nvme", 778, "nyc3", disk = DiskKind.NVME),
            )
        assertEquals("nvme", PlanRecommendation.of(shc, "America/New_York")?.plan?.id)
        assertEquals("nvme", PlanRecommendation.of(shc, null)?.plan?.id)
        // A host that names no disk is an SSD: it still beats an HDD.
        assertEquals("unknown", PlanRecommendation.of(listOf(plan("hdd", 500, "nyc3", disk = DiskKind.HDD), plan("unknown", 600, "nyc3")), null)?.plan?.id)
    }
}
