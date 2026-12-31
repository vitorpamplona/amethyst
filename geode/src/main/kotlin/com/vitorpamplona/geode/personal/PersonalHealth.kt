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

import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.lang.management.ManagementFactory
import kotlin.math.abs
import kotlin.math.floor

/**
 * The server's health over time, so an owner who looks once a day still sees the crunch at 3 a.m.:
 * every [intervalSeconds] a sample of the machine (memory and swap from `/proc/meminfo`, load from
 * `/proc/loadavg`; both describe the whole host even inside a container, so where the container
 * has limits of its own, [ContainerLimits] stands in for them), of geode (heap, time spent
 * collecting garbage since the last sample) and of the data's disk; and the events in between:
 * `started`, and `died` when the last run ended without shutting down (the host's out-of-memory
 * killer, a crash), dated by its last heartbeat. Kept for [keepSeconds] in `health.log`, one JSON
 * line each, in `data_dir`; the owner-only `health` method reads it. It only records: what counts
 * as too little memory is the app's call.
 */
class PersonalHealth(
    private val dataDir: File?,
    private val proc: File = File("/proc"),
    cgroup: File = File("/sys/fs/cgroup"),
    private val intervalSeconds: Long = INTERVAL_SECONDS,
    private val keepSeconds: Long = KEEP_SECONDS,
    private val now: () -> Long = TimeUtils::now,
) {
    private val limits = ContainerLimits(cgroup)
    private val log = dataDir?.let { File(it, LOG_FILE) }
    private val marker = dataDir?.let { File(it, MARKER_FILE) }

    // Without a data_dir (tests), the lines live here only.
    private val memory = ArrayList<String>()
    private var lastSampleAt: Long? = null
    private var lastGcMs: Long = gcMs()
    private var job: Job? = null

    @Volatile
    var latest: JsonObject? = null
        private set

    /** Notes how the last run ended and this one started, then samples every [intervalSeconds]. */
    fun start(scope: CoroutineScope) {
        val previousBeat =
            marker
                ?.takeIf { it.isFile }
                ?.readText()
                ?.trim()
                ?.toLongOrNull()
        if (previousBeat != null) append(event(previousBeat, DIED))
        val started = now()
        append(event(started, STARTED))
        lastSampleAt = started
        lastGcMs = gcMs()
        beat()
        job =
            scope.launch {
                while (isActive) {
                    delay(intervalSeconds * 1000)
                    try {
                        sample()
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w(TAG, "Could not sample the server's health", e)
                    }
                }
            }
    }

    /** One sample now: the machine, geode, the disk. Appended to the log and kept as [latest]. */
    fun sample(): JsonObject {
        val at = now()
        val meminfo = readMeminfo()
        val container = limits.memory()?.takeIf { it.limit < (meminfo["MemTotal"] ?: Long.MAX_VALUE) }
        // Under a processor limit the host's load is the neighbours' work, not ours.
        val load = if (limits.hasCpuLimit()) null else runCatching { File(proc, "loadavg").readText().trim().split(' ') }.getOrNull()
        val runtime = Runtime.getRuntime()
        val gc = gcMs()
        val sample =
            buildJsonObject {
                put("at", at)
                put("span", at - (lastSampleAt ?: (at - intervalSeconds)))
                put("cores", runtime.availableProcessors())
                put("load1", load?.getOrNull(0)?.toDoubleOrNull())
                put("load5", load?.getOrNull(1)?.toDoubleOrNull())
                put("mem_total", container?.limit ?: meminfo["MemTotal"])
                put("mem_available", container?.available ?: meminfo["MemAvailable"])
                // The host's swap, which a container with its own memory limit may not get.
                put("swap_total", if (container == null) meminfo["SwapTotal"] else null)
                put("swap_free", if (container == null) meminfo["SwapFree"] else null)
                put("heap_used", runtime.totalMemory() - runtime.freeMemory())
                put("heap_max", runtime.maxMemory())
                put("gc_ms", (gc - lastGcMs).coerceAtLeast(0))
                if (dataDir != null) {
                    put("disk_free", dataDir.usableSpace)
                    put("disk_total", dataDir.totalSpace)
                }
            }
        lastSampleAt = at
        lastGcMs = gc
        latest = sample
        append(sample)
        beat()
        return sample
    }

    /** A clean stop: the next start finds no marker, so it reports no death. */
    fun stop() {
        job?.cancel()
        if (marker != null && !marker.delete() && marker.exists()) Log.w(TAG) { "could not delete $marker" }
    }

    /**
     * `[since?]` (unix seconds, default a day ago) → `{samples: [...], events: [...]}`, oldest
     * first. More than [MAX_SAMPLES] samples come back merged into that many, each the worst of
     * the ones it covers, so a long look stays small and still shows the peaks.
     */
    fun read(params: JsonArray): JsonElement {
        val since = params.firstOrNull()?.jsonPrimitive?.longOrNull ?: (now() - DAY_SECONDS)
        val samples = ArrayList<JsonObject>()
        val events = ArrayList<JsonObject>()
        lines().forEach { line ->
            val obj = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@forEach
            if ((obj["at"]?.jsonPrimitive?.longOrNull ?: 0) < since) return@forEach
            if (obj["event"] != null) events += obj else samples += obj
        }
        return buildJsonObject {
            put("interval", intervalSeconds)
            put("samples", JsonArray(merge(samples, MAX_SAMPLES)))
            put("events", JsonArray(events))
        }
    }

    private fun event(
        at: Long,
        kind: String,
    ) = buildJsonObject {
        put("at", at)
        put("event", kind)
    }

    private fun beat() {
        val m = marker ?: return
        try {
            m.writeText(now().toString())
        } catch (e: Exception) {
            Log.w(TAG, "Could not write $m", e)
        }
    }

    @Synchronized
    private fun append(obj: JsonObject) {
        val line = obj.toString()
        val file = log
        if (file == null) {
            memory += line
            prune(memory)
            return
        }
        try {
            file.appendText(line + "\n")
            // Rewritten only once it holds a tenth more than it keeps.
            val all = file.readLines()
            if (all.size > MAX_LINES + MAX_LINES / 10) {
                val kept = ArrayList(all)
                prune(kept)
                val tmp = File(file.parentFile, "$LOG_FILE.tmp")
                tmp.writeText(kept.joinToString("\n", postfix = "\n"))
                if (!tmp.renameTo(file)) Log.w(TAG) { "could not replace $file" }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not write $file", e)
        }
    }

    private fun prune(lines: MutableList<String>) {
        val oldest = now() - keepSeconds
        lines.removeAll { line ->
            val at =
                runCatching {
                    Json
                        .parseToJsonElement(line)
                        .jsonObject["at"]
                        ?.jsonPrimitive
                        ?.longOrNull
                }.getOrNull()
            at == null || at < oldest
        }
        while (lines.size > MAX_LINES) lines.removeAt(0)
    }

    @Synchronized
    private fun lines(): List<String> = log?.takeIf { it.isFile }?.readLines() ?: memory.toList()

    private fun readMeminfo(): Map<String, Long> =
        runCatching {
            File(proc, "meminfo")
                .readLines()
                .mapNotNull { line ->
                    val name = line.substringBefore(':')
                    val kb =
                        line
                            .substringAfter(':')
                            .trim()
                            .substringBefore(' ')
                            .toLongOrNull() ?: return@mapNotNull null
                    name to kb * 1024
                }.toMap()
        }.getOrDefault(emptyMap())

    companion object {
        const val METHOD = "health"
        const val LOG_FILE = "health.log"
        const val MARKER_FILE = "health.running"
        const val STARTED = "started"
        const val DIED = "died"
        const val INTERVAL_SECONDS = 5 * 60L
        const val KEEP_SECONDS = 7 * 24 * 60 * 60L
        const val DAY_SECONDS = 24 * 60 * 60L

        /** A week of samples every five minutes, and room for the events. */
        const val MAX_LINES = 2_200
        const val MAX_SAMPLES = 300
        private const val TAG = "PersonalHealth"

        private fun gcMs(): Long = ManagementFactory.getGarbageCollectorMXBeans().sumOf { it.collectionTime.coerceAtLeast(0) }

        /** Larger is worse for these; the rest of the fields take the smallest. */
        private val WORST_IS_MAX = setOf("load1", "load5", "heap_used", "mem_total", "swap_total", "heap_max", "disk_total", "cores")
        private val SUMMED = setOf("span", "gc_ms")

        /** [samples] in at most [max] groups of neighbours, each the worst of its group, dated by its last. */
        internal fun merge(
            samples: List<JsonObject>,
            max: Int,
        ): List<JsonObject> {
            if (samples.size <= max) return samples
            val size = (samples.size + max - 1) / max
            return samples.chunked(size).map { group ->
                val keys = group.flatMap { it.keys }.toSet()
                JsonObject(
                    keys.associateWith { key ->
                        val values = group.mapNotNull { it[key]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() }
                        when {
                            values.isEmpty() -> JsonNull
                            key == "at" -> group.last()[key]!!
                            key in SUMMED -> number(values.sum())
                            key in WORST_IS_MAX -> number(values.max())
                            else -> number(values.min())
                        }
                    },
                )
            }
        }

        private fun number(value: Double): JsonElement = if (value == floor(value) && abs(value) < 1e15) JsonPrimitive(value.toLong()) else JsonPrimitive(value)
    }
}
