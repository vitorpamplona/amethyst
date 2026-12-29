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
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip86RelayManagement.Nip86Client
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** The addresses one personal server serves, all on one host. */
data class PersonalServerAddresses(
    val host: String,
) {
    val inbox: NormalizedRelayUrl = "wss://$host/".normalizeRelayUrl()
    val dm: NormalizedRelayUrl = "wss://$host/dm".normalizeRelayUrl()
    val private: NormalizedRelayUrl = "wss://$host/private".normalizeRelayUrl()
    val blossom: String = "https://$host/"
}

/**
 * The owner's view of their server, as geode's `stats` NIP-86 method answers it
 * (`geode/plans/2026-12-20-personal-relay.md`, step 8). Sizes in bytes, times in unix seconds;
 * null for a part the server doesn't run.
 */
data class PersonalServerStatus(
    val version: String?,
    val startedAt: Long?,
    val diskFree: Long?,
    val diskTotal: Long?,
    val storeBytes: Map<String, Long>,
    val blobCount: Long?,
    val blobBytes: Long?,
    val follows: Int?,
    val network: Int?,
    val minRank: Int?,
    val trustLastUpdate: Long?,
    val pulledRelays: Map<String, Long>?,
    /** The host's update unit, or null when the server has none (set up before it existed). */
    val update: ImageUpdate? = null,
    /** The server's own key, which signs in to the server it copies; null on a geode from before moves. */
    val self: String? = null,
    /** How far its copy of another server got ([ServerTransfer]); null on a geode from before moves. */
    val transfer: ServerTransfer? = null,
    /** The latest health sample ([ServerHealth]); null on a geode from before health. */
    val health: HealthSample? = null,
    /** The domain the owner set on the server ([PersonalServerHosting.setDomain]), or null. */
    val domain: String? = null,
    /** Whether the server's setup can serve a domain at all; false on one set up before domains. */
    val domainReady: Boolean = false,
) {
    /** Share of the disk in use, 0 to 1, or null when the server didn't say. */
    val diskUsed: Double? get() = if (diskFree != null && diskTotal != null && diskTotal > 0) 1.0 - diskFree.toDouble() / diskTotal else null

    /** When the app warns: under 10% or 2 GB free, whichever comes first. */
    val diskLow: Boolean get() = diskFree != null && diskTotal != null && (diskFree < LOW_DISK_BYTES || diskFree < diskTotal / 10)

    companion object {
        const val METHOD = "stats"
        const val LOW_DISK_BYTES = 2L * 1024 * 1024 * 1024

        fun parse(json: JsonObject): PersonalServerStatus {
            val disk = json["disk"] as? JsonObject
            val stores = json["stores"] as? JsonObject
            val blobs = json["blobs"] as? JsonObject
            val trust = json["trust"] as? JsonObject
            val pull = json["pull"] as? JsonObject
            val update = json["update"] as? JsonObject
            val result = update?.get("result") as? JsonObject
            return PersonalServerStatus(
                self = json.str("self"),
                domain = json.str("domain"),
                domainReady = (json["domain_ready"] as? JsonPrimitive)?.booleanOrNull == true,
                transfer = (json["import"] as? JsonObject)?.let(ServerTransfer::parse),
                health = (json["health"] as? JsonObject)?.let(HealthSample::parse),
                version = json.str("version"),
                startedAt = json.long("started_at"),
                diskFree = disk.long("free"),
                diskTotal = disk.long("total"),
                storeBytes =
                    stores
                        ?.keys
                        ?.mapNotNull { k -> stores.long(k)?.let { k to it } }
                        ?.toMap()
                        .orEmpty(),
                blobCount = blobs.long("count"),
                blobBytes = blobs.long("bytes"),
                follows = trust.long("follows")?.toInt(),
                network = trust.long("network")?.toInt(),
                minRank = (trust?.get("min_rank") as? JsonPrimitive)?.intOrNull,
                trustLastUpdate = trust.long("last_update") ?: trust.long("last_full_check"),
                pulledRelays = pull?.keys?.mapNotNull { k -> pull.long(k)?.let { k to it } }?.toMap(),
                update =
                    update?.let {
                        ImageUpdate(
                            current = it.str("current"),
                            wanted = it.str("wanted"),
                            result =
                                result?.let { r ->
                                    val state = r.str("state")
                                    val digest = r.str("digest")
                                    if (state == null || digest == null) null else ImageUpdate.Outcome(state, digest, r.long("at"), r.str("reason"))
                                },
                        )
                    },
            )
        }

        const val UPDATE_METHOD = "update"

        /** Asks the server at [inbox] to switch to [digest] of its recipe's image; its host does the switch. */
        suspend fun requestUpdate(
            executor: Nip86Executor,
            inbox: NormalizedRelayUrl,
            signer: NostrSigner,
            digest: String,
        ): Result<Unit> {
            val response = executor.execute(Nip86Client(inbox, signer), Nip86Request(UPDATE_METHOD, JsonArray(listOf(JsonPrimitive(digest)))))
            return if (response.error != null) Result.failure(IllegalStateException(response.error)) else Result.success(Unit)
        }

        /**
         * Calls the owner-only [method] of the relay at [relay] as [signer] and returns its
         * result, or the server's refusal as a failure: the moves' grant, copy and ban calls.
         */
        suspend fun call(
            executor: Nip86Executor,
            relay: NormalizedRelayUrl,
            signer: NostrSigner,
            method: String,
            params: JsonArray = JsonArray(emptyList()),
        ): Result<JsonElement?> {
            val response = executor.execute(Nip86Client(relay, signer), Nip86Request(method, params))
            return if (response.error != null) Result.failure(IllegalStateException(response.error)) else Result.success(response.result)
        }

        const val LOGS_METHOD = "logs"

        /** The last [lines] of each of the server's logs, read as [signer], who must be its owner. */
        suspend fun fetchLogs(
            executor: Nip86Executor,
            inbox: NormalizedRelayUrl,
            signer: NostrSigner,
            lines: Int = ServerLogs.DEFAULT_LINES,
        ): Result<ServerLogs> {
            val response = executor.execute(Nip86Client(inbox, signer), Nip86Request(LOGS_METHOD, JsonArray(listOf(JsonPrimitive(lines)))))
            val result = response.result as? JsonObject
            return if (response.error != null || result == null) {
                Result.failure(IllegalStateException(response.error ?: "no logs"))
            } else {
                Result.success(ServerLogs.parse(result))
            }
        }

        /** Asks the server at [inbox] as [signer], who must be its owner. */
        suspend fun fetch(
            executor: Nip86Executor,
            inbox: NormalizedRelayUrl,
            signer: NostrSigner,
        ): Result<PersonalServerStatus> {
            val response = executor.execute(Nip86Client(inbox, signer), Nip86Request(METHOD))
            val result = response.result as? JsonObject
            return if (response.error != null || result == null) {
                Result.failure(IllegalStateException(response.error ?: "no status"))
            } else {
                Result.success(parse(result))
            }
        }
    }
}

/**
 * What a server's copy of another one did (`geode/…/transfer/RelayTransfer.kt`'s status): each
 * relay synced over NIP-77, then the Blossom files.
 */
data class ServerTransfer(
    /** `idle`, `running`, `done` or `failed`. */
    val state: String,
    val startedAt: Long?,
    val finishedAt: Long?,
    val relays: List<Relay>,
    val files: Files?,
) {
    data class Relay(
        val name: String,
        val state: String,
        val downloaded: Long,
        val error: String?,
    )

    data class Files(
        val state: String,
        val total: Long,
        val copied: Long,
        val present: Long,
        val failed: Long,
        val bytes: Long,
        val error: String?,
    )

    val running: Boolean get() = state == "running"
    val done: Boolean get() = state == "done"
    val failed: Boolean get() = state == "failed"

    /** Events copied over all the relays. */
    val events: Long get() = relays.sumOf { it.downloaded }

    /** The first reason a part failed, for the screen. */
    val error: String? get() = relays.firstNotNullOfOrNull { it.error } ?: files?.error

    companion object {
        fun parse(json: JsonObject): ServerTransfer =
            ServerTransfer(
                state = json.str("state") ?: "idle",
                startedAt = json.long("started_at"),
                finishedAt = json.long("finished_at"),
                relays =
                    (json["relays"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { r ->
                        Relay(r.str("name").orEmpty(), r.str("state").orEmpty(), r.long("downloaded") ?: 0, r.str("error"))
                    },
                files =
                    (json["files"] as? JsonObject)?.let { f ->
                        Files(f.str("state").orEmpty(), f.long("total") ?: 0, f.long("copied") ?: 0, f.long("present") ?: 0, f.long("failed") ?: 0, f.long("bytes") ?: 0, f.str("error"))
                    },
            )
    }
}

/**
 * What the host's update unit last did (`geode/…/personal/PersonalUpdate.kt`): the image digest
 * running, the one asked for, and how the last switch went.
 */
data class ImageUpdate(
    val current: String?,
    val wanted: String?,
    val result: Outcome?,
) {
    data class Outcome(
        /** `ok`, `rolledback` or `failed`. */
        val state: String,
        val digest: String,
        val at: Long?,
        val reason: String?,
    ) {
        val succeeded: Boolean get() = state == "ok"
    }
}

/**
 * What geode's owner-only `logs` method returns, newest line last: its own recent lines (info and
 * up, since it last started) and what the host leaves for it (`host`: uptime, a pending reboot,
 * memory, disk, the containers, security updates, Caddy's and geode's output; `updates`: image
 * switches; `setup`: the first boot). The host's are null on a server set up before they existed.
 */
data class ServerLogs(
    val geode: List<String>,
    val host: List<String>?,
    val updates: List<String>?,
    val setup: List<String>?,
) {
    /** The host's report says the machine waits for a reboot (a kernel fix), done at 04:00 UTC. */
    val rebootRequired: Boolean get() = host?.any { it.startsWith("reboot required: yes") } == true

    companion object {
        const val DEFAULT_LINES = 100

        fun parse(json: JsonObject): ServerLogs =
            ServerLogs(
                geode = json.lines("geode").orEmpty(),
                host = json.lines("host"),
                updates = json.lines("updates"),
                setup = json.lines("setup"),
            )

        private fun JsonObject.lines(key: String): List<String>? = (get(key) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    }
}

private fun JsonObject?.str(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull

private fun JsonObject?.long(key: String): Long? = (this?.get(key) as? JsonPrimitive)?.longOrNull
