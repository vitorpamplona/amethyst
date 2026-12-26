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
package com.vitorpamplona.amethyst.commons.hosting.hetzner

import com.vitorpamplona.amethyst.commons.hosting.Coordinates
import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.HostingAccount
import com.vitorpamplona.amethyst.commons.hosting.HostingException
import com.vitorpamplona.amethyst.commons.hosting.HostingHttp
import com.vitorpamplona.amethyst.commons.hosting.HostingHttpResponse
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.HostingProvider
import com.vitorpamplona.amethyst.commons.hosting.HostingRegion
import com.vitorpamplona.amethyst.commons.hosting.HostingVolume
import com.vitorpamplona.amethyst.commons.hosting.Machine
import com.vitorpamplona.amethyst.commons.hosting.MachineRequest
import com.vitorpamplona.amethyst.commons.hosting.MachineSnapshot
import com.vitorpamplona.amethyst.commons.hosting.TransferUsage
import com.vitorpamplona.amethyst.commons.hosting.calendarMonthOf
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.hosting.waitFor
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Instant

/**
 * Hetzner Cloud's API v1 (https://docs.hetzner.cloud/): servers on Ubuntu 24.04 running the setup
 * script as `user_data`. A token belongs to one project, made in the Cloud Console under the
 * project's Security, API tokens, with Read & Write. Hetzner has no OAuth.
 *
 * Prices differ by location, so each server type becomes one [HostingPlan] per price, with the
 * locations that charge it. Prices are net, as Hetzner lists them; the primary IPv4 is billed
 * apart from the server type.
 */
class HetznerProvider(
    private val http: HostingHttp,
    private val api: String = "https://api.hetzner.cloud/v1",
    private val pollMs: Long = 5_000,
) : HostingProvider {
    override val id = ID
    override val name = "Hetzner"
    override val signUpUrl = "https://accounts.hetzner.com/signUp"
    override val tokenUrl = "https://console.hetzner.cloud/projects"
    override val billingUrl = "https://accounts.hetzner.com/invoice"

    // Billed per GB, but the API doesn't say at what price, and its price page didn't load here.
    override val snapshotPricePerGbMonth: String? = null

    /** A token has no account to read, so one cheap read proves it works; a read-only one fails at create. */
    override suspend fun account(token: String): HostingAccount {
        call(token, "GET", "/servers?per_page=1")
        return HostingAccount(label = "Hetzner Cloud", canCreate = true)
    }

    override suspend fun plans(
        token: String,
        minMemoryMb: Int,
    ): List<HostingPlan> {
        val locations =
            call(token, "GET", "/locations")
                .arr("locations")
                .map { it.jsonObject }
                .associate { l ->
                    val name = l.str("name").orEmpty()
                    val city = listOfNotNull(l.str("city"), l.str("country")).joinToString(", ").ifEmpty { name }
                    val at = l.dbl("latitude")?.let { lat -> l.dbl("longitude")?.let { lon -> Coordinates(lat, lon) } }
                    name to HostingRegion(name, city, at)
                }
        return call(token, "GET", "/server_types?per_page=50")
            .arr("server_types")
            .map { it.jsonObject }
            .filter { it.bool("deprecated") != true && it["deprecation"].let { d -> d == null || d !is JsonObject } }
            .filter { ((it.dbl("memory") ?: 0.0) * 1024).roundToInt() >= minMemoryMb }
            .flatMap { type -> plansOf(type, locations) }
            .sortedWith(compareBy({ it.monthlyPriceCents }, { it.memoryMb }))
    }

    private fun plansOf(
        type: JsonObject,
        locations: Map<String, HostingRegion>,
    ): List<HostingPlan> {
        val name = type.str("name") ?: return emptyList()
        // Newer answers say where each type can be ordered right now; older ones don't, and then every priced location counts.
        val orderable =
            type
                .arr("locations")
                .map { it.jsonObject }
                .takeIf { it.isNotEmpty() }
                ?.filter { it.bool("available") != false && it["deprecation"].let { d -> d == null || d !is JsonObject } }
                ?.mapNotNull { it.str("name") }
                ?.toSet()
        return type
            .arr("prices")
            .map { it.jsonObject }
            .filter { p -> p.str("location").let { it != null && (orderable == null || it in orderable) } }
            .groupBy { p -> cents(p.obj("price_monthly").str("net")) }
            .mapNotNull { (price, prices) ->
                if (price == null) return@mapNotNull null
                HostingPlan(
                    id = name,
                    memoryMb = ((type.dbl("memory") ?: 0.0) * 1024).roundToInt(),
                    cpus = type.int("cores") ?: 0,
                    diskGb = type.int("disk") ?: 0,
                    transferGb = prices.firstNotNullOfOrNull { it.long("included_traffic") }?.let { (it / GIB).toInt() },
                    monthlyPriceCents = price,
                    currency = "EUR",
                    regions = prices.mapNotNull { it.str("location") }.map { locations[it] ?: HostingRegion(it, it) },
                    transferBinary = true,
                )
            }
    }

    override suspend fun create(
        token: String,
        request: MachineRequest,
    ): Machine {
        val body =
            buildJsonObject {
                put("name", request.name)
                put("server_type", request.planId)
                put("location", request.regionId)
                // By name, the API picks the build for the type's architecture (x86 or Arm).
                put("image", IMAGE)
                put("user_data", request.userData)
                put("start_after_create", true)
                putJsonObject("public_net") {
                    put("enable_ipv4", true)
                    put("enable_ipv6", true)
                }
                putJsonObject("labels") { request.tags.forEach { put(it, "") } }
                request.volumeId?.let { id ->
                    put("volumes", buildJsonArray { add(JsonPrimitive(id.toLongOrNull() ?: throw HostingException(0, "not a Hetzner volume: $id"))) })
                    // The setup mounts it itself, by its label.
                    put("automount", false)
                }
            }
        return machineOf(call(token, "POST", "/servers", body.toString()).obj("server"))
    }

    override suspend fun machine(
        token: String,
        machineId: String,
    ): Machine? {
        val response = http.request("GET", "$api/servers/$machineId", headers = auth(token))
        if (response.status == 404) return null
        return machineOf(parse(response).obj("server"))
    }

    /**
     * The server's own counters, "for the current billing period in bytes": `outgoing_traffic`
     * against `included_traffic`. Hetzner bills only outgoing traffic, by calendar month, and its
     * type's `price_per_tb_traffic` past what's included.
     */
    override suspend fun transfer(
        token: String,
        deployment: Deployment,
    ): TransferUsage? {
        val server = call(token, "GET", "/servers/${deployment.machineId}").obj("server") ?: return null
        val used = server.long("outgoing_traffic") ?: return null
        val location = server.obj("location").str("name")
        val overage =
            server
                .obj("server_type")
                .arr("prices")
                .mapNotNull { it as? JsonObject }
                .firstOrNull { it.str("location") == location }
                .obj("price_per_tb_traffic")
                .str("net")
                ?.let(::cents)
                ?.takeIf { it > 0 }
        val (start, end) = calendarMonthOf(TimeUtils.now())
        return TransferUsage(
            usedBytes = used,
            includedBytes = server.long("included_traffic")?.takeIf { it > 0 },
            periodStart = start,
            periodEnd = end,
            overagePerTb = overage?.let { formatPrice(it, deployment.currency) },
            binaryUnits = true,
        )
    }

    override suspend fun destroy(
        token: String,
        machineId: String,
    ) {
        val response = http.request("DELETE", "$api/servers/$machineId", headers = auth(token))
        if (response.status != 404 && !response.isSuccessful) throw error(response)
    }

    override suspend fun reboot(
        token: String,
        machineId: String,
    ) = act(token, machineId, "reboot")

    override val volumes = true

    /** `pricing.volume.price_per_gb_month`, net like the plans, in the project's currency. */
    override suspend fun volumePriceCents(
        token: String,
        regionId: String,
        sizeGb: Int,
    ): Long? {
        val perGb =
            call(token, "GET", "/pricing")
                .obj("pricing")
                .obj("volume")
                .obj("price_per_gb_month")
                .str("net")
                ?.toDoubleOrNull() ?: return null
        return (perGb * sizeGb * 100).roundToLong()
    }

    /** Unformatted: the setup formats it with its label. Hetzner says where the disk shows up (`linux_device`). */
    override suspend fun createVolume(
        token: String,
        regionId: String,
        sizeGb: Int,
        name: String,
    ): HostingVolume {
        val body =
            buildJsonObject {
                put("name", name)
                put("size", sizeGb.coerceAtLeast(MIN_VOLUME_GB))
                put("location", regionId)
                putJsonObject("labels") { put("amethyst", "") }
            }
        val volume = call(token, "POST", "/volumes", body.toString()).obj("volume")
        val id = volume?.get("id")?.jsonPrimitive?.contentOrNull ?: throw HostingException(0, "Hetzner did not make the volume")
        val device = volume.str("linux_device") ?: "/dev/disk/by-id/scsi-0HC_Volume_$id"
        return HostingVolume(id, volume.int("size") ?: sizeGb, device)
    }

    override suspend fun resizeVolume(
        token: String,
        volumeId: String,
        sizeGb: Int,
    ) {
        val body = buildJsonObject { put("size", sizeGb) }
        awaitAction(token, call(token, "POST", "/volumes/$volumeId/actions/resize", body.toString()), "resize the volume", ACTION_MS)
    }

    /** A server lets go of its volumes as it is deleted, a moment after; the delete waits for that. */
    override suspend fun deleteVolume(
        token: String,
        volumeId: String,
    ) {
        waitFor("Detaching the volume", pollMs, DETACH_MS) {
            val response = http.request("GET", "$api/volumes/$volumeId", headers = auth(token))
            when {
                response.status == 404 -> return@waitFor true
                parse(response).obj("volume")?.get("server").let { it == null || it is JsonNull } -> true
                else -> null
            }
        }
        val response = http.request("DELETE", "$api/volumes/$volumeId", headers = auth(token))
        if (response.status != 404 && !response.isSuccessful) throw error(response)
    }

    override suspend fun snapshot(
        token: String,
        machineId: String,
        name: String,
    ) {
        // Hetzner can't list one server's snapshots (bound_to is for backups), so each carries a label naming it.
        val body =
            buildJsonObject {
                put("type", "snapshot")
                put("description", name)
                putJsonObject("labels") { put(SNAPSHOT_LABEL, machineId) }
            }
        val started = call(token, "POST", "/servers/$machineId/actions/create_image", body.toString())
        awaitAction(token, started, "snapshot", LONG_JOB_MS)
    }

    override suspend fun snapshots(
        token: String,
        machineId: String,
    ): List<MachineSnapshot> =
        call(token, "GET", "/images?type=snapshot&label_selector=$SNAPSHOT_LABEL%3D$machineId&sort=created:desc&per_page=50")
            .arr("images")
            .map { it.jsonObject }
            .map { image ->
                MachineSnapshot(
                    id = image.prim("id")?.contentOrNull.orEmpty(),
                    name = image.str("description") ?: image.str("name").orEmpty(),
                    createdAt = image.str("created")?.let { runCatching { Instant.parse(it).epochSeconds }.getOrNull() },
                    sizeGb = image.dbl("image_size"),
                    ready = image.str("status") == "available",
                )
            }.filter { it.id.isNotEmpty() }
            .sortedByDescending { it.createdAt ?: 0 }

    override suspend fun deleteSnapshot(
        token: String,
        snapshotId: String,
    ) {
        val response = http.request("DELETE", "$api/images/$snapshotId", headers = auth(token))
        if (response.status != 404 && !response.isSuccessful) throw error(response)
    }

    override suspend fun resize(
        token: String,
        machineId: String,
        planId: String,
    ) {
        // change_type needs the server off; "shutdown" only sends the ACPI request, so it falls back to a power cut.
        if (status(token, machineId) != "off") {
            act(token, machineId, "shutdown")
            val off = runCatching { waitFor("Shutting down", pollMs, SHUTDOWN_MS) { status(token, machineId).takeIf { it == "off" } } }
            if (off.isFailure) act(token, machineId, "poweroff")
        }
        // upgrade_disk = false: processors and memory only, so it can come back down.
        val body =
            buildJsonObject {
                put("server_type", planId)
                put("upgrade_disk", false)
            }
        awaitAction(token, call(token, "POST", "/servers/$machineId/actions/change_type", body.toString()), "change_type", LONG_JOB_MS)
        if (status(token, machineId) != "running") act(token, machineId, "poweron")
    }

    private suspend fun status(
        token: String,
        machineId: String,
    ): String? = call(token, "GET", "/servers/$machineId").obj("server").str("status")

    /** Runs a server action with no options and waits for it to succeed. */
    private suspend fun act(
        token: String,
        machineId: String,
        command: String,
    ) = awaitAction(token, call(token, "POST", "/servers/$machineId/actions/$command", "{}"), command, ACTION_MS)

    private suspend fun awaitAction(
        token: String,
        started: JsonObject,
        command: String,
        timeoutMs: Long,
    ) {
        val actionId = started.obj("action")?.prim("id")?.contentOrNull ?: throw HostingException(0, "Hetzner did not start the $command")
        waitFor(command, pollMs, timeoutMs) {
            val action = call(token, "GET", "/actions/$actionId").obj("action")
            when (action.str("status")) {
                "success" -> true
                "error" -> throw HostingException(0, action.obj("error").str("message") ?: "Hetzner could not $command the server")
                else -> null
            }
        }
    }

    private fun machineOf(server: JsonObject?): Machine {
        val status =
            when (server.str("status")) {
                "initializing", "starting" -> Machine.Status.CREATING
                "running" -> Machine.Status.RUNNING
                "off", "stopping" -> Machine.Status.STOPPED
                else -> Machine.Status.OTHER
            }
        return Machine(
            id =
                server
                    ?.get("id")
                    ?.jsonPrimitive
                    ?.contentOrNull
                    .orEmpty(),
            status = status,
            ipv4 =
                server
                    .obj("public_net")
                    .obj("ipv4")
                    .str("ip")
                    ?.takeIf { it.isNotBlank() },
        )
    }

    private fun auth(token: String) = mapOf("Authorization" to "Bearer $token")

    private suspend fun call(
        token: String,
        method: String,
        path: String,
        body: String? = null,
    ): JsonObject = parse(http.request(method, "$api$path", body, auth(token)))

    private fun parse(response: HostingHttpResponse): JsonObject {
        if (!response.isSuccessful) throw error(response)
        return JSON.parseToJsonElement(response.body).jsonObject
    }

    private fun error(response: HostingHttpResponse): HostingException {
        val error = runCatching { JSON.parseToJsonElement(response.body).jsonObject.obj("error") }.getOrNull()
        val message = error.str("message")
        // A full location answers `resource_unavailable` ("error during placement"); `placement_error` too.
        if (error.str("code") in NO_ROOM) return HostingException(response.status, "$name has no room for this size there right now", noRoom = true)
        return HostingException(response.status, message ?: "HTTP ${response.status}")
    }

    companion object {
        const val ID = "hetzner"
        const val IMAGE = "ubuntu-24.04"
        private val NO_ROOM = setOf("resource_unavailable", "placement_error")
        const val SNAPSHOT_LABEL = "amethyst-server"
        private const val ACTION_MS = 10 * 60_000L

        // A snapshot or a type change copies the disk.
        private const val LONG_JOB_MS = 60 * 60_000L
        private const val SHUTDOWN_MS = 2 * 60_000L
        private const val GIB = 1024L * 1024 * 1024
        private const val DETACH_MS = 5 * 60_000L

        // https://docs.hetzner.cloud: "The minimum Volume size is 10GB".
        private const val MIN_VOLUME_GB = 10
        private val JSON = Json { ignoreUnknownKeys = true }

        /** "4.5900000000" → 459, or null when it isn't a price. */
        fun cents(price: String?): Long? = price?.trim()?.toDoubleOrNull()?.let { (it * 100).roundToLong() }
    }
}

private fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

private fun JsonObject?.arr(key: String): List<JsonElement> = (this?.get(key) as? JsonArray).orEmpty()

private fun JsonObject?.prim(key: String): JsonPrimitive? = this?.get(key) as? JsonPrimitive

private fun JsonObject?.str(key: String): String? = prim(key)?.contentOrNull

private fun JsonObject?.int(key: String): Int? = prim(key)?.intOrNull

private fun JsonObject?.long(key: String): Long? = prim(key)?.longOrNull

private fun JsonObject?.dbl(key: String): Double? = prim(key)?.doubleOrNull

private fun JsonObject?.bool(key: String): Boolean? = prim(key)?.booleanOrNull
