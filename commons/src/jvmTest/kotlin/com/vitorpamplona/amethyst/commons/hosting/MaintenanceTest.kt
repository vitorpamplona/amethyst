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

import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance.MaintenanceException
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance.Problem
import com.vitorpamplona.amethyst.commons.hosting.digitalocean.DigitalOceanProvider
import com.vitorpamplona.amethyst.commons.hosting.hetzner.HetznerProvider
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Restart, snapshots and sizes through each host, against small fakes that act the way the hosts'
 * API references (godo, hcloud-go and the hosts' OpenAPI specs) say: actions finish later, a resize
 * needs the machine off, a graceful shutdown may hang.
 */
class MaintenanceTest {
    /** A droplet whose actions finish on the first poll, applying what they do. */
    private class FakeDigitalOcean(
        var status: String = "active",
        val shutdownHangs: Boolean = false,
    ) {
        var size = "s-1vcpu-1gb"
        val snapshots = mutableListOf<String>()
        val actions = mutableMapOf<Int, String>()
        val bodies = mutableListOf<String>()
        val deleted = mutableListOf<String>()

        val http = ScriptedHttp(answers = ::answer)

        fun answer(
            method: String,
            url: String,
            body: String?,
        ): HostingHttpResponse {
            val path = url.removePrefix("https://api.digitalocean.com/v2")
            return when {
                method == "GET" && path == "/droplets/42" -> {
                    HostingHttpResponse(200, """{"droplet":{"id":42,"status":"$status"}}""")
                }

                method == "POST" && path == "/droplets/42/actions" -> {
                    bodies += body!!
                    val type =
                        Json
                            .parseToJsonElement(body)
                            .jsonObject["type"]!!
                            .jsonPrimitive.content
                    val id = actions.size + 1
                    actions[id] = body
                    if (type == "resize") check(status == "off") { "DigitalOcean resizes only a droplet that is off" }
                    HostingHttpResponse(201, """{"action":{"id":$id,"status":"in-progress","type":"$type"}}""")
                }

                method == "GET" && path.startsWith("/actions/") -> {
                    val body = actions.getValue(path.removePrefix("/actions/").toInt())
                    val json = Json.parseToJsonElement(body).jsonObject
                    when (json["type"]!!.jsonPrimitive.content) {
                        "shutdown" -> if (!shutdownHangs) status = "off"
                        "power_off" -> status = "off"
                        "power_on" -> status = "active"
                        "resize" -> size = json["size"]!!.jsonPrimitive.content
                        "snapshot" -> snapshots += json["name"]!!.jsonPrimitive.content
                    }
                    HostingHttpResponse(200, """{"action":{"id":1,"status":"completed"}}""")
                }

                method == "GET" && path.startsWith("/droplets/42/snapshots") -> {
                    val images = snapshots.mapIndexed { i, n -> """{"id":${100 + i},"name":"$n","created_at":"2026-12-22T1$i:00:00Z","size_gigabytes":1.5,"status":"available"}""" }
                    HostingHttpResponse(200, """{"snapshots":[${images.joinToString()}]}""")
                }

                method == "DELETE" && path.startsWith("/snapshots/") -> {
                    deleted += path.removePrefix("/snapshots/")
                    HostingHttpResponse(204, "")
                }

                else -> {
                    HostingHttpResponse(404, """{"message":"not here: $method $path"}""")
                }
            }
        }
    }

    @Test
    fun digitalOceanResizesWithTheDiskKeptAndStartsItAgain() =
        runTest {
            val host = FakeDigitalOcean()
            DigitalOceanProvider(host.http, pollMs = 1).resize("tok", "42", "s-2vcpu-2gb")
            assertEquals("s-2vcpu-2gb", host.size)
            assertEquals("active", host.status)
            val types =
                host.bodies.map {
                    Json
                        .parseToJsonElement(it)
                        .jsonObject["type"]!!
                        .jsonPrimitive.content
                }
            assertEquals(listOf("shutdown", "resize", "power_on"), types)
            assertTrue("\"disk\":false" in host.bodies[1], "processors and memory only: it can come back down")
        }

    @Test
    fun digitalOceanCutsThePowerWhenTheShutdownHangs() =
        runTest {
            val host = FakeDigitalOcean(shutdownHangs = true)
            DigitalOceanProvider(host.http, pollMs = 1_000).resize("tok", "42", "s-2vcpu-2gb")
            val types =
                host.bodies.map {
                    Json
                        .parseToJsonElement(it)
                        .jsonObject["type"]!!
                        .jsonPrimitive.content
                }
            assertEquals(listOf("shutdown", "power_off", "resize", "power_on"), types)
        }

    @Test
    fun digitalOceanRebootsAndKeepsSnapshots() =
        runTest {
            val host = FakeDigitalOcean()
            val provider = DigitalOceanProvider(host.http, pollMs = 1)
            provider.reboot("tok", "42")
            assertTrue("\"type\":\"reboot\"" in host.bodies.single())
            provider.snapshot("tok", "42", "first")
            provider.snapshot("tok", "42", "second")
            val listed = provider.snapshots("tok", "42")
            assertEquals(listOf("second", "first"), listed.map { it.name }, "newest first")
            assertEquals(1.5, listed.first().sizeGb)
            assertTrue(listed.first().createdAt!! > listed.last().createdAt!!)
            provider.deleteSnapshot("tok", "101")
            assertEquals(listOf("101"), host.deleted)
        }

    @Test
    fun aFailedActionSaysSo() =
        runTest {
            val http =
                ScriptedHttp { method, url, _ ->
                    when {
                        method == "POST" -> HostingHttpResponse(201, """{"action":{"id":7,"status":"in-progress"}}""")
                        url.endsWith("/actions/7") -> HostingHttpResponse(200, """{"action":{"id":7,"status":"errored"}}""")
                        else -> HostingHttpResponse(404, "{}")
                    }
                }
            val failed = assertFailsWith<HostingException> { DigitalOceanProvider(http, pollMs = 1).reboot("tok", "42") }
            assertTrue("reboot" in failed.message!!)
        }

    /** A Hetzner server whose actions succeed on the first poll. */
    private class FakeHetzner(
        var status: String = "running",
    ) {
        var type = "cx22"
        val calls = mutableListOf<String>()
        val bodies = mutableMapOf<String, String>()
        var actions = 0

        val http =
            ScriptedHttp { method, url, body ->
                val path = url.removePrefix("https://api.hetzner.cloud/v1")
                when {
                    method == "GET" && path == "/servers/9" -> {
                        HostingHttpResponse(200, """{"server":{"id":9,"status":"$status"}}""")
                    }

                    method == "POST" && path.startsWith("/servers/9/actions/") -> {
                        val command = path.removePrefix("/servers/9/actions/")
                        calls += command
                        bodies[command] = body.orEmpty()
                        when (command) {
                            "shutdown", "poweroff" -> {
                                status = "off"
                            }

                            "poweron" -> {
                                status = "running"
                            }

                            "change_type" -> {
                                check(status == "off") { "server_not_stopped" }
                                type =
                                    Json
                                        .parseToJsonElement(body!!)
                                        .jsonObject["server_type"]!!
                                        .jsonPrimitive.content
                            }
                        }
                        actions++
                        val image = if (command == "create_image") ""","image":{"id":555,"status":"creating"}""" else ""
                        HostingHttpResponse(201, """{"action":{"id":$actions,"command":"$command","status":"running"}$image}""")
                    }

                    method == "GET" && path.startsWith("/actions/") -> {
                        HostingHttpResponse(200, """{"action":{"status":"success"}}""")
                    }

                    method == "GET" && path.startsWith("/images?") -> {
                        HostingHttpResponse(
                            200,
                            """{"images":[{"id":555,"type":"snapshot","status":"available","description":"amethyst-x","created":"2026-12-22T10:00:00+00:00","image_size":0.9,"labels":{"amethyst-server":"9"}}]}""",
                        )
                    }

                    else -> {
                        HostingHttpResponse(404, """{"error":{"code":"not_found","message":"$method $path"}}""")
                    }
                }
            }
    }

    @Test
    fun hetznerChangesTypeWhileOffWithoutGrowingTheDisk() =
        runTest {
            val host = FakeHetzner()
            HetznerProvider(host.http, pollMs = 1).resize("tok", "9", "cx32")
            assertEquals(listOf("shutdown", "change_type", "poweron"), host.calls)
            assertEquals("cx32", host.type)
            assertTrue("\"upgrade_disk\":false" in host.bodies.getValue("change_type"))
            assertEquals("running", host.status)
        }

    @Test
    fun hetznerLabelsEachSnapshotWithItsServer() =
        runTest {
            val host = FakeHetzner()
            val provider = HetznerProvider(host.http, pollMs = 1)
            provider.snapshot("tok", "9", "amethyst-x")
            val body = Json.parseToJsonElement(host.bodies.getValue("create_image")).jsonObject
            assertEquals("snapshot", body["type"]!!.jsonPrimitive.content)
            assertEquals("9", body["labels"]!!.jsonObject["amethyst-server"]!!.jsonPrimitive.content)
            val listed = provider.snapshots("tok", "9")
            assertEquals("amethyst-x", listed.single().name)
            assertTrue(host.http.requests.any { "label_selector=amethyst-server%3D9" in it.second }, "only this server's")
            provider.reboot("tok", "9")
            assertEquals("reboot", host.calls.last())
        }

    // ---- the maintenance layer ----

    private val owner = "a".repeat(64)

    private val running =
        Deployment(
            providerId = DigitalOceanProvider.ID,
            machineId = "42",
            planId = "s-1vcpu-1gb",
            regionId = "nyc3",
            recipeId = "geode-personal",
            recipeVersion = "1",
            monthlyPriceCents = 600,
            currency = "USD",
            createdAt = 1,
            host = "203.0.113.7",
        )

    private fun plans() =
        """{"sizes":[
        {"slug":"s-1vcpu-512mb-10gb","memory":512,"vcpus":1,"disk":10,"transfer":0.5,"price_monthly":4.0,"regions":["nyc3"],"available":true},
        {"slug":"s-1vcpu-1gb","memory":1024,"vcpus":1,"disk":25,"transfer":1.0,"price_monthly":6.0,"regions":["nyc3"],"available":true},
        {"slug":"s-2vcpu-2gb","memory":2048,"vcpus":2,"disk":60,"transfer":3.0,"price_monthly":18.0,"regions":["nyc3"],"available":true},
        {"slug":"s-2vcpu-4gb","memory":4096,"vcpus":2,"disk":80,"transfer":4.0,"price_monthly":24.0,"regions":["sfo3"],"available":true}
        ]}"""

    private class RecordingSync : DeploymentSync {
        val published = mutableListOf<DeploymentRecord>()

        override suspend fun fetch(): DeploymentRecord? = published.lastOrNull()

        override suspend fun publish(record: DeploymentRecord) {
            published += record
        }
    }

    private fun maintenance(
        host: FakeDigitalOcean,
        vault: InMemoryVault,
        sync: DeploymentSync = RecordingSync(),
    ): PersonalServerMaintenance {
        val http =
            ScriptedHttp { method, url, body ->
                when {
                    url.contains("/regions") -> HostingHttpResponse(200, """{"regions":[{"slug":"nyc3","name":"New York 3"},{"slug":"sfo3","name":"San Francisco 3"}]}""")
                    url.contains("/sizes") -> HostingHttpResponse(200, plans())
                    else -> host.answer(method, url, body)
                }
            }
        return PersonalServerMaintenance(
            owner = owner,
            providers = listOf(DigitalOceanProvider(http, pollMs = 1)),
            secrets = HostingSecrets(vault),
            sync = sync,
            fetchStatus = { Result.failure(IllegalStateException("not asked")) },
            fetchLogs = { _, _ -> Result.failure(IllegalStateException("not asked")) },
            requestUpdate = { _, _ -> Result.failure(IllegalStateException("not asked")) },
        )
    }

    @Test
    fun theHostsCallsNeedTheTokenOnThisDevice() =
        runTest {
            val vault = InMemoryVault()
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            val elsewhere = maintenance(FakeDigitalOcean(), vault)
            assertEquals(Problem.SIGN_IN_HERE, assertFailsWith<MaintenanceException> { elsewhere.reboot() }.problem)
            assertEquals(Problem.SIGN_IN_HERE, assertFailsWith<MaintenanceException> { elsewhere.snapshot() }.problem)

            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running.copy(providerId = Deployment.EXISTING), 2))
            assertEquals(Problem.NOT_MANAGED, assertFailsWith<MaintenanceException> { elsewhere.reboot() }.problem)

            val none = maintenance(FakeDigitalOcean(), InMemoryVault())
            assertEquals(Problem.NO_SERVER, assertFailsWith<MaintenanceException> { none.logs() }.problem)
        }

    @Test
    fun sizesKeepTheRegionAndADiskThatFits() =
        runTest {
            val vault = InMemoryVault()
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            HostingSecrets(vault).saveToken(DigitalOceanProvider.ID, owner, "tok")
            val sizes = maintenance(FakeDigitalOcean(), vault).sizes()
            // Not the 10 GB disk (the 25 GB one stays), not the other region.
            assertEquals(listOf("s-1vcpu-1gb", "s-2vcpu-2gb"), sizes.map { it.id })
        }

    @Test
    fun aResizeIsKeptHereAndOnTheRelays() =
        runTest {
            val vault = InMemoryVault()
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            HostingSecrets(vault).saveToken(DigitalOceanProvider.ID, owner, "tok")
            val host = FakeDigitalOcean()
            val sync = RecordingSync()
            val maintenance = maintenance(host, vault, sync)

            assertEquals(Problem.BAD_PLAN, assertFailsWith<MaintenanceException> { maintenance.resize("s-1vcpu-512mb-10gb") }.problem)
            assertEquals("s-1vcpu-1gb", host.size, "nothing happened")

            val moved = maintenance.resize("s-2vcpu-2gb")
            assertEquals(1800, moved.monthlyPriceCents)
            assertEquals("s-2vcpu-2gb", host.size)
            val saved = HostingSecrets(vault).deployment(owner)!!
            assertEquals("s-2vcpu-2gb", saved.planId)
            assertEquals(1800, saved.monthlyPriceCents)
            assertEquals(saved, sync.published.single().deployment, "the other devices see the new size")
        }

    @Test
    fun onlyThisServersSnapshotsAreDeleted() =
        runTest {
            val vault = InMemoryVault()
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            HostingSecrets(vault).saveToken(DigitalOceanProvider.ID, owner, "tok")
            val host = FakeDigitalOcean()
            val maintenance = maintenance(host, vault)
            val name = maintenance.snapshot()
            assertTrue(name.startsWith("amethyst-203.0.113.7-"))
            assertEquals(Problem.NOT_ITS_SNAPSHOT, assertFailsWith<MaintenanceException> { maintenance.deleteSnapshot("999") }.problem)
            maintenance.deleteSnapshot("100")
            assertEquals(listOf("100"), host.deleted)
        }
}
