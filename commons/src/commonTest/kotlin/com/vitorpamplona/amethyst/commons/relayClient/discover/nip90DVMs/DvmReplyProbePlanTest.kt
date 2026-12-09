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
package com.vitorpamplona.amethyst.commons.relayClient.discover.nip90DVMs

import com.vitorpamplona.amethyst.commons.model.DVM_REPLY_MAX_AGE_SECONDS
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The reply probe asks each DVM with no fresh heartbeat for its newest result: one filter per DVM
 * key (a result is not replaceable, so a shared limit would let a busy DVM starve the others), at
 * most 10 filters per REQ, on the heartbeat fetcher's relays and relay cap.
 */
class DvmReplyProbePlanTest {
    private val now = 1_760_000_000L

    private fun relay(n: Int): NormalizedRelayUrl = RelayUrlNormalizer.normalizeOrNull("wss://r$n.example/")!!

    private fun key(n: Int): HexKey = n.toString(16).padStart(64, '0')

    private fun announcement(
        pubKey: HexKey,
        dTag: String = "dvm",
    ) = AppDefinitionEvent(
        id = pubKey.take(16) + "a".repeat(48),
        pubKey = pubKey,
        createdAt = now - 86_400,
        tags = arrayOf(arrayOf("d", dTag), arrayOf("k", "5300")),
        content = """{"name":"DVM"}""",
        sig = "b".repeat(128),
    )

    private val noBeats: (AppDefinitionEvent) -> Boolean = { false }

    private fun DvmReplyProbePlan.json() = rounds.map { round -> round.mapValues { (_, filters) -> filters.map { it.toJson() } } }

    @Test
    fun oneFilterPerDvmForItsNewestRecentReply() {
        val plan =
            dvmReplyProbePlan(
                announcements = listOf(announcement(key(1)), announcement(key(2))),
                hasFreshBeat = noBeats,
                outboxRelaysFor = { setOf(relay(1)) },
                now = now,
            )

        assertEquals(1, plan.rounds.size)
        val filters = plan.rounds.single().getValue(relay(1))
        assertEquals(2, filters.size)
        filters.forEach { filter ->
            assertEquals(listOf(DvmContentDiscoveryResponseEvent.KIND), filter.kinds)
            assertEquals(1, filter.authors?.size)
            assertEquals(1, filter.limit)
            assertEquals(now - DVM_REPLY_MAX_AGE_SECONDS, filter.since)
        }
        assertEquals(listOf(key(1), key(2)), filters.map { it.authors!!.single() })
    }

    @Test
    fun dvmsWithAFreshBeatAreLeftOut() {
        val beating = announcement(key(1))
        val silent = announcement(key(2))
        val plan =
            dvmReplyProbePlan(
                announcements = listOf(beating, silent),
                hasFreshBeat = { it === beating },
                outboxRelaysFor = { setOf(relay(1)) },
                now = now,
            )

        assertEquals(setOf(key(2)), plan.asked)
    }

    @Test
    fun everyDvmWithAFreshBeatSendsNothing() {
        val plan =
            dvmReplyProbePlan(
                announcements = listOf(announcement(key(1)), announcement(key(2))),
                hasFreshBeat = { true },
                outboxRelaysFor = { setOf(relay(1)) },
                now = now,
            )

        assertTrue(plan.rounds.isEmpty())
    }

    @Test
    fun aKeyWithSeveralAnnouncementsIsAskedOnce() {
        val plan =
            dvmReplyProbePlan(
                announcements = listOf(announcement(key(1), "trending"), announcement(key(1), "latest")),
                hasFreshBeat = noBeats,
                outboxRelaysFor = { setOf(relay(1)) },
                now = now,
            )

        assertEquals(
            1,
            plan.rounds
                .single()
                .getValue(relay(1))
                .size,
        )
    }

    @Test
    fun aKeyWithAKnownReplyIsAskedOnlyForANewerOne() {
        val plan =
            dvmReplyProbePlan(
                announcements = listOf(announcement(key(1)), announcement(key(2))),
                hasFreshBeat = noBeats,
                outboxRelaysFor = { setOf(relay(1)) },
                now = now,
                latestReplyAt = { if (it == key(1)) now - 120 else now - DVM_REPLY_MAX_AGE_SECONDS - 1_000 },
            )

        val since =
            plan.rounds
                .single()
                .getValue(relay(1))
                .associate { it.authors!!.single() to it.since }
        assertEquals(now - 119, since[key(1)], "a reply 120s old is known: only newer ones")
        assertEquals(now - DVM_REPLY_MAX_AGE_SECONDS, since[key(2)], "a reply older than the window does not narrow it")
    }

    @Test
    fun aRelayThatSaidItTakesFewerFiltersGetsSmallerChunks() {
        val plan =
            dvmReplyProbePlan(
                announcements = (1..12).map { announcement(key(it)) },
                hasFreshBeat = noBeats,
                outboxRelaysFor = { setOf(relay(1), relay(2)) },
                now = now,
                maxFiltersFor = { if (it == relay(1)) 3 else 50 },
            )

        assertEquals(listOf(3, 3, 3, 3), plan.rounds.map { it.getValue(relay(1)).size }, "the relay's own cap of 3")
        assertEquals(listOf(10, 2), plan.rounds.mapNotNull { it[relay(2)]?.size }, "never above 10, even when a relay allows more")
    }

    @Test
    fun twentyThreeDvmsOnOneRelayGoInChunksOfTenTenAndThree() {
        val plan =
            dvmReplyProbePlan(
                announcements = (1..23).map { announcement(key(it)) },
                hasFreshBeat = noBeats,
                outboxRelaysFor = { setOf(relay(1)) },
                now = now,
            )

        assertEquals(listOf(10, 10, 3), plan.rounds.map { it.getValue(relay(1)).size })
        assertEquals((1..23).map { key(it) }, plan.rounds.flatMap { round -> round.getValue(relay(1)).map { it.authors!!.single() } })
    }

    @Test
    fun noReqEverCarriesMoreThanTenFilters() {
        // 30 keys spread over 3 relays, every key on two of them.
        val plan =
            dvmReplyProbePlan(
                announcements = (1..30).map { announcement(key(it)) },
                hasFreshBeat = noBeats,
                outboxRelaysFor = { k -> setOf(relay(k.toInt(16) % 3), relay((k.toInt(16) + 1) % 3)) },
                now = now,
            )

        plan.rounds.forEach { round -> round.values.forEach { assertTrue(it.size <= 10) } }
        assertEquals((1..30).map { key(it) }.toSet(), plan.asked)
    }

    @Test
    fun aDvmWithNoKnownRelayIsInNoChunk() {
        val plan =
            dvmReplyProbePlan(
                announcements = listOf(announcement(key(1)), announcement(key(2))),
                hasFreshBeat = noBeats,
                outboxRelaysFor = { if (it == key(1)) setOf(relay(1)) else emptySet() },
                now = now,
            )

        assertEquals(setOf(key(1)), plan.asked)
        assertEquals(setOf(key(2)), plan.withoutRelay)
        assertTrue(plan.rounds.none { round -> round.values.flatten().any { it.authors!!.contains(key(2)) } })
    }

    @Test
    fun atMostTwelveRelaysRankedByCoverage() {
        // Each key on a relay of its own, and keys 1 to 5 also on relay 99, which covers the most.
        val plan =
            dvmReplyProbePlan(
                announcements = (1..20).map { announcement(key(it)) },
                hasFreshBeat = noBeats,
                outboxRelaysFor = { k -> if (k.toInt(16) <= 5) setOf(relay(k.toInt(16)), relay(99)) else setOf(relay(k.toInt(16))) },
                now = now,
            )

        val relays =
            plan.rounds
                .single()
                .keys
                .toList()
        assertEquals(12, relays.size)
        assertEquals(relay(99), relays.first(), "the relay that covers the most keys comes first")
        assertEquals(20, plan.asked.size + plan.beyondRelayCap.size)
        assertTrue(plan.beyondRelayCap.isNotEmpty())
    }

    @Test
    fun aRelayThatBecomesKnownGetsOnlyTheKeysNotAskedThereInTheInterval() {
        // Pass 1 at open: keys 1 and 2 are known on relay 1 only, and are asked there.
        val log = DvmAskLog(intervalSeconds = 300)
        val first =
            dvmReplyProbePlan(
                announcements = listOf(announcement(key(1)), announcement(key(2))),
                hasFreshBeat = noBeats,
                outboxRelaysFor = { setOf(relay(1)) },
                now = now,
                askedRecently = { r, k -> log.wasAskedRecently(r, k, now) },
            )
        first.rounds.forEach { log.record(it, now) }

        // 40 s later key 3's announcement arrived, and key 1's relay list added relay 2.
        val later = now + 40
        val second =
            dvmReplyProbePlan(
                announcements = listOf(announcement(key(1)), announcement(key(2)), announcement(key(3))),
                hasFreshBeat = noBeats,
                outboxRelaysFor = { if (it == key(1)) setOf(relay(1), relay(2)) else setOf(relay(1)) },
                now = later,
                askedRecently = { r, k -> log.wasAskedRecently(r, k, later) },
            )

        val askedOn = second.rounds.single().mapValues { (_, filters) -> filters.map { it.authors!!.single() } }
        assertEquals(listOf(key(3)), askedOn[relay(1)], "relay 1: only the new key")
        assertEquals(listOf(key(1)), askedOn[relay(2)], "relay 2 is new for key 1")
        assertEquals(setOf(key(2)), second.askedRecently, "key 2 was asked on its only relay")
    }

    @Test
    fun aKeyAskedAndUnansweredIsNotAskedAgainUntilTheIntervalHasPassed() {
        val log = DvmAskLog(intervalSeconds = 300)
        val plan = { at: Long ->
            dvmReplyProbePlan(
                announcements = listOf(announcement(key(1))),
                hasFreshBeat = noBeats,
                outboxRelaysFor = { setOf(relay(1)) },
                now = at,
                askedRecently = { r, k -> log.wasAskedRecently(r, k, at) },
            )
        }
        plan(now).rounds.forEach { log.record(it, now) }

        assertTrue(plan(now + 1).rounds.isEmpty(), "asked a second ago")
        assertTrue(plan(now + 299).rounds.isEmpty(), "still inside the interval")
        assertEquals(setOf(key(1)), plan(now + 300).asked, "due again after a full interval")
    }

    @Test
    fun aChangeThatAddsNoAskableKeySendsNothing() {
        val announcements = listOf(announcement(key(1)), announcement(key(2)))
        val plan =
            dvmReplyProbePlan(
                announcements = announcements,
                hasFreshBeat = noBeats,
                outboxRelaysFor = { setOf(relay(1)) },
                now = now,
                askedRecently = { _, _ -> true },
            )

        assertTrue(plan.rounds.isEmpty())
        assertTrue(plan.asked.isEmpty())
        assertEquals(setOf(key(1), key(2)), plan.askedRecently)
        assertTrue(plan.beyondRelayCap.isEmpty(), "asked recently is not the relay cap")
    }

    @Test
    fun equalInputGivesEqualRounds() {
        val announcements = (1..23).map { announcement(key(it)) }
        val outboxes: (HexKey) -> Set<NormalizedRelayUrl> = { k -> setOf(relay(k.toInt(16) % 4), relay(9)) }

        val first = dvmReplyProbePlan(announcements, noBeats, outboxes, now)
        val second = dvmReplyProbePlan(announcements.reversed(), noBeats, outboxes, now)

        assertEquals(first.json(), second.json())
        assertEquals(first.rounds.map { it.keys.toList() }, second.rounds.map { it.keys.toList() })
    }
}
