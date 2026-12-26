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

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A point on Earth, in degrees. */
data class Coordinates(
    val latitude: Double,
    val longitude: Double,
) {
    /** The great-circle distance to [other], in kilometers. */
    fun kmTo(other: Coordinates): Double {
        val dLat = (other.latitude - latitude).toRadians()
        val dLon = (other.longitude - longitude).toRadians()
        val a = sin(dLat / 2).let { it * it } + cos(latitude.toRadians()) * cos(other.latitude.toRadians()) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_KM * asin(min(1.0, sqrt(a)))
    }

    private fun Double.toRadians() = this * PI / 180

    private companion object {
        const val EARTH_KM = 6371.0
    }
}

/**
 * Where each host's regions are. A region the host locates itself ([HostingRegion.coordinates])
 * needs no row; the rest are keyed by id without its trailing number, so DigitalOcean's `nyc1` and
 * `nyc3` share New York and a new `fra2` finds Frankfurt.
 */
object RegionCoordinates {
    private val METROS =
        mapOf(
            // DigitalOcean
            "nyc" to Coordinates(40.7, -74.0),
            "sfo" to Coordinates(37.8, -122.4),
            "ams" to Coordinates(52.4, 4.9),
            "sgp" to Coordinates(1.3, 103.8),
            "lon" to Coordinates(51.5, -0.1),
            "fra" to Coordinates(50.1, 8.7),
            "tor" to Coordinates(43.7, -79.4),
            "blr" to Coordinates(13.0, 77.6),
            "syd" to Coordinates(-33.9, 151.2),
            "atl" to Coordinates(33.7, -84.4),
            // Hetzner, which also sends its own
            "fsn" to Coordinates(50.5, 12.4),
            "nbg" to Coordinates(49.5, 11.1),
            "hel" to Coordinates(60.2, 24.9),
            "ash" to Coordinates(39.0, -77.5),
            "hil" to Coordinates(45.5, -123.0),
            "sin" to Coordinates(1.3, 103.8),
            // LunaNode
            "toronto" to Coordinates(43.7, -79.4),
            "montreal" to Coordinates(45.5, -73.6),
            "roubaix" to Coordinates(50.7, 3.2),
        )

    fun of(region: HostingRegion): Coordinates? = region.coordinates ?: METROS[region.id.lowercase().trimEnd { it.isDigit() }]
}

/** The size and place Amethyst suggests, and why that place. */
data class PlanRecommendation(
    val plan: HostingPlan,
    val region: HostingRegion,
    /** True when [region] was picked for being near the device's time zone, not by default. */
    val nearYou: Boolean,
) {
    companion object {
        /**
         * Regions this much farther than the nearest one count as just as near: within a metro
         * area or a short hop, the lower price wins, then the nearer place, then the host's
         * newest data center there.
         */
        const val SAME_DISTANCE_KM = 500.0

        /**
         * How far a much cheaper region may be and still win: about an ocean (New York to
         * Nuremberg is 6,500 km, Los Angeles to Helsinki 9,000), not the far side of the world.
         * Fiber adds about a millisecond of round trip per 100 km, which a feed doesn't show.
         */
        const val CHEAPER_WITHIN_KM = 10_000.0

        /**
         * The cheapest of [plans] on the fastest disk any of them has, in the region nearest to
         * [zoneId] unless one within [CHEAPER_WITHIN_KM] costs two thirds of that or less, or the
         * cheapest such plan in its first region when the zone says nothing about where the owner
         * is: the relay reads its events from the disk all the time, so an NVMe
         * plan wins over a cheaper SSD or HDD one. [plans] are the ones worth offering, cheapest
         * first, each already big enough for the server. Null with none.
         */
        fun of(
            offered: List<HostingPlan>,
            zoneId: String?,
        ): PlanRecommendation? {
            val fastest = offered.maxOfOrNull { it.disk.speed } ?: return null
            val plans = offered.filter { it.disk.speed == fastest }
            val cheapest = plans.firstOrNull() ?: return null
            val fallback = cheapest.regions.firstOrNull()?.let { PlanRecommendation(cheapest, it, nearYou = false) }
            val here = ZoneCoordinates.of(zoneId) ?: return fallback

            val located =
                plans.flatMap { plan ->
                    plan.regions.mapNotNull { region -> RegionCoordinates.of(region)?.let { Triple(plan, region, it.kmTo(here)) } }
                }
            val nearest = located.minOfOrNull { it.third } ?: return fallback
            val pick =
                located
                    .filter { it.third <= nearest + SAME_DISTANCE_KM }
                    .sortedWith(
                        compareBy<Triple<HostingPlan, HostingRegion, Double>> { it.first.monthlyPriceCents }
                            .thenBy { it.first.memoryMb }
                            .thenBy { it.third }
                            .thenByDescending { it.second.id },
                    ).first()
            // Nearness is worth a little more money, not three times it: Hetzner's US sites asked
            // 20.49 EUR for half the memory of a 6.49 EUR plan in Europe. A plan at two thirds of
            // the near price or less, within an ocean, wins.
            val cheaper =
                located
                    .filter { it.third <= CHEAPER_WITHIN_KM && it.first.monthlyPriceCents * 3 <= pick.first.monthlyPriceCents * 2 }
                    .sortedWith(
                        compareBy<Triple<HostingPlan, HostingRegion, Double>> { it.first.monthlyPriceCents }
                            .thenByDescending { it.first.memoryMb }
                            .thenBy { it.third }
                            .thenByDescending { it.second.id },
                    ).firstOrNull()
            if (cheaper != null) return PlanRecommendation(cheaper.first, cheaper.second, nearYou = false)
            return PlanRecommendation(pick.first, pick.second, nearYou = true)
        }
    }
}
