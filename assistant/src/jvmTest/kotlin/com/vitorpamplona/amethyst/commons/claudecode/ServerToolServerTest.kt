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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.DeploymentRecord
import com.vitorpamplona.amethyst.commons.hosting.DeploymentSync
import com.vitorpamplona.amethyst.commons.hosting.HostingHttp
import com.vitorpamplona.amethyst.commons.hosting.HostingHttpResponse
import com.vitorpamplona.amethyst.commons.hosting.HostingSecrets
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance
import com.vitorpamplona.amethyst.commons.hosting.digitalocean.DigitalOceanProvider
import com.vitorpamplona.amethyst.commons.keystorage.PrivateKeyVault
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The server tools on the screen's own [PersonalServerMaintenance], against a stand-in
 * DigitalOcean: what runs without asking, what the cards say, and what the assistant is told
 * when the device can't act.
 */
class ServerToolServerTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val signer = NostrSignerInternal(KeyPair())
    private val account = testAccount(signer, EmptyNostrClient(), scope)
    private val owner = signer.keyPair.pubKey.toHexKey()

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

    private class Vault : PrivateKeyVault {
        val values = HashMap<String, String>()

        override suspend fun get(npub: String) = values[npub]

        override suspend fun save(
            npub: String,
            privKeyHex: String,
        ) {
            values[npub] = privKeyHex
        }

        override suspend fun delete(npub: String) {
            values.remove(npub)
        }
    }

    /** A droplet whose actions finish at once; it lists what [snapshots] holds. */
    private class Host : HostingHttp {
        val posted = mutableListOf<String>()
        val snapshots = mutableListOf<String>()

        override suspend fun request(
            method: String,
            url: String,
            jsonBody: String?,
            headers: Map<String, String>,
        ): HostingHttpResponse {
            val path = url.removePrefix("https://api.digitalocean.com/v2")
            return when {
                path.startsWith("/regions") -> {
                    HostingHttpResponse(200, """{"regions":[{"slug":"nyc3","name":"New York 3"}]}""")
                }

                path.startsWith("/sizes") -> {
                    HostingHttpResponse(
                        200,
                        """{"sizes":[
                        {"slug":"s-1vcpu-1gb","memory":1024,"vcpus":1,"disk":25,"transfer":1.0,"price_monthly":6.0,"regions":["nyc3"],"available":true},
                        {"slug":"s-2vcpu-2gb","memory":2048,"vcpus":2,"disk":60,"transfer":3.0,"price_monthly":18.0,"regions":["nyc3"],"available":true}
                        ]}""",
                    )
                }

                method == "GET" && path == "/droplets/42" -> {
                    HostingHttpResponse(200, """{"droplet":{"id":42,"status":"active"}}""")
                }

                method == "POST" && path == "/droplets/42/actions" -> {
                    posted += jsonBody!!
                    Regex(""""name":"([^"]+)"""").find(jsonBody)?.let { snapshots += it.groupValues[1] }
                    HostingHttpResponse(201, """{"action":{"id":1,"status":"in-progress"}}""")
                }

                path.startsWith("/actions/") -> {
                    HostingHttpResponse(200, """{"action":{"id":1,"status":"completed"}}""")
                }

                path.startsWith("/droplets/42/snapshots") -> {
                    val images = snapshots.mapIndexed { i, n -> """{"id":${100 + i},"name":"$n","created_at":"2026-12-22T10:00:00Z","size_gigabytes":1.5}""" }
                    HostingHttpResponse(200, """{"snapshots":[${images.joinToString()}]}""")
                }

                else -> {
                    HostingHttpResponse(404, """{"message":"not here: $method $path"}""")
                }
            }
        }

        override suspend fun postForm(
            url: String,
            fields: Map<String, String>,
        ) = throw UnsupportedOperationException()
    }

    private object NoSync : DeploymentSync {
        override suspend fun fetch(): DeploymentRecord? = null

        override suspend fun publish(record: DeploymentRecord) {}
    }

    private val vault = Vault()
    private val host = Host()

    private val tools =
        ServerToolServer(
            accountOf = { account },
            maintenanceOf = {
                PersonalServerMaintenance(
                    owner = owner,
                    providers = listOf(DigitalOceanProvider(host, pollMs = 1)),
                    secrets = HostingSecrets(vault),
                    sync = NoSync,
                    fetchStatus = { Result.failure(IllegalStateException("offline")) },
                    fetchLogs = { _, _ -> Result.failure(IllegalStateException("offline")) },
                    requestUpdate = { _, _ -> Result.failure(IllegalStateException("offline")) },
                )
            },
        )

    private val none = JsonObject(emptyMap())

    private fun args(vararg pairs: Pair<String, String>) = JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) })

    @Test
    fun readsRunAloneAndEverythingElseAsks() {
        val spec = ServerToolServer.SPEC
        assertEquals(spec.tools.map { it.name }.toSet(), spec.readOnly.toSet() + spec.alwaysAsk)
        assertTrue(spec.readOnly.none { it in spec.alwaysAsk })
        // Destroying the server is the screen's alone.
        assertTrue(spec.tools.none { "destroy" in it.name })
        // No clash with another server's tool names.
        val others = AssistantTools.SPECS.filter { it.name != spec.name }.flatMap { s -> s.tools.map { it.name } }
        assertTrue(spec.tools.none { it.name in others })
    }

    @Test
    fun withoutAServerItSaysWhereToSetOneUp() =
        runTest {
            val status = tools.call(ServerToolServer.STATUS, none)
            assertContains(status.text, "Your own server")
            val restart = tools.call(ServerToolServer.RESTART, none)
            assertTrue(restart.isError)
            assertContains(restart.text, "Your own server")
        }

    @Test
    fun aDeviceWithoutTheTokenIsToldToSignInAndNothingReachesTheHost() =
        runTest {
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            val restart = tools.call(ServerToolServer.RESTART, none)
            assertTrue(restart.isError)
            assertContains(restart.text, "signs in to the host")
            assertTrue(host.posted.isEmpty())
        }

    @Test
    fun restartsAndTakesSnapshotsThroughTheHost() =
        runTest {
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            HostingSecrets(vault).saveToken(DigitalOceanProvider.ID, owner, "tok")

            assertFalse(tools.call(ServerToolServer.RESTART, none).isError)
            assertContains(host.posted.single(), "\"reboot\"")

            val taken = tools.call(ServerToolServer.SNAPSHOT, none)
            assertFalse(taken.isError, taken.text)
            assertContains(taken.text, "$0.06 per GB")

            val list = tools.call(ServerToolServer.SNAPSHOTS, none)
            assertContains(list.text, "100: amethyst-")
            assertContains(list.text, "1.5 GB")
        }

    @Test
    fun theResizeCardNamesTheSizeAndItsPrice() =
        runTest {
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            HostingSecrets(vault).saveToken(DigitalOceanProvider.ID, owner, "tok")

            val sizes = tools.call(ServerToolServer.SIZES, none)
            assertContains(sizes.text, "s-1vcpu-1gb: 1 CPU, 1024 MB memory, 25 GB disk")
            assertContains(sizes.text, "(now)")

            val card = assertNotNull(tools.card(ServerToolServer.RESIZE, args("plan" to "s-2vcpu-2gb")))
            assertEquals(
                phrase(CardKey.SERVER_RESIZE, verbatim("203.0.113.7"), verbatim("s-2vcpu-2gb (2 CPU, 2048 MB memory, 60 GB disk)")),
                card.lines[0],
            )
            assertEquals(CardKey.SERVER_RESIZE_PRICE, (card.lines[1] as CardText.Text).key)
        }

    @Test
    fun aCardNamesTheServerOrSaysYoursBeforeTheFirstCall() =
        runTest {
            assertEquals(phrase(CardKey.SERVER_RESTART, phrase(CardKey.YOUR_SERVER)), tools.card(ServerToolServer.RESTART, none)?.lines?.single())
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            tools.call(ServerToolServer.STATUS, none)
            assertEquals(phrase(CardKey.SERVER_UPDATE, verbatim("203.0.113.7")), tools.card(ServerToolServer.UPDATE, none)?.lines?.single())
        }

    @Test
    fun anUnknownListIsRefusedBeforeAnythingChanges() =
        runTest {
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            val lists = JsonObject(mapOf("lists" to JsonArray(listOf(JsonPrimitive("home"), JsonPrimitive("outbox")))))
            assertEquals(null, tools.card(ServerToolServer.ADD_TO_LISTS, lists))
            assertTrue(tools.call(ServerToolServer.ADD_TO_LISTS, lists).isError)
        }
}
