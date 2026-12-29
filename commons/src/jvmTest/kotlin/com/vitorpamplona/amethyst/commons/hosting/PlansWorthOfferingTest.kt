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
import kotlin.test.Test
import kotlin.test.assertEquals

class PlansWorthOfferingTest {
    private val nyc = HostingRegion("nyc1", "New York 1")
    private val ams = HostingRegion("ams3", "Amsterdam 3")

    private fun plan(
        id: String,
        cents: Long,
        cpus: Int = 1,
        memoryMb: Int = 1024,
        diskGb: Int = 25,
        transferGb: Int? = 1000,
        regions: List<HostingRegion> = listOf(nyc, ams),
        disk: DiskKind = DiskKind.UNKNOWN,
    ) = HostingPlan(id, memoryMb, cpus, diskGb, transferGb, cents, "USD", regions, disk = disk)

    @Test
    fun premiumTwinsAtAHigherPriceAreLeftOut() {
        // DigitalOcean's list, cheapest first: the AMD and Intel sizes repeat the regular one's numbers.
        val plans =
            listOf(
                plan("s-1vcpu-1gb", 600),
                plan("s-1vcpu-1gb-amd", 700),
                plan("s-1vcpu-1gb-intel", 700),
                plan("s-1vcpu-2gb", 1200, memoryMb = 2048, diskGb = 50),
                plan("s-2vcpu-2gb", 1800, cpus = 2, memoryMb = 2048, diskGb = 60),
            )
        assertEquals(listOf("s-1vcpu-1gb", "s-1vcpu-2gb", "s-2vcpu-2gb"), plans.worthOffering().map { it.id })
    }

    @Test
    fun theFirstOfTwoIdenticalPlansStays() {
        assertEquals(listOf("a"), listOf(plan("a", 600), plan("b", 600)).worthOffering().map { it.id })
    }

    @Test
    fun aPlanOnlyOneRegionHasStays() {
        val plans = listOf(plan("cheap", 600, regions = listOf(nyc)), plan("dear", 700))
        assertEquals(listOf("cheap", "dear"), plans.worthOffering().map { it.id })
    }

    @Test
    fun theServersOwnSizeStaysEvenWhenBeaten() {
        val plans = listOf(plan("s-1vcpu-1gb", 600), plan("s-1vcpu-1gb-amd", 700))
        assertEquals(listOf("s-1vcpu-1gb", "s-1vcpu-1gb-amd"), plans.worthOffering(keep = "s-1vcpu-1gb-amd").map { it.id })
    }

    @Test
    fun moreForMoreStays() {
        val plans = listOf(plan("small", 600), plan("big", 1200, memoryMb = 2048))
        assertEquals(listOf("small", "big"), plans.worthOffering().map { it.id })
    }

    @Test
    fun aFasterDiskIsWorthItsPrice() {
        // DigitalOcean's Premium twins are on NVMe: they stay, and the second of the two goes.
        val plans =
            listOf(
                plan("s-1vcpu-1gb", 600, disk = DiskKind.SSD),
                plan("s-1vcpu-1gb-amd", 700, disk = DiskKind.NVME),
                plan("s-1vcpu-1gb-intel", 700, disk = DiskKind.NVME),
            )
        assertEquals(listOf("s-1vcpu-1gb", "s-1vcpu-1gb-amd"), plans.worthOffering().map { it.id })
    }

    @Test
    fun theDiskKindComesFromTheHostsWords() {
        assertEquals(DiskKind.NVME, DiskKind.named("NVMe VPS - Starter", "NVMe Cloud VPS — Katy, Texas"))
        assertEquals(DiskKind.HDD, DiskKind.named("HDD VPS - Starter", null, "Katy, Texas — HDD"))
        assertEquals(DiskKind.SSD, DiskKind.named("SSD VPS - Starter"))
        assertEquals(DiskKind.UNKNOWN, DiskKind.named("Dev VPS - Starter"))
        assertEquals(DiskKind.NVME, DigitalOceanProvider.diskOf("s-1vcpu-1gb-amd"))
        assertEquals(DiskKind.SSD, DigitalOceanProvider.diskOf("s-1vcpu-1gb"))
    }
}
