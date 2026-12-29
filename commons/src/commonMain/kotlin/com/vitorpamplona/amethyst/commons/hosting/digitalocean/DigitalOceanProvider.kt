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
package com.vitorpamplona.amethyst.commons.hosting.digitalocean

import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.DiskKind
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
import com.vitorpamplona.amethyst.commons.hosting.SetupScript
import com.vitorpamplona.amethyst.commons.hosting.TransferUsage
import com.vitorpamplona.amethyst.commons.hosting.calendarMonth
import com.vitorpamplona.amethyst.commons.hosting.waitFor
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.roundToLong
import kotlin.time.Instant

/**
 * DigitalOcean's API v2 (https://docs.digitalocean.com/reference/api/): droplets on Ubuntu 24.04
 * running the setup script as `user_data`. The token is a personal access token the user makes
 * (read and write scopes) and pastes. OAuth sign-in waits for an OAuth app registered for Amethyst.
 */
class DigitalOceanProvider(
    private val http: HostingHttp,
    private val api: String = "https://api.digitalocean.com/v2",
    private val pollMs: Long = 5_000,
) : HostingProvider {
    override val id = ID
    override val name = "DigitalOcean"
    override val signUpUrl = "https://cloud.digitalocean.com/registrations/new"
    override val tokenUrl = "https://cloud.digitalocean.com/account/api/tokens/new"
    override val billingUrl = "https://cloud.digitalocean.com/account/billing"

    // https://docs.digitalocean.com/products/snapshots/details/pricing/
    override val snapshotPricePerGbMonth = "$0.06"

    override suspend fun account(token: String): HostingAccount {
        val account = call(token, "GET", "/account").obj("account")
        val status = account.str("status")
        return HostingAccount(
            label = account.str("email") ?: account.obj("team").str("name") ?: name,
            canCreate = status == "active" && (account.int("droplet_limit") ?: 1) > 0,
            problem = account.str("status_message")?.takeIf { it.isNotBlank() && status != "active" },
        )
    }

    override suspend fun plans(
        token: String,
        minMemoryMb: Int,
    ): List<HostingPlan> {
        val regionNames =
            call(token, "GET", "/regions?per_page=200")
                .arr("regions")
                .associate { it.jsonObject.str("slug").orEmpty() to it.jsonObject.str("name").orEmpty() }
        return call(token, "GET", "/sizes?per_page=200")
            .arr("sizes")
            .map { it.jsonObject }
            .filter { it.bool("available") != false && (it.int("memory") ?: 0) >= minMemoryMb }
            .map { size ->
                HostingPlan(
                    id = size.str("slug").orEmpty(),
                    memoryMb = size.int("memory") ?: 0,
                    cpus = size.int("vcpus") ?: 0,
                    diskGb = size.int("disk") ?: 0,
                    transferGb = size.dbl("transfer")?.let { (it * 1000).roundToLong().toInt() },
                    monthlyPriceCents = ((size.dbl("price_monthly") ?: 0.0) * 100).roundToLong(),
                    currency = "USD",
                    regions = size.arr("regions").mapNotNull { r -> r.jsonPrimitive.contentOrNull?.let { HostingRegion(it, regionNames[it] ?: it) } },
                    disk = diskOf(size.str("slug").orEmpty()),
                )
            }.filter { it.id.isNotEmpty() && it.regions.isNotEmpty() }
            .sortedWith(compareBy({ it.monthlyPriceCents }, { it.memoryMb }))
    }

    override suspend fun create(
        token: String,
        request: MachineRequest,
    ): Machine {
        val body =
            buildJsonObject {
                put("name", request.name)
                put("region", request.regionId)
                put("size", request.planId)
                put("image", IMAGE)
                put("user_data", request.userData)
                put("ipv6", true)
                put("monitoring", true)
                put("tags", buildJsonArray { request.tags.forEach { add(JsonPrimitive(it)) } })
                request.volumeId?.let { put("volumes", buildJsonArray { add(JsonPrimitive(it)) }) }
            }
        val machine = machineOf(call(token, "POST", "/droplets", body.toString()).obj("droplet"))
        inProject(token, machine.id)
        return machine
    }

    /**
     * Files the droplet under the [PROJECT] project, made the first time, instead of the account's
     * default one, so the user finds it in DigitalOcean's console. Only tidiness: a token without
     * the project scopes, or any other refusal, leaves the droplet where DigitalOcean put it.
     */
    private suspend fun inProject(
        token: String,
        dropletId: String,
    ) {
        try {
            val existing =
                call(token, "GET", "/projects?per_page=200")
                    .arr("projects")
                    .map { it.jsonObject }
                    .firstOrNull { it.str("name") == PROJECT }
                    ?.str("id")
            val projectId =
                existing ?: call(
                    token,
                    "POST",
                    "/projects",
                    buildJsonObject {
                        put("name", PROJECT)
                        put("description", "Your relays and file server, set up by Amethyst")
                        put("purpose", "Service or API")
                        put("environment", "Production")
                    }.toString(),
                ).obj("project").str("id")
            if (projectId == null) return
            call(token, "POST", "/projects/$projectId/resources", buildJsonObject { put("resources", buildJsonArray { add(JsonPrimitive("do:droplet:$dropletId")) }) }.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not put droplet $dropletId in the $PROJECT project", e)
        }
    }

    override suspend fun machine(
        token: String,
        machineId: String,
    ): Machine? {
        val response = http.request("GET", "$api/droplets/$machineId", headers = auth(token))
        if (response.status == 404) return null
        return machineOf(parse(response).obj("droplet"))
    }

    /**
     * `GET /v2/billing/my/bandwidth_usage`: the account's pooled droplet transfer for the
     * `YYYY-MM` billing period, `usage_gb` against what the pool includes by its end
     * (`projected_quota_gb`). DigitalOcean pools the allowance of every droplet on the team and
     * bills only outbound transfer past it. A token without the billing scope reads as not reported.
     */
    override suspend fun transfer(
        token: String,
        deployment: Deployment,
    ): TransferUsage? {
        val response = http.request("GET", "$api/billing/my/bandwidth_usage", headers = auth(token))
        if (response.status == 403 || response.status == 404) return null
        val current = parse(response).obj("current") ?: return null
        val used = current.str("usage_gb")?.toDoubleOrNull() ?: return null
        val included = (current.str("projected_quota_gb") ?: current.str("quota_gb"))?.toDoubleOrNull()
        val period = current.str("billing_period")?.let(::calendarMonth)
        return TransferUsage(
            usedBytes = (used * GB).roundToLong(),
            includedBytes = included?.let { (it * GB).roundToLong() }?.takeIf { it > 0 },
            periodStart = period?.first,
            periodEnd = period?.second,
            pooled = true,
        )
    }

    override suspend fun destroy(
        token: String,
        machineId: String,
    ) {
        val response = http.request("DELETE", "$api/droplets/$machineId", headers = auth(token))
        if (response.status != 404 && !response.isSuccessful) throw error(response)
    }

    override suspend fun reboot(
        token: String,
        machineId: String,
    ) = act(token, machineId, "reboot")

    override val volumes = true

    // https://www.digitalocean.com/pricing/volumes: 100 GiB for $10.00 a month, in every region.
    override suspend fun volumePriceCents(
        token: String,
        regionId: String,
        sizeGb: Int,
    ): Long = sizeGb * VOLUME_CENTS_PER_GB

    /**
     * DigitalOcean formats the volume as it makes it, with the label the setup mounts it by, so
     * the device is the label's link whatever the host calls the disk.
     */
    override suspend fun createVolume(
        token: String,
        regionId: String,
        sizeGb: Int,
        name: String,
    ): HostingVolume {
        val body =
            buildJsonObject {
                put("name", name)
                put("region", regionId)
                put("size_gigabytes", sizeGb)
                put("filesystem_type", "ext4")
                put("filesystem_label", SetupScript.DATA_LABEL)
                put("description", "Your relays' and files' data, set up by Amethyst")
                put("tags", buildJsonArray { add(JsonPrimitive("amethyst")) })
            }
        val volume = call(token, "POST", "/volumes", body.toString()).obj("volume")
        val id = volume.str("id") ?: throw HostingException(0, "DigitalOcean did not make the volume")
        return HostingVolume(id, volume.int("size_gigabytes") ?: sizeGb, "/dev/disk/by-label/${SetupScript.DATA_LABEL}")
    }

    override suspend fun resizeVolume(
        token: String,
        volumeId: String,
        sizeGb: Int,
    ) {
        val body =
            buildJsonObject {
                put("type", "resize")
                put("size_gigabytes", sizeGb)
            }
        val actionId = call(token, "POST", "/volumes/$volumeId/actions", body.toString()).obj("action")?.prim("id")?.contentOrNull ?: throw HostingException(0, "DigitalOcean did not start the resize")
        waitFor("Growing the volume", pollMs, ACTION_MS) {
            when (call(token, "GET", "/volumes/$volumeId/actions/$actionId").obj("action").str("status")) {
                "completed" -> true
                "errored" -> throw HostingException(0, "DigitalOcean could not grow the volume")
                else -> null
            }
        }
    }

    /** The droplet lets go of its volume as it is destroyed, a moment after: asked again until it has. */
    override suspend fun deleteVolume(
        token: String,
        volumeId: String,
    ) {
        waitFor("Deleting the volume", pollMs, DETACH_MS) {
            val response = http.request("DELETE", "$api/volumes/$volumeId", headers = auth(token))
            when {
                response.status == 404 || response.isSuccessful -> true

                // Still attached to the droplet going away: DigitalOcean refuses until it lets go.
                response.status in 400..499 && response.status != 401 && response.status != 403 -> null

                else -> throw error(response)
            }
        }
    }

    override suspend fun snapshot(
        token: String,
        machineId: String,
        name: String,
    ) = act(token, machineId, "snapshot", timeoutMs = LONG_JOB_MS) { put("name", name) }

    override suspend fun snapshots(
        token: String,
        machineId: String,
    ): List<MachineSnapshot> =
        call(token, "GET", "/droplets/$machineId/snapshots?per_page=200")
            .arr("snapshots")
            .map { it.jsonObject }
            .map { image ->
                MachineSnapshot(
                    id = image.prim("id")?.contentOrNull.orEmpty(),
                    name = image.str("name").orEmpty(),
                    createdAt = image.str("created_at")?.let { runCatching { Instant.parse(it).epochSeconds }.getOrNull() },
                    sizeGb = image.dbl("size_gigabytes"),
                    ready = image.str("status").let { it == null || it == "available" },
                )
            }.filter { it.id.isNotEmpty() }
            .sortedByDescending { it.createdAt ?: 0 }

    override suspend fun deleteSnapshot(
        token: String,
        snapshotId: String,
    ) {
        val response = http.request("DELETE", "$api/snapshots/$snapshotId", headers = auth(token))
        if (response.status != 404 && !response.isSuccessful) throw error(response)
    }

    override suspend fun resize(
        token: String,
        machineId: String,
        planId: String,
    ) {
        // DigitalOcean resizes only a droplet that is off; "shutdown" only asks, so it falls back to a power cut.
        if (status(token, machineId) != "off") {
            act(token, machineId, "shutdown")
            val off = runCatching { waitFor("Shutting down", pollMs, SHUTDOWN_MS) { status(token, machineId).takeIf { it == "off" } } }
            if (off.isFailure) act(token, machineId, "power_off")
        }
        // disk = false: processors and memory only, so it can come back down.
        act(token, machineId, "resize", timeoutMs = LONG_JOB_MS) {
            put("size", planId)
            put("disk", false)
        }
        if (status(token, machineId) != "active") act(token, machineId, "power_on")
    }

    private suspend fun status(
        token: String,
        machineId: String,
    ): String? = call(token, "GET", "/droplets/$machineId").obj("droplet").str("status")

    /** Runs a droplet action and waits for it to complete. */
    private suspend fun act(
        token: String,
        machineId: String,
        type: String,
        timeoutMs: Long = ACTION_MS,
        extra: JsonObjectBuilder.() -> Unit = {},
    ) {
        val body =
            buildJsonObject {
                put("type", type)
                extra()
            }
        val actionId =
            call(token, "POST", "/droplets/$machineId/actions", body.toString())
                .obj("action")
                ?.prim("id")
                ?.contentOrNull ?: throw HostingException(0, "DigitalOcean did not start the $type")
        waitFor(type, pollMs, timeoutMs) {
            val action = call(token, "GET", "/actions/$actionId").obj("action")
            when (action.str("status")) {
                "completed" -> true
                "errored" -> throw HostingException(0, "DigitalOcean could not $type the droplet")
                else -> null
            }
        }
    }

    private fun machineOf(droplet: JsonObject?): Machine {
        val status =
            when (droplet.str("status")) {
                "new" -> Machine.Status.CREATING
                "active" -> Machine.Status.RUNNING
                "off" -> Machine.Status.STOPPED
                else -> Machine.Status.OTHER
            }
        val ipv4 =
            droplet
                .obj("networks")
                .arr("v4")
                .map { it.jsonObject }
                .firstOrNull { it.str("type") == "public" }
                ?.str("ip_address")
        return Machine(
            id =
                droplet
                    ?.get("id")
                    ?.jsonPrimitive
                    ?.contentOrNull
                    .orEmpty(),
            status = status,
            ipv4 = ipv4,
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
        val message = runCatching { JSON.parseToJsonElement(response.body).jsonObject.str("message") }.getOrNull()
        return HostingException(response.status, message ?: "HTTP ${response.status}")
    }

    companion object {
        const val ID = "digitalocean"
        const val IMAGE = "ubuntu-24-04-x64"

        /**
         * The Premium sizes (`s-1vcpu-1gb-amd`, `-intel`) are the ones on NVMe; the Basic ones
         * (`s-1vcpu-1gb`) and the rest are on SSDs.
         */
        internal fun diskOf(slug: String): DiskKind = if (slug.endsWith("-amd") || slug.endsWith("-intel")) DiskKind.NVME else DiskKind.SSD

        /** The DigitalOcean project the droplets go in. A name on the user's account, not shown in the app. */
        const val PROJECT = "Personal Relays"
        private const val TAG = "DigitalOcean"
        private const val ACTION_MS = 10 * 60_000L

        // A snapshot or a resize copies the disk: about a minute per GB in use.
        private const val LONG_JOB_MS = 60 * 60_000L
        private const val SHUTDOWN_MS = 2 * 60_000L
        private const val DETACH_MS = 5 * 60_000L
        private const val VOLUME_CENTS_PER_GB = 10L
        private const val GB = 1_000_000_000.0
        private val JSON = Json { ignoreUnknownKeys = true }
    }
}

private fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

private fun JsonObject?.arr(key: String): List<JsonElement> = (this?.get(key) as? JsonArray).orEmpty()

private fun JsonObject?.prim(key: String): JsonPrimitive? = this?.get(key) as? JsonPrimitive

private fun JsonObject?.str(key: String): String? = prim(key)?.contentOrNull

private fun JsonObject?.int(key: String): Int? = prim(key)?.intOrNull

private fun JsonObject?.dbl(key: String): Double? = prim(key)?.doubleOrNull

private fun JsonObject?.bool(key: String): Boolean? = prim(key)?.booleanOrNull
