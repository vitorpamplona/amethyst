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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class QueryFlagsTest {
    private val key = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"

    private fun parse(
        vararg argv: String,
        stdin: String = "",
    ) = QueryFlags.parse(Args(arrayOf(*argv))) { stdin }

    @Test
    fun aCommaCanBelongToAValue() {
        assertEquals(listOf("t=a,b", "d=c"), QueryFlags.splitUnescaped("t=a\\,b, d=c"))
    }

    @Test
    fun severalFiltersComeFromStdinOnePerLineOrAsAnArray() =
        runTest {
            val lines = parse("--filter", "-", stdin = "{\"kinds\":[1]}\n{\"kinds\":[7],\"limit\":2}\n").localFilters()
            assertEquals(listOf(listOf(1), listOf(7)), lines.map { it.kinds })
            val array = parse("--filter", "[{\"kinds\":[1]},{\"kinds\":[7]}]", "--limit", "5").localFilters()
            assertEquals(listOf(5, 5), array.map { it.limit })
        }

    @Test
    fun aFieldTheReaderWouldSkipIsRefused() {
        for (json in listOf("{\"kindz\":[1]}", "{\"kinds\":\"1\"}", "{\"authors\":[\"ab\"]}", "[]", "nope")) {
            assertFailsWith<IllegalArgumentException>(json) { parse("--filter", json) }
        }
    }

    @Test
    fun anAddressBesideAnIdIsItsOwnFilter() =
        runTest {
            val code = NAddress.create(30023, key, "post", emptyList<NormalizedRelayUrl>())
            val filters = parse("--id", "$key,$code").localFilters()
            assertEquals(listOf(key), filters[0].ids)
            assertNull(filters[1].ids)
            assertEquals(listOf(30023), filters[1].kinds)
            assertEquals(mapOf("d" to listOf("post")), filters[1].tags)
        }

    @Test
    fun aNameNeedsSomebodyToResolveIt() =
        runTest {
            val flags = parse("--author", "bob")
            assertFailsWith<IllegalArgumentException> { flags.localFilters() }
            assertEquals(listOf(key), flags.localFilters { if (it == "bob") key else null }.single().authors)
        }

    @Test
    fun theNipIndexIsReadLineByLine() {
        val rows =
            NipCommand.index(
                """
                - [NIP-01: Basic protocol flow description](01.md)
                - [NIP-04: Encrypted Direct Message](04.md) --- **unrecommended**: deprecated in favor of [NIP-17](17.md)
                - [NIP-5A: Pubkey Static Websites](5A.md)
                ## Event Kinds
                """.trimIndent(),
            )
        assertEquals(listOf("01", "04", "5A"), rows.map { it["nip"] })
        assertEquals("Encrypted Direct Message", rows[1]["title"])
        assertEquals(listOf(false, true, false), rows.map { it["unrecommended"] })
    }
}
