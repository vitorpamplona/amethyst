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

import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.GzipSource
import okio.Path.Companion.toPath
import okio.buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The list the web app ships, read as the browser reads it. */
class PlaceIndexTest {
    private suspend fun places(): PlaceIndex {
        val file = "../webApp/src/wasmJsMain/resources/places.bin".toPath()
        return PlaceIndex.parse(GzipSource(FileSystem.SYSTEM.source(file)).buffer().use { it.readUtf8() })
    }

    private val countries = mapOf("PT" to "Portugal", "US" to "United States", "FR" to "France", "GB" to "United Kingdom", "BR" to "Brazil", "JP" to "Japan")

    private fun PlaceIndex.labels(query: String) = search(query, { countries[it] ?: it }).map { it.label }

    @Test
    fun namesPoints() =
        runTest {
            val places = places()
            assertEquals("Lisbon, PT", places.nameAt(38.715, -9.14))
            assertEquals("Lisbon, PT", places.nameOf("eyckrc"))
            assertEquals("New York City, US", places.nameAt(40.71, -74.0))
            assertEquals("Jersey City, US", places.nameAt(40.728, -74.078))
            // Across the date line from the point's own square: Fiji.
            assertTrue(places.nameAt(-16.8, -179.99)!!.endsWith(", FJ"))
        }

    @Test
    fun namesNothingAtSeaOrForNonsense() =
        runTest {
            val places = places()
            assertNull(places.nameAt(0.0, -30.0))
            assertNull(places.nameAt(89.9, 0.0))
            assertNull(places.nameAt(-90.0, 180.0))
            assertNull(places.nameOf("not a geohash!"))
        }

    @Test
    fun findsPlacesByName() =
        runTest {
            val places = places()
            assertEquals("Lisbon, Portugal", places.labels("lisbon").first())
            assertEquals("Lisbon, Portugal", places.labels("Lisboa").first())
            assertEquals("Paris, Île-de-France, France", places.labels(" Paris ").first())
            assertTrue(places.labels("sao paulo").first().startsWith("São Paulo"))
            assertTrue(places.labels("東京").first().startsWith("Tokyo"))
            assertTrue(places.labels("Лондон").first().startsWith("London"))
            assertTrue(places.labels("").isEmpty())
            assertTrue(places.labels(",").isEmpty())
            assertTrue(places.labels("qqqqzzzz").isEmpty())
        }

    @Test
    fun moreWordsNarrowItDown() =
        runTest {
            val places = places()
            assertEquals("Portland, Oregon, United States", places.labels("portland").first())
            assertEquals("Portland, Maine, United States", places.labels("portland, maine").first())
            assertEquals("Portland, Maine, United States", places.labels("Portland Maine").first())
            assertEquals("Paris, Texas, United States", places.labels("paris texas us").first())
            assertEquals("New York City, New York, United States", places.labels("new york").first())
        }

    @Test
    fun refusesAnotherFile() =
        runTest {
            assertFailsWith<IllegalArgumentException> { PlaceIndex.parse("<!doctype html>") }
        }
}
