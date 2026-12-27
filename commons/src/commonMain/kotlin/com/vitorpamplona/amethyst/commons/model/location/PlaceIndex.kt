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
package com.vitorpamplona.amethyst.commons.model.location

import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHash
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The world's towns of 5,000 people or more, for a platform without a geocoder (a browser): the name of
 * the place at a point, and places by name. It works on the device, so nobody learns where the user is or
 * what they look for. It knows no streets or landmarks. The data is GeoNames' (CC BY 4.0, so a screen
 * that shows it says [CREDIT]), written by `tools/place-names/generate.py`, which describes the format.
 */
class PlaceIndex private constructor(
    private val names: List<String>,
    private val regionOf: IntArray,
    private val regions: List<Region>,
    private val latitudes: IntArray,
    private val longitudes: IntArray,
    private val people: IntArray,
    private val isPartOfCity: BooleanArray,
    /** Every name of a place, folded, each between two [MARK]s. */
    private val keys: Array<String>,
) {
    class Region(
        val country: String,
        val name: String,
    )

    // The places of each square degree, one square after another: those of square s are at squareStart[s] until squareStart[s + 1].
    private val squareStart = IntArray(SQUARES + 1)
    private val bySquare = IntArray(names.size)

    init {
        for (i in names.indices) squareStart[squareOf(i) + 1]++
        for (s in 1..SQUARES) squareStart[s] += squareStart[s - 1]
        val next = squareStart.copyOf()
        for (i in names.indices) bySquare[next[squareOf(i)]++] = i
    }

    val size: Int get() = names.size

    private fun squareOf(i: Int): Int = square(floor(latitudes[i] / 100.0).toInt(), floor(longitudes[i] / 100.0).toInt())

    private fun square(
        latitude: Int,
        longitude: Int,
    ): Int = (latitude + 90).coerceIn(0, 179) * 360 + (longitude + 180).mod(360)

    /** "Lisbon, PT" for the centre of [geohash], or null for the open sea, the wild, or a text that is no geohash. */
    fun nameOf(geohash: String): String? {
        val center = runCatching { GeoHash.decode(geohash) }.getOrNull() ?: return null
        return nameAt(center.centerLat, center.centerLon)
    }

    /**
     * The town at a point, as "City, CC". The nearest one, except that a big city reaches further than a
     * village: its own centre may be the farther of the two for its suburbs.
     */
    fun nameAt(
        latitude: Double,
        longitude: Double,
    ): String? {
        var best = -1
        var bestDistance = Double.MAX_VALUE
        val spread = min(180, ceil(REACH_KM / (KM_PER_DEGREE * max(0.01, cos(latitude * PI / 180)))).toInt())
        val row = floor(latitude).toInt()
        val column = floor(longitude).toInt()
        for (y in max(-90, row - 1)..min(89, row + 1)) {
            for (x in column - spread..min(column + spread, column - spread + 359)) {
                val s = square(y, x)
                for (at in squareStart[s] until squareStart[s + 1]) {
                    val i = bySquare[at]
                    if (isPartOfCity[i]) continue
                    val distance = distanceKm(latitude, longitude, latitudes[i] / 100.0, longitudes[i] / 100.0)
                    if (distance > REACH_KM) continue
                    val felt = distance - min(MAX_CITY_REACH_KM, CITY_REACH * sqrt(people[i] / (PEOPLE_PER_KM2 * PI)))
                    if (felt < bestDistance) {
                        best = i
                        bestDistance = felt
                    }
                }
            }
        }
        return if (best < 0) null else "${names[best]}, ${regions[regionOf[best]].country}"
    }

    /**
     * Places called [query], in most languages for a big city, the biggest first. More words narrow it down
     * to a region or country: "Portland, Maine" or "portland maine". [countryName] gives the reader's word
     * for a country code.
     */
    fun search(
        query: String,
        countryName: (String) -> String,
        limit: Int = MAX_RESULTS,
    ): List<PlaceHit> {
        val words = fold(query).replace(MARK, ' ').split(' ', ',', ';').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val name = fold(query.substringBefore(',')).replace(MARK, ' ').split(' ').filter { it.isNotEmpty() }
        val found =
            if (',' in query && name.isNotEmpty()) {
                find(name, words.drop(name.size), countryName, limit)
            } else {
                // Without a comma, the longest beginning that is a place's name.
                (words.size downTo 1).firstNotNullOfOrNull { n ->
                    find(words.take(n), words.drop(n), countryName, limit).ifEmpty { null }
                }
            }
        return found.orEmpty().map { PlaceHit(labelOf(it, countryName), latitudes[it] / 100.0, longitudes[it] / 100.0) }
    }

    private fun find(
        name: List<String>,
        context: List<String>,
        countryName: (String) -> String,
        limit: Int,
    ): List<Int> {
        val inRegion =
            if (context.isEmpty()) {
                null
            } else {
                val countries = HashMap<String, List<String>>()
                BooleanArray(regions.size) { r ->
                    val region = regions[r]
                    val country = countries.getOrPut(region.country) { fold(countryName(region.country)).split(' ') + region.country.lowercase() }
                    val known = fold(region.name).split(' ', '-') + country
                    context.all { word -> known.any { it.startsWith(word) } }
                }
            }
        val asked = name.joinToString(" ")
        val whole = "$MARK$asked$MARK"
        val start = "$MARK$asked"
        val inside = " $asked"
        val hits = mutableListOf<Pair<Int, Int>>()
        for (i in keys.indices) {
            if (inRegion != null && !inRegion[regionOf[i]]) continue
            val key = keys[i]
            when {
                whole in key -> hits += i to 0

                key.startsWith(start) -> hits += i to 1

                start in key -> hits += i to 2

                // Inside the name itself only: an old name of a far city would match too much.
                key.indexOf(inside).let { it > 0 && it < key.indexOf(MARK, 1) } -> hits += i to 3
            }
        }
        return hits
            .sortedWith(compareBy<Pair<Int, Int>> { it.second }.thenByDescending { people[it.first] })
            .take(limit)
            .map { it.first }
    }

    /** "Portland, Maine, United States"; a region called like the city is left out. */
    private fun labelOf(
        i: Int,
        countryName: (String) -> String,
    ): String {
        val region = regions[regionOf[i]]
        return listOf(names[i], region.name, countryName(region.country)).filter { it.isNotEmpty() }.distinct().joinToString(", ")
    }

    companion object {
        /** Who made the data, as its licence asks to be told where it is shown. */
        const val CREDIT = "© GeoNames (CC BY 4.0)"

        private const val HEADER = "amethyst-places 1"
        private const val MARK = '|'
        private const val MAX_RESULTS = 5
        private const val SQUARES = 180 * 360

        /** Farther than this from every town, a point is nowhere. */
        private const val REACH_KM = 100.0
        private const val KM_PER_DEGREE = 111.2

        /** The size of a city, guessed from its people, and how much of it counts against its neighbours, up to a limit. */
        private const val PEOPLE_PER_KM2 = 5000.0
        private const val CITY_REACH = 0.3
        private const val MAX_CITY_REACH_KM = 4.0

        private const val PARSE_STEP = 2000

        /** Reads the list. [pause] is called often, for a thread that also draws the screen. Throws on another format. */
        suspend fun parse(
            text: String,
            pause: suspend () -> Unit = {},
        ): PlaceIndex {
            val sections = text.split("\n\n")
            require(sections.size == 9 && sections[0] == HEADER) { "Not a list of places" }
            pause()

            suspend fun numbers(section: Int): IntArray =
                sections[section]
                    .split('\n')
                    .also { pause() }
                    .let { lines -> IntArray(lines.size) { lines[it].toInt() } }
                    .also { pause() }

            val regions = sections[1].split('\n').map { Region(it.substringBefore('\t'), it.substringAfter('\t')) }
            val names = sections[2].split('\n')
            val others = sections[8].split('\n')
            pause()
            val keys = Array(names.size) { "" }
            for (i in names.indices) {
                val other = others[i]
                keys[i] = if (other == "-") "$MARK${fold(names[i])}$MARK" else "$MARK${fold(names[i])}$MARK$other$MARK"
                if (i % PARSE_STEP == 0) pause()
            }
            val partOfCity = numbers(7)
            return PlaceIndex(
                names = names,
                regionOf = numbers(3),
                regions = regions,
                latitudes = numbers(4).summedUp(),
                longitudes = numbers(5).summedUp(),
                people = numbers(6),
                isPartOfCity = BooleanArray(names.size) { partOfCity[it] == 1 },
                keys = keys,
            )
        }

        private fun IntArray.summedUp(): IntArray = also { for (i in 1 until size) this[i] += this[i - 1] }

        /** Lower case, Latin letters without their accents: "São Tomé" is found as "sao tome". The generator folds the same way. */
        fun fold(text: String): String {
            val lower = text.lowercase()
            if (lower.all { it.code < 0x80 && it != '`' }) return lower
            return buildString(lower.length) {
                for (c in lower) {
                    if (c in '\u0300'..'\u036F') continue
                    append(PLAIN[c] ?: c)
                }
            }
        }

        private val PLAIN: Map<Char, String> =
            buildMap {
                mapOf(
                    "a" to "àáâãäåāăąǎǟǡǻȁȃȧḁạảấầẩẫậắằẳẵặ",
                    "b" to "ḃḅḇ",
                    "c" to "çćĉċčḉ",
                    "d" to "ďḋḍḏḑḓđð",
                    "e" to "èéêëēĕėęěȅȇȩḕḗḙḛḝẹẻẽếềểễệ",
                    "f" to "ḟ",
                    "g" to "ĝğġģǧǵḡ",
                    "h" to "ĥȟḣḥḧḩḫẖħ",
                    "i" to "ìíîïĩīĭįǐȉȋḭḯỉịı",
                    "j" to "ĵǰ",
                    "k" to "ķǩḱḳḵ",
                    "l" to "ĺļľḷḹḻḽł",
                    "m" to "ḿṁṃ",
                    "n" to "ñńņňǹṅṇṉṋ",
                    "o" to "òóôõöōŏőơǒǫǭȍȏȫȭȯȱṍṏṑṓọỏốồổỗộớờởỡợø",
                    "p" to "ṕṗ",
                    "r" to "ŕŗřȑȓṙṛṝṟ",
                    "s" to "śŝşšșṡṣṥṧṩ",
                    "t" to "ţťțṫṭṯṱẗŧ",
                    "u" to "ùúûüũūŭůűųưǔǖǘǚǜȕȗṳṵṷṹṻụủứừửữự",
                    "v" to "ṽṿ",
                    "w" to "ŵẁẃẅẇẉẘ",
                    "x" to "ẋẍ",
                    "y" to "ýÿŷȳẏẙỳỵỷỹ",
                    "z" to "źżžẑẓẕ",
                    "ss" to "ß",
                    "ae" to "æ",
                    "oe" to "œ",
                    "th" to "þ",
                    "'" to "’‘ʻʼ`",
                ).forEach { (plain, accented) -> accented.forEach { put(it, plain) } }
            }

        private fun distanceKm(
            fromLatitude: Double,
            fromLongitude: Double,
            toLatitude: Double,
            toLongitude: Double,
        ): Double {
            val radians = PI / 180
            val a =
                sin((toLatitude - fromLatitude) * radians / 2).pow(2) +
                    cos(fromLatitude * radians) * cos(toLatitude * radians) * sin((toLongitude - fromLongitude) * radians / 2).pow(2)
            return 2 * 6371.0 * asin(min(1.0, sqrt(a)))
        }
    }
}
