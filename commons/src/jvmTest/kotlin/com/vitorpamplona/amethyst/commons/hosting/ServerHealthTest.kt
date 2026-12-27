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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServerHealthTest {
    private val gb = 1024L * 1024 * 1024

    private fun sample(
        at: Long,
        availableGb: Double = 1.5,
        load5: Double = 0.3,
        gcMs: Long = 0,
        span: Long = 300,
    ) = HealthSample(at, span, 2, load5, 2 * gb, (availableGb * gb).toLong(), gb, gb, 100, 1000, gcMs, 10 * gb, 20 * gb)

    private fun run(
        from: Long,
        count: Int,
        make: (Long) -> HealthSample,
    ) = (1..count).map { make(from + it * 300L) }

    @Test
    fun aProblemHasToLastBeforeItCounts() {
        val start = 1_000_000L
        val short = run(start, 2) { sample(it, availableGb = 0.1) } + run(start + 600, 4) { sample(it) }
        assertTrue(ServerHealthRules.incidents(ServerHealth(short, emptyList())).isEmpty(), "ten minutes is a blip")

        val long = run(start, 3) { sample(it, availableGb = 0.1) } + run(start + 900, 2) { sample(it) }
        assertEquals(listOf(ServerAlert(ServerAlert.Kind.MEMORY, start, start + 900)), ServerHealthRules.incidents(ServerHealth(long, emptyList())))

        // Collecting garbage most of the time is short of memory too, for geode.
        val gc = run(start, 3) { sample(it, gcMs = 60_000) }
        assertEquals(listOf(ServerAlert.Kind.MEMORY), ServerHealthRules.incidents(ServerHealth(gc, emptyList())).map { it.kind })

        // Load over one and a half times the processors, for half an hour.
        val busy = run(start, 5) { sample(it, load5 = 4.0) }
        assertTrue(ServerHealthRules.incidents(ServerHealth(busy, emptyList())).isEmpty())
        val overloaded = run(start, 6) { sample(it, load5 = 4.0) }
        assertEquals(listOf(ServerAlert.Kind.CPU), ServerHealthRules.incidents(ServerHealth(overloaded, emptyList())).map { it.kind })

        val died = ServerHealth(emptyList(), listOf(ServerHealth.Event(start, "started"), ServerHealth.Event(start + 50, "died")))
        assertEquals(listOf(ServerAlert(ServerAlert.Kind.CRASHED, start + 50, start + 50)), ServerHealthRules.incidents(died))
    }

    private val owner = "a".repeat(64)
    private var clock = 2_000_000L
    private var answers = true
    private var online = true
    private var status = PersonalServerStatus.parse(buildJsonObject { })
    private var health = ServerHealth(emptyList(), emptyList())
    private val asked = mutableListOf<Long>()

    private suspend fun watch(
        vault: InMemoryVault,
        createdAt: Long = 1,
        firstDelayMs: Long = PersonalServerWatch.FIRST_DELAY_MS,
    ): PersonalServerWatch {
        val secrets = HostingSecrets(vault)
        if (secrets.record(owner) == null) {
            val deployment = Deployment("digitalocean", "1", "s", "fra1", "geode-personal", "1", 600, "USD", createdAt, "203.0.113.7")
            secrets.saveRecord(owner, DeploymentRecord(deployment, 1))
        }
        return PersonalServerWatch(
            owner = owner,
            secrets = secrets,
            sync = DeploymentSync.None,
            fetchStatus = { if (answers) Result.success(status) else Result.failure(IllegalStateException("timeout")) },
            fetchHealth = { _, since ->
                asked += since
                Result.success(ServerHealth(health.samples.filter { it.at >= since }, health.events.filter { it.at >= since }))
            },
            canCheck = { true },
            deviceOnline = { online },
            firstDelayMs = firstDelayMs,
            now = { clock },
        )
    }

    @Test
    fun aDomainKeepsTheSavedAlertsAndWhatWasDismissed() =
        runTest {
            val vault = InMemoryVault()
            val watch = watch(vault)
            val crunch = clock - 3000
            health = ServerHealth(run(crunch, 4) { sample(it, availableGb = 0.1) }, emptyList())
            watch.check()
            watch.dismiss(watch.alerts.value.single())

            // The server goes on its domain: what the owner dismissed stays dismissed.
            val secrets = HostingSecrets(vault)
            secrets.saveRecord(owner, DeploymentRecord(secrets.deployment(owner)!!.copy(domain = "relay.example.com"), 2))
            clock += 1800
            watch.check()
            assertTrue(watch.alerts.value.isEmpty(), "a dismissed incident stays dismissed")

            // A new incident on the domain, then the app starts again: it shows before the first look.
            health = ServerHealth(health.samples, listOf(ServerHealth.Event(clock - 600, "started"), ServerHealth.Event(clock - 500, "died")))
            watch.check()
            assertEquals(listOf(ServerAlert.Kind.CRASHED), watch.alerts.value.map { it.kind })
            val restarted = watch(vault, firstDelayMs = 3_600_000)
            backgroundScope.launch { restarted.run() }
            // Storage is read on the IO dispatcher: wait in real time.
            val shown = withContext(Dispatchers.Default) { withTimeout(10_000) { restarted.alerts.first { it.isNotEmpty() } } }
            assertEquals(listOf(ServerAlert.Kind.CRASHED), shown.map { it.kind })
        }

    @Test
    fun anIncidentShowsUntilDismissedAndOnlyANewOneComesBack() =
        runTest {
            val vault = InMemoryVault()
            val watch = watch(vault)
            val crunch = clock - 4 * 3600
            health = ServerHealth(run(crunch, 4) { sample(it, availableGb = 0.05) } + run(crunch + 1200, 10) { sample(it) }, emptyList())
            watch.check()
            assertEquals(listOf(ServerAlert(ServerAlert.Kind.MEMORY, crunch, crunch + 1200)), watch.alerts.value)
            assertEquals(clock - PersonalServerWatch.FIRST_LOOK_SECONDS, asked.last(), "the first look goes a day back")

            watch.dismiss(watch.alerts.value.single())
            assertTrue(watch.alerts.value.isEmpty())

            // The next look overlaps the last one and sees the same crunch: still dismissed.
            clock += 1800
            watch.check()
            assertEquals(clock - 1800 - PersonalServerWatch.OVERLAP_SECONDS, asked.last())
            health = ServerHealth(health.samples + run(clock - 4 * 3600, 1) { sample(it) }, emptyList())
            watch.check()
            assertTrue(watch.alerts.value.isEmpty())

            // A new one, and a crash, show again, the crash first; a restart of the app keeps them.
            val second = clock - 1200
            health = ServerHealth(run(second - 900, 4) { sample(it, availableGb = 0.05) }, listOf(ServerHealth.Event(second, "died")))
            watch.check()
            assertEquals(listOf(ServerAlert.Kind.CRASHED, ServerAlert.Kind.MEMORY), watch.alerts.value.map { it.kind })
            assertEquals(
                listOf(ServerAlert.Kind.CRASHED, ServerAlert.Kind.MEMORY),
                HostingSecrets(vault)
                    .watchState(owner)!!
                    .alerts
                    .sortedBy { PersonalServerWatch.ORDER.indexOf(it.kind) }
                    .map { it.kind },
            )

            // A bigger size fixes both; what came before no longer counts.
            watch.fixed(setOf(ServerAlert.Kind.MEMORY, ServerAlert.Kind.CRASHED, ServerAlert.Kind.CPU))
            assertTrue(watch.alerts.value.isEmpty())
            clock += 60
            watch.check()
            assertTrue(watch.alerts.value.isEmpty())
        }

    @Test
    fun downOnlyAfterTwoFailedLooksWhileTheDeviceIsOnline() =
        runTest {
            val watch = watch(InMemoryVault())
            answers = false
            online = false
            watch.check()
            clock += 1800
            watch.check()
            assertTrue(watch.alerts.value.isEmpty(), "an offline device says nothing about the server")

            online = true
            val down = clock
            watch.check()
            assertTrue(watch.alerts.value.isEmpty(), "one missed answer is a blip")
            clock += 300
            watch.check()
            assertTrue(watch.alerts.value.isEmpty(), "two, five minutes apart, still are")
            clock += 600
            watch.check()
            assertEquals(listOf(ServerAlert.Kind.UNREACHABLE), watch.alerts.value.map { it.kind })
            assertEquals(
                down,
                watch.alerts.value
                    .single()
                    .since,
            )

            answers = true
            clock += 300
            watch.check()
            assertTrue(watch.alerts.value.isEmpty(), "it answers again")
        }

    @Test
    fun aNewServerIsNotDownWhileItSetsUp() =
        runTest {
            val watch = watch(InMemoryVault(), createdAt = clock - 600)
            answers = false
            repeat(3) {
                watch.check()
                clock += 300
            }
            assertTrue(watch.alerts.value.isEmpty())
        }

    @Test
    fun aFullDiskShowsWhileItLastsAndADismissalEndsWithIt() =
        runTest {
            val watch = watch(InMemoryVault())
            val low = PersonalServerStatus.parse(Json.parseToJsonElement("""{"disk":{"free":1000,"total":100000000000}}""") as JsonObject)
            val fine = PersonalServerStatus.parse(Json.parseToJsonElement("""{"disk":{"free":90000000000,"total":100000000000}}""") as JsonObject)
            status = low
            watch.check()
            assertEquals(listOf(ServerAlert.Kind.DISK), watch.alerts.value.map { it.kind })
            watch.dismiss(watch.alerts.value.single())
            clock += 1800
            watch.check()
            assertTrue(watch.alerts.value.isEmpty(), "dismissed while it lasts")
            status = fine
            clock += 1800
            watch.check()
            status = low
            clock += 1800
            watch.check()
            assertEquals(listOf(ServerAlert.Kind.DISK), watch.alerts.value.map { it.kind }, "full again is news")
        }

    @Test
    fun aFailedUpdateShowsOnce() =
        runTest {
            val watch = watch(InMemoryVault())
            status =
                PersonalServerStatus.parse(
                    Json.parseToJsonElement("""{"update":{"current":"sha256:a","wanted":"sha256:b","result":{"state":"rolledback","digest":"sha256:b","at":1999000,"reason":"health check"}}}""") as JsonObject,
                )
            watch.check()
            assertEquals(listOf(ServerAlert(ServerAlert.Kind.UPDATE_FAILED, 1_999_000, 1_999_000)), watch.alerts.value)
            watch.dismiss(watch.alerts.value.single())
            clock += 1800
            watch.check()
            assertTrue(watch.alerts.value.isEmpty())
        }
}
