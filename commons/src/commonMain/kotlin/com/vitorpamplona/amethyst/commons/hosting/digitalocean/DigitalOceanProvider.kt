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
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

/**
 * DigitalOcean's API v2 (https://docs.digitalocean.com/reference/api/): droplets on Ubuntu 24.04
 * running the setup script as `user_data`. The token is a personal access token the user makes
 * (read and write scopes) and pastes. OAuth sign-in waits for an OAuth app registered for Amethyst.
 */
class DigitalOceanProvider(
    private val http: HostingHttp,
    private val api: String = "https://api.digitalocean.com/v2",
) : HostingProvider {
    override val id = ID
    override val name = "DigitalOcean"
    override val signUpUrl = "https://cloud.digitalocean.com/registrations/new"
    override val tokenUrl = "https://cloud.digitalocean.com/account/api/tokens/new"
    override val billingUrl = "https://cloud.digitalocean.com/account/billing"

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
            }
        return machineOf(call(token, "POST", "/droplets", body.toString()).obj("droplet"))
    }

    override suspend fun machine(
        token: String,
        machineId: String,
    ): Machine? {
        val response = http.request("GET", "$api/droplets/$machineId", headers = auth(token))
        if (response.status == 404) return null
        return machineOf(parse(response).obj("droplet"))
    }

    override suspend fun destroy(
        token: String,
        machineId: String,
    ) {
        val response = http.request("DELETE", "$api/droplets/$machineId", headers = auth(token))
        if (response.status != 404 && !response.isSuccessful) throw error(response)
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
