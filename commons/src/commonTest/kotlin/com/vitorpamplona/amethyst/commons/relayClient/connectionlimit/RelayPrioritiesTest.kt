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
package com.vitorpamplona.amethyst.commons.relayClient.connectionlimit

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RelayPrioritiesTest {
    private fun relay(name: String) = NormalizedRelayUrl("wss://$name.example.com/")

    private fun people(range: IntRange): Set<HexKey> = range.mapTo(LinkedHashSet()) { it.toString(16).padStart(64, '0') }

    private val a = relay("a")
    private val b = relay("b")
    private val c = relay("c")
    private val d = relay("d")

    @Test
    fun nothingToPickFrom() {
        assertEquals(emptyList(), RelayPriorities.EMPTY.permanentRelays(10))
    }

    @Test
    fun noSlots() {
        val priorities = RelayPriorities(setOf(a), mapOf(b to people(1..5)))

        assertEquals(emptyList(), priorities.permanentRelays(0))
        assertEquals(emptyList(), priorities.permanentRelays(-1))
    }

    @Test
    fun essentialsComeFirstAndKeepTheirOrder() {
        val priorities = RelayPriorities(linkedSetOf(d, a, c), mapOf(b to people(1..100)))

        assertEquals(listOf(d, a, c, b), priorities.permanentRelays(10))
    }

    @Test
    fun fewerSlotsThanEssentialsKeepsTheMostImportant() {
        val priorities = RelayPriorities(linkedSetOf(d, a, c), mapOf(b to people(1..100)))

        assertEquals(listOf(d, a), priorities.permanentRelays(2))
        assertEquals(listOf(d, a, c), priorities.permanentRelays(3))
    }

    @Test
    fun picksTheRelaysThatReachTheMostPeopleTogether() {
        // b is bigger than c, but a already reaches everyone on it.
        val priorities =
            RelayPriorities(
                emptySet(),
                mapOf(
                    c to people(101..130),
                    b to people(1..60),
                    a to people(1..100),
                ),
            )

        assertEquals(listOf(a, c), priorities.permanentRelays(2))
    }

    @Test
    fun essentialsAlreadyCoverTheirPeople() {
        val priorities =
            RelayPriorities(
                setOf(a),
                mapOf(
                    a to people(1..100),
                    b to people(1..60),
                    c to people(101..130),
                ),
            )

        assertEquals(listOf(a, c), priorities.permanentRelays(2))
    }

    @Test
    fun anEssentialRelayIsNotPickedTwice() {
        val priorities = RelayPriorities(setOf(a), mapOf(a to people(1..10)))

        assertEquals(listOf(a), priorities.permanentRelays(5))
    }

    @Test
    fun aSecondCopyCountsAndAThirdDoesNot() {
        val everyone = people(1..10)
        val priorities = RelayPriorities(emptySet(), mapOf(a to everyone, b to everyone, c to everyone))

        assertEquals(listOf(a, b), priorities.permanentRelays(5))
    }

    @Test
    fun aNewPersonIsWorthMoreThanASecondCopy() {
        val priorities =
            RelayPriorities(
                emptySet(),
                mapOf(
                    a to people(1..10),
                    b to people(1..3),
                    c to people(11..11),
                ),
            )

        assertEquals(listOf(a, c, b), priorities.permanentRelays(5))
    }

    @Test
    fun manySecondCopiesBeatOneNewPerson() {
        val priorities =
            RelayPriorities(
                emptySet(),
                mapOf(
                    a to people(1..10),
                    b to people(1..9),
                    c to people(11..11),
                ),
            )

        assertEquals(listOf(a, b, c), priorities.permanentRelays(5))
    }

    @Test
    fun relaysWithNobodyAreNotPicked() {
        val priorities = RelayPriorities(emptySet(), mapOf(a to emptySet(), b to people(1..1)))

        assertEquals(listOf(b), priorities.permanentRelays(5))
    }

    @Test
    fun tiesGoToTheBiggerRelayThenToTheUrl() {
        // Once a is open, b and c both add two people; c has more in total.
        val bigger =
            RelayPriorities(
                setOf(a, d),
                mapOf(
                    a to people(1..10),
                    d to people(1..10),
                    b to people(11..12),
                    c to people(1..2) + people(13..14),
                ),
            )
        assertEquals(listOf(a, d, c), bigger.permanentRelays(3))

        val equal = RelayPriorities(emptySet(), mapOf(c to people(1..2), b to people(3..4), a to people(5..6)))
        assertEquals(listOf(a, b, c), equal.permanentRelays(3))
    }

    @Test
    fun theOrderOfTheMapDoesNotMatter() {
        val coverage = randomCoverage(relays = 60, follows = 200)
        val shuffled = coverage.entries.shuffled(Random(7)).associate { (relay, follows) -> relay to follows.shuffled(Random(8)).toSet() }

        val expected = RelayPriorities(setOf(a), coverage).permanentRelays(20)

        assertTrue(expected.size > 10)
        assertEquals(expected, RelayPriorities(setOf(a), shuffled).permanentRelays(20))
    }

    @Test
    fun eachPickAddsTheMostItCan() {
        val coverage = randomCoverage(relays = 40, follows = 120)
        val picked = RelayPriorities(emptySet(), coverage).permanentRelays(40)

        val copies = HashMap<HexKey, Int>()

        fun worth(follow: HexKey): Int =
            when (copies[follow] ?: 0) {
                0 -> 4
                1 -> 1
                else -> 0
            }

        fun gain(relay: NormalizedRelayUrl) = coverage.getValue(relay).sumOf { worth(it) }

        val left = coverage.keys.toMutableSet()
        picked.forEach { relay ->
            assertEquals(left.maxOf { gain(it) }, gain(relay))
            assertTrue(gain(relay) > 0)
            left.remove(relay)
            coverage.getValue(relay).forEach { copies[it] = (copies[it] ?: 0) + 1 }
        }
        assertTrue(left.all { gain(it) == 0 }, "stops only when nothing adds anyone")
    }

    /** Hangs the suite if picking ever becomes quadratic in the follows. */
    @Test
    fun handlesABigFollowList() {
        val coverage = randomCoverage(relays = 1000, follows = 5000)
        val picked = RelayPriorities(setOf(a, b), coverage).permanentRelays(1000)

        assertEquals(listOf(a, b), picked.take(2))
        assertEquals(picked.size, picked.toSet().size)
        assertEquals(5000, picked.flatMapTo(HashSet()) { coverage[it].orEmpty() }.size)
    }

    /** Every follow on five relays, the first ones far more popular, as in the real network. */
    private fun randomCoverage(
        relays: Int,
        follows: Int,
    ): Map<NormalizedRelayUrl, Set<HexKey>> {
        val random = Random(42)
        val coverage = LinkedHashMap<NormalizedRelayUrl, MutableSet<HexKey>>()
        people(1..follows).forEach { follow ->
            repeat(5) {
                val popularity = random.nextDouble()
                val index = (popularity * popularity * popularity * relays).toInt()
                coverage.getOrPut(relay("r$index")) { LinkedHashSet() }.add(follow)
            }
        }
        return coverage
    }
}
