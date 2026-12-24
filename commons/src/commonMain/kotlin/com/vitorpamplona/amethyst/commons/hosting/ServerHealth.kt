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

import com.vitorpamplona.amethyst.commons.relayManagement.Nip86Executor
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip86RelayManagement.Nip86Client
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * One of geode's health samples (`geode/…/personal/PersonalHealth.kt`): the machine's memory and
 * load, geode's heap and garbage collection over the [span] seconds before [at], the data's disk.
 * Bytes and unix seconds; null for what the server couldn't read.
 */
data class HealthSample(
    val at: Long,
    val span: Long,
    val cores: Int?,
    val load5: Double?,
    val memTotal: Long?,
    val memAvailable: Long?,
    val swapTotal: Long?,
    val swapFree: Long?,
    val heapUsed: Long?,
    val heapMax: Long?,
    val gcMs: Long?,
    val diskFree: Long?,
    val diskTotal: Long?,
) {
    /** Share of the machine's memory in use, 0 to 1. */
    val memoryUsed: Double? get() = if (memTotal != null && memAvailable != null && memTotal > 0) 1.0 - memAvailable.toDouble() / memTotal else null

    /** Share of the time geode spent collecting garbage, 0 to 1: high when its heap is too small. */
    val gcShare: Double? get() = if (gcMs != null && span > 0) gcMs / (span * 1000.0) else null

    companion object {
        fun parse(json: JsonObject): HealthSample? {
            val at = json.long("at") ?: return null
            return HealthSample(
                at = at,
                span = json.long("span") ?: 0,
                cores = json.long("cores")?.toInt(),
                load5 = json.double("load5"),
                memTotal = json.long("mem_total"),
                memAvailable = json.long("mem_available"),
                swapTotal = json.long("swap_total"),
                swapFree = json.long("swap_free"),
                heapUsed = json.long("heap_used"),
                heapMax = json.long("heap_max"),
                gcMs = json.long("gc_ms"),
                diskFree = json.long("disk_free"),
                diskTotal = json.long("disk_total"),
            )
        }
    }
}

/** What geode's owner-only `health` method answers: samples and events since a time, oldest first. */
data class ServerHealth(
    val samples: List<HealthSample>,
    /** `started`, and `died` dated by the last heartbeat of a run that never shut down. */
    val events: List<Event>,
) {
    data class Event(
        val at: Long,
        val kind: String,
    )

    val deaths: List<Long> get() = events.filter { it.kind == DIED }.map { it.at }

    companion object {
        const val METHOD = "health"
        const val DIED = "died"

        fun parse(json: JsonObject): ServerHealth =
            ServerHealth(
                samples = (json["samples"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(HealthSample::parse) },
                events =
                    (json["events"] as? JsonArray).orEmpty().mapNotNull { e ->
                        val obj = e as? JsonObject ?: return@mapNotNull null
                        val at = obj.long("at") ?: return@mapNotNull null
                        Event(at, (obj["event"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null)
                    },
            )

        /** The samples and events since [since] (unix seconds), read as [signer], who must be the owner. */
        suspend fun fetch(
            executor: Nip86Executor,
            inbox: NormalizedRelayUrl,
            signer: NostrSigner,
            since: Long,
        ): Result<ServerHealth> {
            val response = executor.execute(Nip86Client(inbox, signer), Nip86Request(METHOD, JsonArray(listOf(JsonPrimitive(since)))))
            val result = response.result as? JsonObject
            return if (response.error != null || result == null) {
                Result.failure(IllegalStateException(response.error ?: "no health"))
            } else {
                Result.success(parse(result))
            }
        }
    }
}

/**
 * Something wrong with the owner's server, from [since] to [last] (unix seconds), that the app
 * tells them about until it clears or they dismiss it ([PersonalServerWatch]).
 */
@Serializable
data class ServerAlert(
    val kind: Kind,
    val since: Long,
    val last: Long,
    /** For [Kind.TRANSFER], in bytes: what the host counted, what the period includes, and where the pace takes it by the period's end. */
    val usedBytes: Long? = null,
    val includedBytes: Long? = null,
    val projectedBytes: Long? = null,
    /** The host's units for those ([TransferUsage.binaryUnits]). */
    val binaryUnits: Boolean = false,
) {
    @Serializable
    enum class Kind {
        /** The machine ran short of memory, or geode spent its time collecting garbage. */
        MEMORY,

        /** More work than the processors keep up with. */
        CPU,

        /** geode stopped without shutting down: the host's out-of-memory killer, most often. */
        CRASHED,

        /** The data's disk is almost full. */
        DISK,

        /** The app couldn't reach the server while it reached other relays. */
        UNREACHABLE,

        /** The last image update didn't take; the server went back to the version before. */
        UPDATE_FAILED,

        /** The host counted most of the month's data transfer, or the pace runs past it: past it the host bills extra. */
        TRANSFER,
        ;

        /** A bigger size is the fix: more memory, more processors, more transfer. */
        val needsBiggerSize: Boolean get() = this == MEMORY || this == CPU || this == CRASHED || this == TRANSFER

        /** Clears on its own once the server is fine again; the others stay until dismissed. */
        val isCondition: Boolean get() = this == DISK || this == UNREACHABLE || this == TRANSFER
    }
}

/**
 * When the app calls something wrong: the policy over geode's samples, which only record. A
 * problem has to last ([MEMORY_SECONDS], [CPU_SECONDS]) before it counts, so one busy minute
 * doesn't bother anyone.
 */
object ServerHealthRules {
    /** Under this share of the machine's memory available. */
    const val LOW_MEMORY = 0.10

    /** Over this share of the time collecting garbage: geode's heap is too small for its data. */
    const val HIGH_GC = 0.10

    /** A five-minute load over this many times the processors. */
    const val HIGH_LOAD = 1.5

    const val MEMORY_SECONDS = 15 * 60L
    const val CPU_SECONDS = 30 * 60L

    fun memoryShort(sample: HealthSample): Boolean = (sample.memoryUsed?.let { it > 1 - LOW_MEMORY } ?: false) || (sample.gcShare?.let { it > HIGH_GC } ?: false)

    fun overloaded(sample: HealthSample): Boolean {
        val cores = sample.cores ?: return false
        val load = sample.load5 ?: return false
        return cores > 0 && load > cores * HIGH_LOAD
    }

    /** The incidents in [health]: each run of samples that stayed bad long enough, and each death. */
    fun incidents(health: ServerHealth): List<ServerAlert> =
        sustained(health.samples, ServerAlert.Kind.MEMORY, MEMORY_SECONDS, ::memoryShort) +
            sustained(health.samples, ServerAlert.Kind.CPU, CPU_SECONDS, ::overloaded) +
            health.deaths.map { ServerAlert(ServerAlert.Kind.CRASHED, it, it) }

    private fun sustained(
        samples: List<HealthSample>,
        kind: ServerAlert.Kind,
        minSeconds: Long,
        bad: (HealthSample) -> Boolean,
    ): List<ServerAlert> {
        val found = ArrayList<ServerAlert>()
        var start: HealthSample? = null
        var last: HealthSample? = null
        var seconds = 0L

        fun close() {
            val s = start
            val l = last
            if (s != null && l != null && seconds >= minSeconds) found += ServerAlert(kind, s.at - s.span, l.at)
            start = null
            last = null
            seconds = 0
        }
        samples.forEach { sample ->
            if (bad(sample)) {
                if (start == null) start = sample
                last = sample
                seconds += sample.span
            } else {
                close()
            }
        }
        close()
        return found
    }
}

private fun JsonObject?.long(key: String): Long? = (this?.get(key) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong()

private fun JsonObject?.double(key: String): Double? = (this?.get(key) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
