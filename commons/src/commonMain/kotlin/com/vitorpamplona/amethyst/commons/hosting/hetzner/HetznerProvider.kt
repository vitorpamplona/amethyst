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

import com.vitorpamplona.amethyst.commons.hosting.HostingAccount
import com.vitorpamplona.amethyst.commons.hosting.HostingException
import com.vitorpamplona.amethyst.commons.hosting.HostingHttp
import com.vitorpamplona.amethyst.commons.hosting.HostingHttpResponse
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.HostingProvider
import com.vitorpamplona.amethyst.commons.hosting.HostingRegion
import com.vitorpamplona.amethyst.commons.hosting.Machine
import com.vitorpamplona.amethyst.commons.hosting.MachineRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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
) : HostingProvider {
    override val id = ID
    override val name = "Hetzner"
    override val signUpUrl = "https://accounts.hetzner.com/signUp"
    override val tokenUrl = "https://console.hetzner.cloud/projects"
    override val billingUrl = "https://accounts.hetzner.com/invoice"

    /** A token has no account to read, so one cheap read proves it works; a read-only one fails at create. */
    override suspend fun account(token: String): HostingAccount {
        call(token, "GET", "/servers?per_page=1")
        return HostingAccount(label = "Hetzner Cloud", canCreate = true)
    }

    override suspend fun plans(
        token: String,
        minMemoryMb: Int,
    ): List<HostingPlan> {
        val cities =
            call(token, "GET", "/locations")
                .arr("locations")
                .map { it.jsonObject }
                .associate { l -> l.str("name").orEmpty() to listOfNotNull(l.str("city"), l.str("country")).joinToString(", ").ifEmpty { l.str("name").orEmpty() } }
        return call(token, "GET", "/server_types?per_page=50")
            .arr("server_types")
            .map { it.jsonObject }
            .filter { it.bool("deprecated") != true && it["deprecation"].let { d -> d == null || d !is JsonObject } }
            .filter { ((it.dbl("memory") ?: 0.0) * 1024).roundToInt() >= minMemoryMb }
            .flatMap { type -> plansOf(type, cities) }
            .sortedWith(compareBy({ it.monthlyPriceCents }, { it.memoryMb }))
    }

    private fun plansOf(
        type: JsonObject,
        cities: Map<String, String>,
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
                    regions = prices.mapNotNull { it.str("location") }.map { HostingRegion(it, cities[it] ?: it) },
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

    override suspend fun destroy(
        token: String,
        machineId: String,
    ) {
        val response = http.request("DELETE", "$api/servers/$machineId", headers = auth(token))
        if (response.status != 404 && !response.isSuccessful) throw error(response)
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
        val message =
            runCatching {
                JSON
                    .parseToJsonElement(response.body)
                    .jsonObject
                    .obj("error")
                    .str("message")
            }.getOrNull()
        return HostingException(response.status, message ?: "HTTP ${response.status}")
    }

    companion object {
        const val ID = "hetzner"
        const val IMAGE = "ubuntu-24.04"
        private const val GIB = 1024L * 1024 * 1024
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
