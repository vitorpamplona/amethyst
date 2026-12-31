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
package com.vitorpamplona.geode.personal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PersonalHealthTest {
    private val dir = Files.createTempDirectory("health").toFile()
    private val proc = File(dir, "proc").apply { mkdirs() }
    private val cgroup = File(dir, "cgroup").apply { mkdirs() }
    private val data = File(dir, "data").apply { mkdirs() }
    private var clock = 1_000_000L
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    init {
        machine(availableKb = 1_500_000, load = "0.50 0.40 0.30")
    }

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun machine(
        availableKb: Long,
        load: String,
    ) {
        File(proc, "meminfo").writeText("MemTotal:        2000000 kB\nMemFree:          100000 kB\nMemAvailable:    $availableKb kB\nSwapTotal:       1000000 kB\nSwapFree:         900000 kB\n")
        File(proc, "loadavg").writeText("$load 1/123 4567\n")
    }

    private fun health() = PersonalHealth(data, proc, cgroup, intervalSeconds = 3_600, now = { clock })

    private fun JsonObject.events() = this["events"]!!.jsonArray.map { it.jsonObject["event"]!!.jsonPrimitive.content to it.jsonObject["at"]!!.jsonPrimitive.long }

    private fun JsonObject.samples() = this["samples"]!!.jsonArray.map { it.jsonObject }

    @Test
    fun aRunThatEndedWithoutStoppingIsADeathAtItsLastBeat() {
        val first = health()
        first.start(scope)
        clock += 300
        first.sample()
        val lastBeat = clock
        // Killed: no stop(), so the marker stays.
        clock += 600
        val second = health()
        second.start(scope)
        val seen = second.read(JsonArray(listOf(JsonPrimitive(0)))).jsonObject
        assertEquals(listOf("started" to 1_000_000L, "died" to lastBeat, "started" to clock), seen.events())

        // A clean stop leaves nothing to report the next time.
        second.stop()
        assertFalse(File(data, PersonalHealth.MARKER_FILE).exists())
        clock += 60
        val third = health()
        third.start(scope)
        assertEquals(
            listOf("started", "died", "started", "started"),
            third
                .read(JsonArray(listOf(JsonPrimitive(0))))
                .jsonObject
                .events()
                .map { it.first },
        )
    }

    @Test
    fun aSampleReadsTheMachineAndGeode() {
        val health = health()
        health.start(scope)
        clock += 300
        val sample = health.sample()
        assertEquals(2_000_000L * 1024, sample["mem_total"]!!.jsonPrimitive.long)
        assertEquals(1_500_000L * 1024, sample["mem_available"]!!.jsonPrimitive.long)
        assertEquals(900_000L * 1024, sample["swap_free"]!!.jsonPrimitive.long)
        assertEquals("0.4", sample["load5"]!!.jsonPrimitive.content)
        assertEquals(300L, sample["span"]!!.jsonPrimitive.long)
        assertTrue(sample["heap_max"]!!.jsonPrimitive.long > 0)
        assertTrue(sample["disk_total"]!!.jsonPrimitive.long > 0)
        assertEquals(sample, health.latest)
    }

    @Test
    fun aContainerWithItsOwnLimitsReportsThemAndNotTheHost() {
        File(cgroup, "memory.max").writeText("1073741824\n")
        File(cgroup, "memory.current").writeText("900000000\n")
        File(cgroup, "memory.stat").writeText("anon 500000000\nfile 400000000\ninactive_file 300000000\nactive_file 50000000\n")
        File(cgroup, "cpu.max").writeText("50000 100000\n")
        val sample = health().sample()
        assertEquals(1_073_741_824L, sample["mem_total"]!!.jsonPrimitive.long)
        assertEquals(523_741_824L, sample["mem_available"]!!.jsonPrimitive.long)
        // The host's swap and load say nothing about this container.
        listOf("swap_total", "swap_free", "load1", "load5").forEach { assertEquals(JsonNull, sample[it], it) }
    }

    @Test
    fun aContainerOnTheFirstCgroupVersionReportsItsLimitToo() {
        File(cgroup, "memory").mkdirs()
        File(cgroup, "memory/memory.limit_in_bytes").writeText("536870912\n")
        File(cgroup, "memory/memory.usage_in_bytes").writeText("400000000\n")
        File(cgroup, "memory/memory.stat").writeText("inactive_file 1\ntotal_inactive_file 100000000\ntotal_active_file 0\n")
        File(cgroup, "cpu").mkdirs()
        File(cgroup, "cpu/cpu.cfs_quota_us").writeText("50000\n")
        val sample = health().sample()
        assertEquals(536_870_912L, sample["mem_total"]!!.jsonPrimitive.long)
        assertEquals(236_870_912L, sample["mem_available"]!!.jsonPrimitive.long)
        assertEquals(JsonNull, sample["load5"])
    }

    @Test
    fun aContainerWithoutLimitsReportsTheMachine() {
        // v2 says "max"; v1, a number larger than any machine.
        File(cgroup, "memory.max").writeText("max\n")
        File(cgroup, "memory.current").writeText("900000000\n")
        File(cgroup, "cpu.max").writeText("max 100000\n")
        File(cgroup, "memory").mkdirs()
        File(cgroup, "memory/memory.limit_in_bytes").writeText("9223372036854771712\n")
        File(cgroup, "memory/memory.usage_in_bytes").writeText("900000000\n")
        val sample = health().sample()
        assertEquals(2_000_000L * 1024, sample["mem_total"]!!.jsonPrimitive.long)
        assertEquals(1_500_000L * 1024, sample["mem_available"]!!.jsonPrimitive.long)
        assertEquals("0.4", sample["load5"]!!.jsonPrimitive.content)
    }

    @Test
    fun aLongLookComesBackMergedAndKeepsThePeaks() {
        val health = health()
        health.start(scope)
        repeat(900) { i ->
            clock += 300
            machine(availableKb = if (i == 450) 20_000 else 1_500_000, load = if (i == 451) "9.00 8.00 7.00" else "0.50 0.40 0.30")
            health.sample()
        }
        val all = health.read(JsonArray(listOf(JsonPrimitive(0)))).jsonObject.samples()
        assertEquals(PersonalHealth.MAX_SAMPLES, all.size)
        assertEquals(20_000L * 1024, all.minOf { it["mem_available"]!!.jsonPrimitive.long })
        assertEquals("8", all.maxBy { it["load5"]!!.jsonPrimitive.content.toDouble() }["load5"]!!.jsonPrimitive.content)
        assertEquals(900L * 300, all.sumOf { it["span"]!!.jsonPrimitive.long })

        // A day's look: only the samples since then.
        val day = health.read(JsonArray(emptyList())).jsonObject.samples()
        assertEquals(289, day.size, "a day back, both ends")
    }

    @Test
    fun oldLinesGoAfterAWeek() {
        val health = PersonalHealth(data, proc, cgroup, intervalSeconds = 3_600, keepSeconds = 3_000, now = { clock })
        health.start(scope)
        repeat(PersonalHealth.MAX_LINES + PersonalHealth.MAX_LINES / 10 + 5) {
            clock += 300
            health.sample()
        }
        val lines = File(data, PersonalHealth.LOG_FILE).readLines()
        assertTrue(lines.size <= 20, "${lines.size} lines")
    }
}
