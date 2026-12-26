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
package com.vitorpamplona.amethyst.commons.hosting.sovereignhybrid

import com.vitorpamplona.amethyst.commons.hosting.Coordinates
import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.DiskKind
import com.vitorpamplona.amethyst.commons.hosting.HostingAccount
import com.vitorpamplona.amethyst.commons.hosting.HostingException
import com.vitorpamplona.amethyst.commons.hosting.HostingHttp
import com.vitorpamplona.amethyst.commons.hosting.HostingHttpResponse
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.HostingProvider
import com.vitorpamplona.amethyst.commons.hosting.HostingRegion
import com.vitorpamplona.amethyst.commons.hosting.Machine
import com.vitorpamplona.amethyst.commons.hosting.MachineRequest
import com.vitorpamplona.amethyst.commons.hosting.MachineSnapshot
import com.vitorpamplona.amethyst.commons.hosting.ResponseTooLargeException
import com.vitorpamplona.amethyst.commons.hosting.SetupScript
import com.vitorpamplona.amethyst.commons.hosting.TransferUsage
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.hosting.waitFor
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlin.time.Instant

/**
 * Sovereign Hybrid Compute's customer API (`user-api/v2`, its OpenAPI at
 * `https://blesta.sovereignhybridcompute.com/user-api/openapi.json`): KVM servers in Texas and
 * Kansas, paid in bitcoin (on-chain or Lightning), no ID check. Blesta bills them, Proxmox runs them.
 *
 * The token is a customer API key (`shc_live_…`) the user makes in the client area with the
 * Full scope: an Operate key can't order or pay. It goes as a Bearer token.
 *
 * Unlike the other hosts:
 *  - an order is an invoice. The server starts only once it is paid, through BTCPay
 *    ([Machine.Status.AWAITING_PAYMENT] carries the checkout), or at once from account credit;
 *  - the order takes no startup script, so the setup goes on after: as `#cloud-config`
 *    ([SetupScript.cloudConfig]) through the cloud-init endpoint, then a reinstall, so it runs as
 *    a first boot on a clean disk ([install]);
 *  - every spend and every destructive call answers 409 `confirmation_required` with a
 *    single-use id, and runs when sent again with `X-User-Api-Confirm` ([confirmed]). Each is a
 *    step the user started with a button that names it (create with its price, destroy, delete a
 *    snapshot, resize), so the second send is that same yes, not a new decision;
 *  - a resize is an invoice too, applied by the host's cron once paid.
 */
class SovereignHybridProvider(
    private val http: HostingHttp,
    private val api: String = "https://blesta.sovereignhybridcompute.com/user-api/v2",
    private val pollMs: Long = 5_000,
    private val now: () -> Long = { TimeUtils.now() },
) : HostingProvider {
    override val id = ID
    override val name = "Sovereign Hybrid Compute"
    override val signUpUrl = "https://blesta.sovereignhybridcompute.com/order/forms/"
    override val tokenUrl = "https://blesta.sovereignhybridcompute.com/client/login/"
    override val billingUrl = "https://blesta.sovereignhybridcompute.com/client/invoices/"

    // Snapshots count against the plan's own limit; they aren't billed by size.
    override val snapshotPricePerGbMonth: String? = null

    // A package change moves to the new plan's disk, and a smaller disk is refused.
    override val resizeKeepsDisk = false

    override val installsAfterCreate = true

    /** BTCPay checkouts by invoice, until they expire: the poll asks for one every few seconds. */
    private val checkouts = mutableMapOf<Long, Pair<String, Long?>>()

    override suspend fun account(token: String): HostingAccount {
        val account = call(token, "GET", "/account").obj("data")
        val credit =
            runCatching {
                call(token, "GET", "/account/balance")
                    .obj("data")
                    .arr("credit")
                    .mapNotNull { it as? JsonObject }
                    .firstOrNull { it.str("currency") == "USD" }
                    ?.str("amount")
                    ?.let(::cents)
            }.getOrNull()
        val email = account.str("email") ?: name
        return HostingAccount(
            label = credit?.takeIf { it > 0 }?.let { "$email, ${formatPrice(it, "USD")} credit" } ?: email,
            // An order is an invoice: it needs no credit first.
            canCreate = true,
        )
    }

    override suspend fun plans(
        token: String,
        minMemoryMb: Int,
    ): List<HostingPlan> =
        catalog(token)
            .mapNotNull { item ->
                val packageId = item.long("package_id") ?: return@mapNotNull null
                val memory = item.int("memory_mb") ?: return@mapNotNull null
                if (memory < minMemoryMb) return@mapNotNull null
                val image = templateOption(item) ?: return@mapNotNull null
                val monthly =
                    item
                        .arr("pricing")
                        .mapNotNull { it as? JsonObject }
                        .firstOrNull { it.int("term") == 1 && it.str("period") == "month" }
                        ?: return@mapNotNull null
                val pricingId = monthly.long("pricing_id") ?: return@mapNotNull null
                val price = (monthly.str("renew") ?: monthly.str("price"))?.let(::cents) ?: return@mapNotNull null
                val regions =
                    item
                        .arr("module_groups")
                        .mapNotNull { it as? JsonObject }
                        .mapNotNull { g ->
                            val groupId = g.long("id") ?: return@mapNotNull null
                            val label = g.str("name").orEmpty().ifBlank { groupId.toString() }
                            HostingRegion(groupId.toString(), label, coordinatesOf(label))
                        }.ifEmpty { listOf(HostingRegion(ANY_REGION, "United States", US)) }
                HostingPlan(
                    id = planId(packageId, pricingId, image),
                    memoryMb = memory,
                    cpus = item.int("cpu") ?: 0,
                    diskGb = item.int("disk_gb") ?: 0,
                    transferGb = item.int("bandwidth_gb")?.takeIf { it > 0 },
                    monthlyPriceCents = price,
                    currency = monthly.str("currency") ?: "USD",
                    regions = regions,
                    disk = DiskKind.named(item.str("name"), item.str("order_form_name"), regions.joinToString(" ") { it.name }),
                )
            }.sortedWith(compareBy({ it.monthlyPriceCents }, { it.memoryMb }))

    private suspend fun catalog(token: String): List<JsonObject> {
        val items = mutableListOf<JsonObject>()
        var offset = 0
        // Each item carries its templates and options, so a full page can pass the app's cap on a
        // provider answer: ask again for fewer, down to one at a time.
        var limit = CATALOG_PAGE
        while (offset < CATALOG_MAX) {
            val page =
                try {
                    call(token, "GET", "/ordering/catalog?limit=$limit&offset=$offset")
                } catch (e: ResponseTooLargeException) {
                    if (limit == 1) throw e
                    limit = (limit / 4).coerceAtLeast(1)
                    continue
                }
            val got = page.arr("items").mapNotNull { it as? JsonObject }
            items += got
            offset += got.size
            if (page.obj("pagination").bool("has_more") != true || got.isEmpty()) break
        }
        return items
    }

    override suspend fun create(
        token: String,
        request: MachineRequest,
    ): Machine {
        val plan = PlanId.parse(request.planId) ?: throw HostingException(0, "Unknown plan ${request.planId}")
        val body =
            buildJsonObject {
                put("package_id", plan.packageId)
                put("pricing_id", plan.pricingId)
                put("hostname", request.name)
                request.regionId.toLongOrNull()?.let { put("module_group_id", it) }
                putJsonObject("config_options") { put(plan.templateOption, IMAGE) }
            }.toString()
        val order = confirmed(token, "POST", "/ordering/submit", body, idempotencyHeader = true).obj("data")
        val serviceId =
            order.long("service_id")
                ?: order.arr("service_ids").firstNotNullOfOrNull { (it as? JsonPrimitive)?.longOrNull }
                ?: order.arr("virtual_machines").firstNotNullOfOrNull { (it as? JsonObject).long("id") }
                ?: throw HostingException(0, "$name did not say which server it made")
        val invoiceId = order.obj("invoice").long("invoice_id")
        val owed = order.obj("invoice").str("balance_due")?.let(::cents) ?: 0
        val paymentUrl = if (invoiceId != null && owed > 0) checkout(token, invoiceId) else null
        return Machine(serviceId.toString(), if (paymentUrl != null) Machine.Status.AWAITING_PAYMENT else Machine.Status.CREATING, null, paymentUrl)
    }

    override suspend fun machine(
        token: String,
        machineId: String,
    ): Machine? {
        val vm = vmOrNull(token, machineId) ?: return null
        val ipv4 =
            vm
                .arr("ips")
                .mapNotNull { it as? JsonObject }
                .firstOrNull { it.str("type") == "v4" }
                ?.str("ip")
        val status =
            when (vm.str("provisioning_state")) {
                "ready" -> if (runtimeState(token, machineId) == "stopped") Machine.Status.STOPPED else Machine.Status.RUNNING
                "provisioning" -> Machine.Status.CREATING
                "pending", "on_hold", "suspended" -> null
                else -> Machine.Status.OTHER
            }
        if (status != null) return Machine(machineId, status, ipv4)
        // Waiting on the host: an open invoice is what it waits for, else its own review.
        val url = openInvoice(token, machineId)?.let { checkout(token, it) }
        return Machine(machineId, if (url != null) Machine.Status.AWAITING_PAYMENT else Machine.Status.CREATING, ipv4, url)
    }

    /**
     * `GET /vm/{id}/bandwidth`: the host's synced count (`used_bytes`) against the package's cap
     * (`limit_gb`, GB of 1000). The API doesn't say when the count starts over, so no pace.
     */
    override suspend fun transfer(
        token: String,
        deployment: Deployment,
    ): TransferUsage? {
        val response = send(token, "GET", "/vm/${deployment.machineId}/bandwidth")
        if (response.status == 404) return null
        val data = parse(response).obj("data") ?: return null
        val used = data.long("used_bytes") ?: return null
        return TransferUsage(
            usedBytes = used,
            includedBytes = data.long("limit_gb")?.takeIf { it > 0 }?.let { (it * GB).roundToLong() },
        )
    }

    /** The VM, or null once it's gone: unknown to the host, or canceled. */
    private suspend fun vmOrNull(
        token: String,
        machineId: String,
    ): JsonObject? {
        val response = send(token, "GET", "/vm/$machineId")
        if (response.status == 404) return null
        val vm = parse(response).obj("data") ?: return null
        return vm.takeUnless { it.str("service_status") == "canceled" || it.str("provisioning_state") == "canceled" }
    }

    /** The hypervisor's power state (`running`, `stopped`, `locked`), or null when the host can't read it now. */
    private suspend fun runtimeState(
        token: String,
        machineId: String,
    ): String? =
        runCatching {
            call(token, "GET", "/vm/$machineId/summary")
                .obj("data")
                .obj("runtime")
                .str("state")
        }.getOrNull()

    private suspend fun openInvoice(
        token: String,
        machineId: String,
    ): Long? =
        call(token, "GET", "/vm/$machineId/payments")
            .arr("items")
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("invoice_status") == "open" || it.str("invoice_status") == "past_due" }
            ?.long("id")

    /**
     * A BTCPay checkout for [invoiceId], or null when account credit paid it (or it was paid).
     * The same checkout is reused until it expires.
     */
    private suspend fun checkout(
        token: String,
        invoiceId: Long,
    ): String? {
        checkouts[invoiceId]?.let { (url, expires) -> if (expires == null || expires > now() + 60) return url }
        val body =
            buildJsonObject {
                put("gateway", "btcpay_server")
                put("idempotency_key", idempotencyKey())
            }.toString()
        val data = confirmed(token, "POST", "/payment/$invoiceId/checkout", body).obj("data")
        if (data.str("status") == "paid") {
            checkouts.remove(invoiceId)
            return null
        }
        val url = data.str("checkout_url")?.let(::absolute) ?: throw HostingException(0, "$name did not send a checkout for invoice $invoiceId")
        checkouts[invoiceId] = url to data.str("expires_at")?.let(::epochSeconds)
        return url
    }

    override suspend fun install(
        token: String,
        machineId: String,
        userData: String,
    ) {
        val cloudInit = SetupScript.cloudConfig(userData)
        if (cloudInit.length > MAX_CLOUD_INIT) throw HostingException(0, "The setup is ${cloudInit.length} bytes, over $name's $MAX_CLOUD_INIT")
        val body = buildJsonObject { put("cloudInit", cloudInit) }.toString()

        // The host lints it first; a refusal names each rule it broke.
        val lint = send(token, "POST", "/virtual-machines/$machineId/cloud-init/validate", body)
        if (lint.status == 422) throw lintError(lint)
        parse(lint)

        confirmed(token, "PATCH", "/virtual-machines/$machineId/cloud-init", body, idempotencyHeader = true)

        // A reinstall needs the VM off, and gives it a clean disk whose first boot reads the seed.
        if (runtimeState(token, machineId) != "stopped") {
            call(token, "PATCH", "/vm/$machineId/stop")
            waitFor("Stopping", pollMs, ACTION_MS) { true.takeIf { runCatching { runtimeState(token, machineId) }.getOrNull() == "stopped" } }
        }
        val reinstall =
            confirmed(
                token,
                "PATCH",
                "/vm/$machineId/reinstall",
                buildJsonObject { put("template", IMAGE) }.toString(),
                idempotencyHeader = true,
            ).obj("data")
        reinstall.long("job_id")?.let { awaitJob(token, machineId, it, "The reinstall") }
        awaitRunning(token, machineId)
    }

    override suspend fun destroy(
        token: String,
        machineId: String,
    ) {
        val vm = vmOrNull(token, machineId) ?: return
        // Never paid: the host holds an order, not a server. Canceling the order drops both.
        if (vm.str("provisioning_state") == "pending") {
            val invoice = openInvoice(token, machineId)
            val order =
                invoice?.let { id ->
                    call(token, "GET", "/orders?status=pending&limit=100")
                        .arr("items")
                        .mapNotNull { it as? JsonObject }
                        .firstOrNull { it.long("invoice_id") == id }
                        ?.long("order_id")
                }
            if (order != null) {
                call(token, "POST", "/orders/$order/cancel", headers = mapOf(IDEMPOTENCY to idempotencyKey()))
                return
            }
        }
        val body =
            buildJsonObject {
                put("immediate", true)
                put("reason", "Destroyed from Amethyst")
            }.toString()
        confirmed(token, "POST", "/vm/$machineId/cancel", body, idempotencyHeader = true)
    }

    override suspend fun reboot(
        token: String,
        machineId: String,
    ) {
        call(token, "PATCH", "/vm/$machineId/restart", headers = mapOf(IDEMPOTENCY to idempotencyKey()))
        delay(pollMs)
        awaitRunning(token, machineId)
    }

    private suspend fun awaitRunning(
        token: String,
        machineId: String,
    ) {
        var started = false
        waitFor("Starting", pollMs, ACTION_MS) {
            when (runtimeState(token, machineId)) {
                "running" -> {
                    true
                }

                "stopped" -> {
                    if (!started) {
                        call(token, "PATCH", "/vm/$machineId/start")
                        started = true
                    }
                    null
                }

                else -> {
                    null
                }
            }
        }
    }

    override suspend fun snapshot(
        token: String,
        machineId: String,
        name: String,
    ) {
        val job =
            call(token, "POST", "/vm/$machineId/snapshots", buildJsonObject { put("name", name) }.toString(), mapOf(IDEMPOTENCY to idempotencyKey()))
                .obj("data")
                .long("job_id")
                ?: throw HostingException(0, "${this.name} did not start the snapshot")
        awaitJob(token, machineId, job, "The snapshot")
    }

    override suspend fun snapshots(
        token: String,
        machineId: String,
    ): List<MachineSnapshot> =
        call(token, "GET", "/vm/$machineId/snapshots?limit=100")
            .arr("items")
            .mapNotNull { it as? JsonObject }
            .filter { it.str("kind") == "snapshot" }
            .mapNotNull { item ->
                val handle = item.str("backup_id") ?: item.str("snapshot_id") ?: return@mapNotNull null
                MachineSnapshot(
                    id = "$machineId$SNAPSHOT_SEPARATOR$handle",
                    name = item.str("name").orEmpty(),
                    createdAt = item.long("created_epoch") ?: item.str("created_at")?.let(::epochSeconds),
                    sizeGb = item.long("size_bytes")?.let { it / GB },
                    ready = true,
                )
            }.sortedByDescending { it.createdAt ?: 0 }

    override suspend fun deleteSnapshot(
        token: String,
        snapshotId: String,
    ) {
        val machineId = snapshotId.substringBefore(SNAPSHOT_SEPARATOR)
        val handle = snapshotId.substringAfter(SNAPSHOT_SEPARATOR, "")
        if (handle.isEmpty()) throw HostingException(0, "Unknown snapshot $snapshotId")
        val there = runCatching { snapshots(token, machineId).any { it.id == snapshotId } }.getOrDefault(true)
        if (!there) return
        confirmed(token, "POST", "/vm/$machineId/snapshots/delete", buildJsonObject { put("backup_id", handle) }.toString(), idempotencyHeader = true)
    }

    /**
     * Orders the package change, which the host bills prorated and applies once paid. Paid from
     * credit, this waits for the new memory; otherwise it stops with the checkout to pay.
     */
    override suspend fun resize(
        token: String,
        machineId: String,
        planId: String,
    ) {
        val plan = PlanId.parse(planId) ?: throw HostingException(0, "Unknown plan $planId")
        val options = call(token, "GET", "/vm/$machineId/upgrade-options").obj("data")
        options.str("blocked_reason")?.let { throw HostingException(409, "$name can't change the size now: ${it.replace('_', ' ')}") }
        val target =
            options
                .arr("upgradable")
                .mapNotNull { it as? JsonObject }
                .firstOrNull { o -> o.arr("terms").any { (it as? JsonObject).str("pricing_ref") == plan.pricingId.toString() } }
                ?: throw HostingException(0, "$name doesn't offer that size for this server")
        val body =
            buildJsonObject {
                put("pricing_ref", plan.pricingId.toString())
                put("idempotency_key", idempotencyKey())
            }.toString()
        val change = confirmed(token, "PATCH", "/vm/$machineId/upgrade", body).obj("data")
        val invoiceId = change.long("invoice_id") ?: throw HostingException(0, "$name did not bill the new size")
        checkout(token, invoiceId)?.let { url ->
            throw HostingException(402, "Pay $name's invoice for the new size: $url. It resizes the server once it is paid.")
        }
        val memory = target.int("memory_mb")
        waitFor("Resizing", pollMs, LONG_JOB_MS) {
            val vm = vmOrNull(token, machineId) ?: throw HostingException(404, "The server is gone")
            true.takeIf { (memory == null || vm.obj("specs").int("memory_mb") == memory) && runtimeState(token, machineId) == "running" }
        }
    }

    private suspend fun awaitJob(
        token: String,
        machineId: String,
        jobId: Long,
        what: String,
    ) {
        waitFor(what, pollMs, LONG_JOB_MS) {
            val job = call(token, "GET", "/vm/$machineId/jobs/$jobId").obj("data")
            when (job.str("status")) {
                "completed" -> true
                "failed", "canceled" -> throw HostingException(0, "$what failed at $name: ${job.str("error") ?: job.str("status")}")
                else -> null
            }
        }
    }

    /**
     * A call the host gates on the user's yes: it answers 409 `confirmation_required` with a
     * single-use id, and runs when the identical request comes again with it.
     */
    private suspend fun confirmed(
        token: String,
        method: String,
        path: String,
        body: String? = null,
        idempotencyHeader: Boolean = false,
    ): JsonObject {
        val headers = if (idempotencyHeader) mapOf(IDEMPOTENCY to idempotencyKey()) else emptyMap()
        val first = send(token, method, path, body, headers)
        if (first.status != 409) return parse(first)
        val confirmation = confirmationId(first) ?: throw error(first)
        return parse(send(token, method, path, body, headers + (CONFIRM to confirmation)))
    }

    private suspend fun call(
        token: String,
        method: String,
        path: String,
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): JsonObject = parse(send(token, method, path, body, headers))

    /**
     * One request, sent again after the wait the host asks for while the VM is locked or busy.
     *
     * A confirmation is single use: when the host fails a confirmed call (a 502
     * `upstream_failure` from its cloud-init apply) and spends the confirmation, the retry comes
     * back as a fresh `confirmation_required`. The failure is then what the user needs to read.
     */
    private suspend fun send(
        token: String,
        method: String,
        path: String,
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): HostingHttpResponse {
        var attempt = 0
        var failed: HostingHttpResponse? = null
        while (true) {
            val response = http.request(method, "$api$path", body, headers + ("Authorization" to "Bearer $token"))
            if (failed != null && CONFIRM in headers && response.status == 409 && confirmationId(response) != null) return failed
            val retry = retryAfterSeconds(response)
            if (retry == null || ++attempt > RETRIES) return response
            failed = response
            delay(retry.coerceIn(1, 60) * 1000L)
        }
    }

    private fun retryAfterSeconds(response: HostingHttpResponse): Long? {
        if (response.status != 429 && response.status != 409 && response.status < 500) return null
        val error = errorOf(response)
        val code = error.str("error_code") ?: error.str("code")
        if (response.status != 429 && code !in RETRYABLE) return null
        return error.long("retry_after_seconds") ?: response.headers["retry-after"]?.toLongOrNull() ?: 15
    }

    private fun parse(response: HostingHttpResponse): JsonObject {
        if (!response.isSuccessful) throw error(response)
        return runCatching { JSON.parseToJsonElement(response.body).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
    }

    private fun errorOf(response: HostingHttpResponse): JsonObject? = runCatching { JSON.parseToJsonElement(response.body).jsonObject.obj("error") }.getOrNull()

    private fun error(response: HostingHttpResponse): HostingException {
        val error = errorOf(response)
        val code = error.str("error_code") ?: error.str("code")
        val said = error.str("message")
        val message =
            when {
                response.status == 401 -> "$name refused the key: make a new one with the Full scope"

                // A 403 is the key's scope only when the host says so: an account or order rule
                // refuses with one too, and its own words are what the user needs then.
                // Its words for an Operate key: "This API key is not authorized for this endpoint".
                response.status == 403 && listOfNotNull(code, said).any { w -> w.lowercase().let { "scope" in it || "key" in it } } -> "$name refused the key for this: it needs the Full scope" + (said?.let { " ($it)" } ?: "")

                response.status == 403 -> "$name refused this: " + (listOfNotNull(said, code?.let { "($it)" }).joinToString(" ").ifBlank { "HTTP 403" })

                response.status >= 500 -> "$name failed to do it: " + (listOfNotNull(said, code?.let { "($it)" }).joinToString(" ").ifBlank { "HTTP ${response.status}" })

                else -> said ?: code ?: "HTTP ${response.status}"
            }
        return HostingException(response.status, message)
    }

    private fun lintError(response: HostingHttpResponse): HostingException {
        val report = runCatching { JSON.parseToJsonElement(response.body).jsonObject }.getOrNull()
        val findings =
            findAll(report, "findings")
                .flatMap { (it as? JsonArray).orEmpty() }
                .mapNotNull { f -> (f as? JsonObject)?.let { "${it.str("code")}: ${it.str("message")}" + (it.int("line")?.let { l -> " (line $l)" } ?: "") } }
        return HostingException(422, "$name refused the setup: " + findings.ifEmpty { listOf(errorOf(response).str("message") ?: "policy") }.joinToString("; "))
    }

    companion object {
        const val ID = "sovereignhybrid"

        /** Catalog items asked for at once, before [catalog] falls back to fewer. */
        private const val CATALOG_PAGE = 100

        /** Where [catalog] stops, however many more the host says it has. */
        private const val CATALOG_MAX = 1000

        /** The OS: Ubuntu 24.04, which the setup script is written for. */
        const val IMAGE = "ubuntu2404-cloud"

        /** The cloud-init endpoint's cap, after its own normalization. */
        const val MAX_CLOUD_INIT = 12_288

        /** A region id when a plan names no place: the order then takes the package's default. */
        const val ANY_REGION = "any"

        private const val IDEMPOTENCY = "Idempotency-Key"
        private const val CONFIRM = "X-User-Api-Confirm"
        private const val SNAPSHOT_SEPARATOR = '/'
        private const val RETRIES = 5
        private const val ACTION_MS = 15 * 60_000L
        private const val LONG_JOB_MS = 60 * 60_000L
        private const val GB = 1_000_000_000.0
        private val RETRYABLE = setOf("vm_locked", "upstream_failure", "rate_limited")
        private val JSON = Json { ignoreUnknownKeys = true }

        // Where its compute sites are (sovereignhybridcompute.com/about/sites), roughly: the
        // states, not the towns, which it doesn't publish.
        private val TEXAS = Coordinates(31.0, -99.0)
        private val KANSAS = Coordinates(38.5, -98.0)
        private val US = Coordinates(35.0, -98.5)

        internal fun coordinatesOf(label: String): Coordinates? {
            val words = label.uppercase().split(Regex("[^A-Z]+")).toSet()
            return when {
                "TX" in words || "TEXAS" in words -> TEXAS
                "KS" in words || "KANSAS" in words -> KANSAS
                else -> null
            }
        }

        internal fun planId(
            packageId: Long,
            pricingId: Long,
            templateOption: String,
        ) = "$packageId:$pricingId:$templateOption"

        /**
         * The key of the plan's Operating System option, whose value picks the image: its numeric
         * id when the catalog lists it (as `/ordering/submit` asks), else the `template` name the
         * older order path takes. Null when the plan doesn't offer [IMAGE].
         */
        internal fun templateOption(item: JsonObject): String? {
            val options = item["config_options"]
            val entries: List<Pair<String?, JsonObject>> =
                when (options) {
                    is JsonArray -> options.mapNotNull { o -> (o as? JsonObject)?.let { null to it } }
                    is JsonObject -> options.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }
                    else -> emptyList()
                } +
                    // The live catalog lists them per billing term instead:
                    // `available_config_options: [{pricing_id, term, period, options: [...]}]`.
                    item
                        .arr("available_config_options")
                        .mapNotNull { it as? JsonObject }
                        .flatMap { term -> term.arr("options").mapNotNull { o -> (o as? JsonObject)?.let { null to it } } }
            val template =
                entries.firstOrNull { (_, o) ->
                    listOf("name", "key", "option_name", "label").any { k ->
                        o.str(k)?.lowercase()?.let { it == "template" || it == "operating system" } == true
                    }
                }
            if (template == null) {
                // No option listed: the package's own template, when it's the image.
                val default = item.str("template") ?: item.obj("image").str("name")
                return if (default == null || default == IMAGE) "template" else null
            }
            if (IMAGE !in template.second.toString()) return null
            val (key, option) = template
            return option.str("id") ?: option.str("option_id") ?: key ?: "template"
        }

        /** "7.32" in cents. */
        internal fun cents(amount: String): Long? {
            val parts = amount.trim().split('.')
            val whole = parts[0].toLongOrNull() ?: return null
            val fraction =
                parts
                    .getOrNull(1)
                    .orEmpty()
                    .padEnd(2, '0')
                    .take(2)
                    .toLongOrNull() ?: return null
            return whole * 100 + fraction
        }

        private fun epochSeconds(iso: String): Long? = runCatching { Instant.parse(iso).epochSeconds }.getOrNull()

        private fun idempotencyKey(): String = Random.nextBytes(16).toHexKey()

        /** The id a 409 `confirmation_required` carries, wherever in the body it is mirrored. */
        internal fun confirmationId(response: HostingHttpResponse): String? {
            val json = runCatching { JSON.parseToJsonElement(response.body) }.getOrNull() ?: return null
            return findAll(json, "confirmation_id").firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { id -> id.isNotBlank() } }
        }

        private fun findAll(
            element: JsonElement?,
            key: String,
        ): List<JsonElement> =
            when (element) {
                is JsonObject -> element.entries.flatMap { (k, v) -> (if (k == key) listOf(v) else emptyList()) + findAll(v, key) }
                is JsonArray -> element.flatMap { findAll(it, key) }
                else -> emptyList()
            }

        private fun absolute(url: String) = if (url.startsWith("/")) "https://blesta.sovereignhybridcompute.com$url" else url
    }

    private data class PlanId(
        val packageId: Long,
        val pricingId: Long,
        val templateOption: String,
    ) {
        companion object {
            fun parse(id: String): PlanId? {
                val parts = id.split(':')
                if (parts.size != 3) return null
                return PlanId(parts[0].toLongOrNull() ?: return null, parts[1].toLongOrNull() ?: return null, parts[2])
            }
        }
    }
}

private fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

private fun JsonObject?.arr(key: String): List<JsonElement> = (this?.get(key) as? JsonArray).orEmpty()

private fun JsonObject?.prim(key: String): JsonPrimitive? = this?.get(key) as? JsonPrimitive

private fun JsonObject?.str(key: String): String? = prim(key)?.contentOrNull

private fun JsonObject?.int(key: String): Int? = prim(key)?.intOrNull

private fun JsonObject?.long(key: String): Long? = prim(key)?.longOrNull

private fun JsonObject?.bool(key: String): Boolean? = prim(key)?.contentOrNull?.toBooleanStrictOrNull()
