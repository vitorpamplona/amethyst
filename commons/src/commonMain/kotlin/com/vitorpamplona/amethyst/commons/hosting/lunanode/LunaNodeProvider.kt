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
package com.vitorpamplona.amethyst.commons.hosting.lunanode

import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.HostingAccount
import com.vitorpamplona.amethyst.commons.hosting.HostingException
import com.vitorpamplona.amethyst.commons.hosting.HostingHttp
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.HostingProvider
import com.vitorpamplona.amethyst.commons.hosting.HostingRegion
import com.vitorpamplona.amethyst.commons.hosting.Machine
import com.vitorpamplona.amethyst.commons.hosting.MachineRequest
import com.vitorpamplona.amethyst.commons.hosting.MachineSnapshot
import com.vitorpamplona.amethyst.commons.hosting.TransferUsage
import com.vitorpamplona.amethyst.commons.hosting.calendarMonthOf
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.hosting.waitFor
import com.vitorpamplona.crypto.mac.MacInstance
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.roundToLong
import kotlin.time.Instant

/**
 * LunaNode's API (https://www.lunanode.com/api): VMs in Toronto, paid from prepaid credit the user
 * adds in LunaNode's panel, by card or in bitcoin. The app has no part in paying.
 *
 * A "token" here is the API key's two halves as the panel shows them, the 16-character API ID and
 * the 128-character key, kept together as `ID:KEY` ([token]). Each call is a form POST of the
 * JSON parameters, signed with HMAC-SHA512 over `handler|req|nonce` with the whole key, as
 * LunaNode's own clients (`lndynamic-api`, `launchbtcpay`) do. Answers say `success: yes|no`.
 *
 * The setup script goes in as a startup script: `script/create`, its id in `vm/create`'s
 * `scripts`, then deleted, as `launchbtcpay` does; cloud-init runs it at first boot. LunaNode
 * can't tell which VM a snapshot came from, so each snapshot's name ends in [tagOf] the VM.
 */
class LunaNodeProvider(
    private val http: HostingHttp,
    private val api: String = "https://dynamic.lunanode.com/api",
    private val pollMs: Long = 5_000,
    private val now: () -> Long = { TimeUtils.now() },
) : HostingProvider {
    override val id = ID
    override val name = "LunaNode"
    override val signUpUrl = "https://dynamic.lunanode.com/signup"
    override val tokenUrl = "https://dynamic.lunanode.com/panel/api"
    override val billingUrl = "https://dynamic.lunanode.com/panel/billing"

    // https://www.lunanode.com/pricing: the first 20 GB in a region are free.
    override val snapshotPricePerGbMonth = "$0.03"

    // vm/resize on local storage moves to the new plan's disk, which must be at least as big.
    override val resizeKeepsDisk = false

    /** The credit left: LunaNode creates nothing on an account without some. */
    override suspend fun account(token: String): HostingAccount {
        val credit = call(token, "billing", "credit").str("credit")?.toDoubleOrNull()
        val cents = credit?.let { (it * 100).roundToLong() }
        val shown = cents?.let { formatPrice(it, "USD") }
        return HostingAccount(
            label = shown?.let { "$name, $it credit" } ?: name,
            canCreate = cents == null || cents > 0,
            problem = shown?.takeIf { cents <= 0 }?.let { "add credit in LunaNode's Billing page (now $it)" },
        )
    }

    override suspend fun plans(
        token: String,
        minMemoryMb: Int,
    ): List<HostingPlan> {
        val regionNames =
            (call(token, "region", "list")["regions"] as? JsonObject)
                ?.mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull.orEmpty() }
                .orEmpty()
        return call(token, "plan", "list")
            .arr("plans")
            .mapNotNull { it as? JsonObject }
            .mapNotNull { p ->
                val id = p.str("plan_id") ?: return@mapNotNull null
                val memory = p.str("ram")?.toIntOrNull() ?: return@mapNotNull null
                if (memory < minMemoryMb) return@mapNotNull null
                val price = monthlyCents(p.str("price_monthly_nice"), p.str("price")) ?: return@mapNotNull null
                val regions = p.arr("regions").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                if (regions.isEmpty()) return@mapNotNull null
                HostingPlan(
                    id = id,
                    memoryMb = memory,
                    cpus = p.str("vcpu")?.toIntOrNull() ?: 0,
                    diskGb = p.str("storage")?.toIntOrNull() ?: 0,
                    transferGb = p.str("bandwidth")?.toIntOrNull(),
                    monthlyPriceCents = price,
                    currency = "USD",
                    regions = regions.map { HostingRegion(it, regionNames[it]?.ifBlank { null } ?: it) },
                )
            }.sortedWith(compareBy({ it.monthlyPriceCents }, { it.memoryMb }))
    }

    override suspend fun create(
        token: String,
        request: MachineRequest,
    ): Machine {
        val image = ubuntuImage(token, request.regionId)
        val scriptId =
            call(token, "script", "create", mapOf("name" to "${request.name}-setup", "content" to request.userData)).str("script_id")
                ?: throw HostingException(0, "LunaNode did not keep the setup script")
        try {
            val created =
                call(
                    token,
                    "vm",
                    "create",
                    mapOf(
                        "hostname" to request.name,
                        "plan_id" to request.planId,
                        "image_id" to image,
                        "region" to request.regionId,
                        "scripts" to scriptId,
                    ),
                )
            val vmId = created.str("vm_id") ?: throw HostingException(0, "LunaNode did not say which VM it made")
            return Machine(vmId, Machine.Status.CREATING, null)
        } finally {
            // It holds the script's text, which names the owner; the VM has its copy by now.
            try {
                call(token, "script", "delete", mapOf("script_id" to scriptId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "could not delete the setup script $scriptId", e)
            }
        }
    }

    /** Ubuntu 24.04's template in [region], found by name: its id differs per region and over time. */
    private suspend fun ubuntuImage(
        token: String,
        region: String,
    ): String {
        val images = call(token, "image", "list", mapOf("region" to region)).arr("images").mapNotNull { it as? JsonObject }
        val ubuntu =
            images.filter { i ->
                val n = i.str("name").orEmpty()
                n.startsWith(IMAGE) && "64-bit" in n && "(template)" in n && i.str("status").let { it == null || it == "active" }
            }
        return ubuntu.firstOrNull()?.str("image_id") ?: throw HostingException(0, "LunaNode has no $IMAGE image in $region")
    }

    override suspend fun machine(
        token: String,
        machineId: String,
    ): Machine? {
        // vm/info's error for a VM that's gone isn't documented; the list is the sure answer.
        if (!exists(token, machineId)) return null
        val info = call(token, "vm", "info", vm(machineId)).obj("info")
        return Machine(machineId, statusOf(info.str("status_raw"), info.str("task_state")), info.str("ip")?.takeIf { it.isNotBlank() })
    }

    /**
     * `vm/usage` with `key=bandwidth` from the first of the month: LunaNode's own count of what the
     * VM sent and received, the summary's `total` bytes. Its API doesn't say how the allowance is
     * counted, so both directions count against the plan's `bandwidth` GB, the stricter reading.
     */
    override suspend fun transfer(
        token: String,
        deployment: Deployment,
    ): TransferUsage? {
        val at = now()
        val (start, end) = calendarMonthOf(at)
        val summary = call(token, "vm", "usage", vm(deployment.machineId) + mapOf("key" to "bandwidth", "start" to start.toString(), "end" to at.toString())).obj("summary")
        val used = summary.str("total")?.toLongOrNull() ?: return null
        return TransferUsage(
            usedBytes = used,
            includedBytes = deployment.transferGb?.takeIf { it > 0 }?.let { (it * GB).roundToLong() },
            periodStart = start,
            periodEnd = end,
        )
    }

    private suspend fun exists(
        token: String,
        machineId: String,
    ) = call(token, "vm", "list").arr("vms").any { (it as? JsonObject).str("vm_id") == machineId }

    override suspend fun destroy(
        token: String,
        machineId: String,
    ) {
        if (exists(token, machineId)) call(token, "vm", "delete", vm(machineId))
    }

    override suspend fun reboot(
        token: String,
        machineId: String,
    ) {
        call(token, "vm", "reboot", vm(machineId))
        awaitRunning(token, machineId, "Restarting", ACTION_MS)
    }

    override suspend fun snapshot(
        token: String,
        machineId: String,
        name: String,
    ) {
        val imageId =
            call(token, "vm", "snapshot", mapOf("vm_id" to machineId, "name" to "$name-${tagOf(machineId)}")).str("image_id")
                ?: throw HostingException(0, "LunaNode did not start the snapshot")
        waitFor("The snapshot", pollMs, LONG_JOB_MS) {
            val details = call(token, "image", "details", mapOf("image_id" to imageId)).obj("details")
            when (details.str("status")) {
                "active" -> true
                "killed", "deleted", "error" -> throw HostingException(0, "LunaNode could not make the snapshot")
                else -> null
            }
        }
    }

    override suspend fun snapshots(
        token: String,
        machineId: String,
    ): List<MachineSnapshot> {
        val suffix = "-${tagOf(machineId)}"
        return call(token, "image", "list")
            .arr("images")
            .mapNotNull { it as? JsonObject }
            .filter { it.str("name").orEmpty().endsWith(suffix) }
            .mapNotNull { image ->
                val id = image.str("image_id") ?: return@mapNotNull null
                val details = runCatching { call(token, "image", "details", mapOf("image_id" to id)).obj("details") }.getOrNull()
                MachineSnapshot(
                    id = id,
                    name = image.str("name").orEmpty().removeSuffix(suffix),
                    createdAt = details.str("time_created")?.let { createdAt(it) },
                    sizeGb = details.str("size")?.toDoubleOrNull()?.let { it / GB },
                    ready = (details.str("status") ?: image.str("status")) == "active",
                )
            }.sortedWith(compareByDescending<MachineSnapshot> { it.createdAt ?: 0L }.thenByDescending { it.id.toLongOrNull() ?: 0L })
    }

    override suspend fun deleteSnapshot(
        token: String,
        snapshotId: String,
    ) {
        val there = call(token, "image", "list").arr("images").any { (it as? JsonObject).str("image_id") == snapshotId }
        if (there) call(token, "image", "delete", mapOf("image_id" to snapshotId))
    }

    /**
     * LunaNode resizes in place and says nothing about turning the VM off, so this asks for the
     * plan and waits for it to run again, starting it if it comes back off. On local storage the new
     * plan's disk must be at least as big, and the disk grows with it: it can't come back down to a
     * plan with a smaller disk, which the size list already leaves out.
     */
    override suspend fun resize(
        token: String,
        machineId: String,
        planId: String,
    ) {
        call(token, "vm", "resize", mapOf("vm_id" to machineId, "plan_id" to planId))
        val settled =
            waitFor("Resizing", pollMs, LONG_JOB_MS) {
                val info = call(token, "vm", "info", vm(machineId)).obj("info")
                val status = statusOf(info.str("status_raw"), info.str("task_state"))
                status.takeIf { it == Machine.Status.RUNNING || it == Machine.Status.STOPPED }
            }
        if (settled == Machine.Status.STOPPED) {
            call(token, "vm", "start", vm(machineId))
            awaitRunning(token, machineId, "Starting", ACTION_MS)
        }
    }

    private suspend fun awaitRunning(
        token: String,
        machineId: String,
        what: String,
        timeoutMs: Long,
    ) {
        // Running with no task left: a reboot or a start shows as a task_state while it lasts.
        delay(pollMs)
        waitFor(what, pollMs, timeoutMs) {
            val info = call(token, "vm", "info", vm(machineId)).obj("info")
            true.takeIf { statusOf(info.str("status_raw"), info.str("task_state")) == Machine.Status.RUNNING && info.str("task_state").isNullOrBlank() }
        }
    }

    private fun vm(machineId: String) = mapOf("vm_id" to machineId)

    /** One signed call. Every value LunaNode takes or gives is a string. */
    internal suspend fun call(
        token: String,
        category: String,
        action: String,
        params: Map<String, String> = emptyMap(),
    ): JsonObject {
        val (apiId, apiKey) = credentials(token)
        val handler = "$category/$action/"
        val req = signedParams(params, apiId, apiKey)
        val nonce = now().toString()
        val response =
            http.postForm(
                "$api/$handler",
                mapOf(
                    "handler" to handler,
                    "req" to req,
                    "signature" to signature(apiKey, handler, req, nonce),
                    "nonce" to nonce,
                ),
            )
        val json =
            runCatching { JSON.parseToJsonElement(response.body).jsonObject }.getOrNull()
                ?: throw HostingException(response.status, "LunaNode answered HTTP ${response.status}")
        if (json.str("success") != "yes") throw HostingException(response.status, json.str("error") ?: "LunaNode refused $handler")
        return json
    }

    companion object {
        const val ID = "lunanode"
        private const val TAG = "LunaNodeProvider"
        const val IMAGE = "Ubuntu 24.04"
        const val API_ID_LENGTH = 16
        const val API_KEY_LENGTH = 128
        private const val ACTION_MS = 10 * 60_000L
        private const val LONG_JOB_MS = 60 * 60_000L
        private const val GB = 1_000_000_000.0
        private val JSON = Json { ignoreUnknownKeys = true }

        /** The token the app keeps: the panel's API ID and key, together. */
        fun token(
            apiId: String,
            apiKey: String,
        ) = "${apiId.trim()}:${apiKey.trim()}"

        /** The API ID and key from a [token], or from both pasted together with a space between. */
        fun credentials(token: String): Pair<String, String> {
            val parts = token.trim().split(':', ' ', '\n', '\t').filter { it.isNotBlank() }
            val apiId = parts.firstOrNull { it.length == API_ID_LENGTH }
            val apiKey = parts.firstOrNull { it.length == API_KEY_LENGTH }
            if (apiId == null || apiKey == null) throw HostingException(0, "LunaNode's API ID has 16 characters and its key 128: paste both")
            return apiId to apiKey
        }

        /** The JSON `req`: the call's parameters with the ID and the key's first half. */
        fun signedParams(
            params: Map<String, String>,
            apiId: String,
            apiKey: String,
        ): String {
            val all = params + mapOf("api_id" to apiId, "api_partialkey" to apiKey.take(API_KEY_LENGTH / 2))
            return JsonObject(all.mapValues { JsonPrimitive(it.value) }).toString()
        }

        /** hex(HMAC-SHA512(key, "handler|req|nonce")), as LunaNode's clients sign. */
        fun signature(
            apiKey: String,
            handler: String,
            req: String,
            nonce: String,
        ): String {
            val mac = MacInstance("HmacSHA512", apiKey.encodeToByteArray())
            mac.update("$handler|$req|$nonce".encodeToByteArray())
            return mac.doFinal().toHexKey()
        }

        /** "$4.5" → 450; else the hourly price over LunaNode's 720-hour month. */
        fun monthlyCents(
            monthlyNice: String?,
            hourly: String?,
        ): Long? =
            monthlyNice
                ?.trim()
                ?.removePrefix("$")
                ?.replace(",", "")
                ?.toDoubleOrNull()
                ?.let { (it * 100).roundToLong() }
                ?: hourly?.toDoubleOrNull()?.let { (it * HOURS_A_MONTH * 100).roundToLong() }

        private const val HOURS_A_MONTH = 720

        /** What names this VM's snapshots: LunaNode keeps no link from an image to its VM. */
        fun tagOf(machineId: String) = machineId.filter { it.isLetterOrDigit() }.take(8)

        /** OpenStack's states under LunaNode's `status_raw`; a `task_state` means it is changing. */
        fun statusOf(
            raw: String?,
            task: String?,
        ): Machine.Status =
            when (raw?.lowercase()) {
                "active" -> if (task.isNullOrBlank()) Machine.Status.RUNNING else Machine.Status.OTHER
                "build", "building" -> Machine.Status.CREATING
                "shutoff", "stopped", "shelved", "shelved_offloaded" -> Machine.Status.STOPPED
                else -> Machine.Status.OTHER
            }

        /** "2018-12-17T00:23:09.000000", in UTC. */
        private fun createdAt(time: String): Long? = runCatching { Instant.parse(if (time.endsWith("Z")) time else "${time}Z").epochSeconds }.getOrNull()
    }
}

private fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

private fun JsonObject?.arr(key: String): List<JsonElement> = (this?.get(key) as? JsonArray).orEmpty()

private fun JsonObject?.str(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull
