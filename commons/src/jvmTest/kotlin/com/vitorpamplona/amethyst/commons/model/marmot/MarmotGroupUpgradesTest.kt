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
package com.vitorpamplona.amethyst.commons.model.marmot

import com.vitorpamplona.marmot.appComponents.CurrentProfileGroupFactory
import com.vitorpamplona.marmot.appComponents.GroupProfileV1
import com.vitorpamplona.marmot.client.InMemoryMlsGroupStateStore
import com.vitorpamplona.marmot.client.MarmotIngestResult
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.client.MarmotPublisher
import com.vitorpamplona.marmot.client.ingest
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * [MarmotGroupUpgrades.step] as `amy marmot group upgrade` runs it: one step per run, a sync in
 * between, no upgrade timer and no convergence settler, against a member that keeps MDK's
 * answer jitter and sends what it owes on its next run ([com.vitorpamplona.marmot.features.groupReInit.MarmotGroupReInit.sendOwed]).
 */
class MarmotGroupUpgradesTest {
    private val g = "5".repeat(64)
    private val bus = mutableListOf<Event>()

    private inner class Member {
        val published = mutableListOf<Event>()
        val manager =
            MarmotManager(
                NostrSignerInternal(KeyPair()),
                InMemoryMlsGroupStateStore(),
                publisher =
                    MarmotPublisher { event, _ ->
                        published.add(event)
                        bus.add(event)
                        true
                    },
                supportedComponents = CurrentProfileGroupFactory.SUPPORTED_COMPONENTS,
            ).also { it.supportedCiphersuites = listOf(1, MlsCiphersuite.PQ.id) }
        private var seen = 0

        suspend fun sync(): List<MarmotIngestResult> {
            val fresh = bus.drop(seen).filter { it !in published }
            seen = bus.size
            return fresh.map { manager.ingest(it) }
        }
    }

    @Test
    fun anAdminStepCarriesTheReInitToASuccessorWithoutATimer() =
        runBlocking<Unit> {
            val admin = Member()
            val member = Member()
            admin.manager.createCurrentProfileGroup(g, listOf("wss://relay.invalid"), GroupProfileV1("chat", ""))
            val kp = member.manager.generateKeyPackageEvent(relays = emptyList())
            val (_, welcome) = admin.manager.addMember(g, kp, emptyList())
            assertIs<MarmotIngestResult.JoinedGroup>(member.manager.ingest(welcome!!.giftWrapEvent))
            admin.sync()

            val welcomes = mutableListOf<Event>()
            val now = TimeUtils.now()

            suspend fun step(at: Long) = MarmotGroupUpgrades.step(admin.manager, g, { welcomes.add(it.giftWrapEvent) }, at)

            assertNull(step(now), "the first step asks for offers")
            member.sync()
            // MDK's jitter: the member's offer waits 5-60 s, past the run that read the request.
            assertEquals(0, member.published.size)
            assertEquals(1, member.manager.reInit.sendOwed(now + 61))
            admin.sync()
            assertNull(step(now + 62), "the second step commits the ReInit")
            member.sync()
            // What amy's sync does after a catch-up: carry the ReInit's convergence pass to its end.
            member.manager.driveConvergenceToSettlement()
            val successor = assertNotNull(step(now + 63), "the third step settles the commit and creates the successor")
            assertEquals(1, welcomes.size)
            assertIs<MarmotIngestResult.JoinedGroup>(member.manager.ingest(welcomes.single()))
            assertEquals(successor, member.manager.reInit.successorOf(g))
        }
}
