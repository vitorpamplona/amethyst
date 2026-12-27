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
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerDomain
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerStatus
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerWatch
import com.vitorpamplona.amethyst.commons.hosting.ServerAlert
import com.vitorpamplona.amethyst.commons.hosting.ServerHealth
import com.vitorpamplona.amethyst.commons.hosting.digitalocean.DigitalOceanProvider
import com.vitorpamplona.amethyst.commons.keystorage.PrivateKeyVault
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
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

    /** A droplet whose actions finish at once; it lists what [snapshots] holds. The server's own HTTPS answers for the names in [answering]. */
    private class Host : HostingHttp {
        val posted = mutableListOf<String>()
        val snapshots = mutableListOf<String>()
        val answering = mutableSetOf<String>()
        var self = "e".repeat(64)

        override suspend fun request(
            method: String,
            url: String,
            jsonBody: String?,
            headers: Map<String, String>,
        ): HostingHttpResponse {
            if (!url.startsWith("https://api.digitalocean.com/")) {
                val name = url.removePrefix("https://").removeSuffix("/")
                return if (name in answering) HostingHttpResponse(200, """{"name":"geode","self":"$self"}""") else HostingHttpResponse(502, "")
            }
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

    /** What the server answers its owner: nothing, until a test says. */
    private var status: Result<PersonalServerStatus> = Result.failure(IllegalStateException("offline"))
    private var health = ServerHealth(emptyList(), emptyList())
    private var serverDomain: String? = null
    private val rpcCalls = mutableListOf<String>()

    private fun answers(json: String) {
        status = Result.success(PersonalServerStatus.parse(Json.parseToJsonElement(json).jsonObject))
    }

    private val watch =
        PersonalServerWatch(
            owner = owner,
            secrets = HostingSecrets(vault),
            sync = NoSync,
            fetchStatus = { status },
            fetchHealth = { _, _ -> Result.success(health) },
            canCheck = { true },
        )

    private val tools =
        ServerToolServer(
            accountOf = { account },
            maintenanceOf = {
                PersonalServerMaintenance(
                    owner = owner,
                    providers = listOf(DigitalOceanProvider(host, pollMs = 1)),
                    secrets = HostingSecrets(vault),
                    sync = NoSync,
                    fetchStatus = {
                        status.map { s -> s.copy(domain = serverDomain ?: s.domain) }
                    },
                    fetchLogs = { _, _ -> Result.failure(IllegalStateException("offline")) },
                    requestUpdate = { _, _ -> Result.failure(IllegalStateException("offline")) },
                    fetchHealth = { _, _ -> Result.success(health) },
                    rpc = { _, method, params ->
                        rpcCalls += "$method $params"
                        if (method == PersonalServerDomain.METHOD) serverDomain = (params.firstOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content
                        Result.success(null)
                    },
                    http = host,
                )
            },
            watchOf = { watch },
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
    fun aCheckupOfAServerThatDoesntAnswerSaysSoAndWhatToTry() =
        runTest {
            assertContains(tools.call(ServerToolServer.CHECKUP, none).text, "Your own server")
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            val checkup = tools.call(ServerToolServer.CHECKUP, none)
            assertFalse(checkup.isError)
            assertContains(checkup.text, "NOT ANSWERING")
            assertContains(checkup.text, "server_restart")
            assertContains(checkup.text, "Answers from outside over HTTPS: no")
        }

    @Test
    fun aCheckupFindsCrashesAndAFullDiskEachWithItsFix() =
        runTest {
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running.copy(volumeId = "v1", volumeGb = 10), 1))
            answers("""{"version":"1.24.0","self":"${host.self}","disk":{"free":100000000,"total":10000000000}}""")
            host.answering += "203.0.113.7"
            val died = TimeUtils.now() - 7200
            health = ServerHealth(emptyList(), listOf(ServerHealth.Event(died, ServerHealth.DIED)))

            val checkup = tools.call(ServerToolServer.CHECKUP, none).text
            assertContains(checkup, "CRASHED 1 time this week, the last 2 hours ago")
            assertContains(checkup, "server_resize")
            assertContains(checkup, "DISK NEARLY FULL")
            assertContains(checkup, "server_grow_storage")
            assertContains(checkup, "Answers from outside over HTTPS: yes")
            assertContains(checkup, "geode version: 1.24.0")

            health = ServerHealth(emptyList(), emptyList())
            answers("""{"version":"1.24.0","self":"${host.self}"}""")
            assertContains(tools.call(ServerToolServer.CHECKUP, none).text, "Nothing wrong found.")
        }

    @Test
    fun theRunbookIsTheGuideAndTheTroubleshootingTable() =
        runTest {
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            val runbook = tools.call(ServerToolServer.RUNBOOK, none).text
            assertContains(runbook, "# My Nostr server: running it without Amethyst")
            assertContains(runbook, "203.0.113.7")
            assertContains(runbook, "## Troubleshooting (for the assistant)")
            assertContains(runbook, "server_delete_stranger_messages")
        }

    @Test
    fun theDomainMovesTheListsOnlyOnceItAnswersAsTheServer() =
        runTest {
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            answers("""{"version":"1.24.0","self":"${host.self}"}""")
            assertTrue(tools.call(ServerToolServer.DOMAIN, args("action" to "set", "domain" to "https://")).isError)
            assertTrue(rpcCalls.isEmpty())

            val set = tools.call(ServerToolServer.DOMAIN, args("action" to "set", "domain" to "Relay.Example.com"))
            assertFalse(set.isError, set.text)
            assertContains(set.text, "A record for relay.example.com pointing at 203.0.113.7")
            assertEquals(listOf("setdomain [\"relay.example.com\"]"), rpcCalls)
            assertEquals(null, HostingSecrets(vault).record(owner)?.deployment?.domain)
            assertContains(tools.call(ServerToolServer.CHECKUP, none).text, "DOMAIN NOT IN USE YET")

            assertContains(tools.call(ServerToolServer.DOMAIN, args("action" to "use")).text, "doesn't answer as the server yet")
            host.answering += "relay.example.com"
            assertContains(tools.call(ServerToolServer.DOMAIN, args("action" to "use")).text, "now use it")
            assertEquals("relay.example.com", HostingSecrets(vault).record(owner)?.deployment?.domain)

            assertContains(tools.call(ServerToolServer.DOMAIN, args("action" to "remove")).text, "back on 203.0.113.7")
            assertEquals(null, HostingSecrets(vault).record(owner)?.deployment?.domain)
            assertEquals("setdomain [null]", rpcCalls.last())
        }

    @Test
    fun theStorageCardNamesBothSizesAndThePriceOnceAsked() =
        runTest {
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running.copy(volumeId = "v1", volumeGb = 10), 1))
            HostingSecrets(vault).saveToken(DigitalOceanProvider.ID, owner, "tok")
            tools.call(ServerToolServer.STATUS, none)
            val grow = JsonObject(mapOf("size_gb" to JsonPrimitive(50)))
            assertEquals(
                listOf(phrase(CardKey.SERVER_GROW_STORAGE, verbatim("203.0.113.7"), verbatim("10"), verbatim("50"))),
                tools.card(ServerToolServer.GROW_STORAGE, grow)?.lines,
            )
            val sizes = tools.call(ServerToolServer.SIZES, JsonObject(mapOf("storage_gb" to JsonPrimitive(50))))
            assertContains(sizes.text, "50 GB of storage: $5.00 a month (now 10 GB)")
            assertEquals(CardKey.SERVER_GROW_STORAGE_PRICE, (tools.card(ServerToolServer.GROW_STORAGE, grow)!!.lines[1] as CardText.Text).key)
        }

    @Test
    fun dismissingAnAlertHidesItFromTheNotificationCard() =
        runTest {
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            answers("""{"version":"1.24.0"}""")
            health = ServerHealth(emptyList(), listOf(ServerHealth.Event(TimeUtils.now() - 600, ServerHealth.DIED)))
            watch.check()
            assertEquals(listOf(ServerAlert.Kind.CRASHED), watch.alerts.value.map { it.kind })

            val kind = args("kind" to "crashed")
            assertEquals(
                phrase(CardKey.SERVER_DISMISS_ALERT, phrase(CardKey.SERVER_ALERT_CRASHED), phrase(CardKey.YOUR_SERVER)),
                tools.card(ServerToolServer.DISMISS_ALERT, kind)?.lines?.single(),
            )
            assertContains(tools.call(ServerToolServer.DISMISS_ALERT, args("kind" to "disk")).text, "No disk alert")
            assertFalse(tools.call(ServerToolServer.DISMISS_ALERT, kind).isError)
            assertTrue(watch.alerts.value.isEmpty())
            assertTrue(tools.call(ServerToolServer.DISMISS_ALERT, args("kind" to "sad")).isError)
        }

    @Test
    fun anUnknownListIsRefusedBeforeAnythingChanges() =

        runTest {
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(running, 1))
            val lists = JsonObject(mapOf("lists" to JsonArray(listOf(JsonPrimitive("home"), JsonPrimitive("outbox")))))
            assertEquals(null, tools.card(ServerToolServer.ADD_TO_LISTS, lists))
            assertTrue(tools.call(ServerToolServer.ADD_TO_LISTS, lists).isError)
        }

    @Test
    fun deletingStrangersDeletesOnlyThePeopleTheCardCounted() =
        runTest {
            fun room(n: Int) = ChatroomKey(setOf(n.toString(16).padStart(64, '0')))
            var strangers = (1..3).map(::room)
            val deleted = mutableListOf<ChatroomKey>()
            val strangerTools =
                ServerToolServer(
                    accountOf = { account },
                    maintenanceOf = { PersonalServerMaintenance(owner, emptyList(), HostingSecrets(vault), NoSync, { status }, { _, _ -> Result.failure(IllegalStateException()) }, { _, _ -> Result.failure(IllegalStateException()) }) },
                    strangersOf = { strangers },
                    deleteStranger = { _, key -> if (key in strangers) 1.also { deleted += key } else 0 },
                )

            // The card counts three; then nine more arrive before the user approves.
            assertEquals(CardText.Count(CardCountKey.SERVER_DELETE_STRANGERS, 3), strangerTools.card(ServerToolServer.DELETE_STRANGERS, none)?.lines?.single())
            strangers = (1..12).map(::room)
            val result = strangerTools.call(ServerToolServer.DELETE_STRANGERS, none)

            assertEquals((1..3).map(::room), deleted)
            assertContains(result.text, "from 3 people")
            assertContains(result.text, "9 more")

            // An approval that no card described deletes nothing.
            assertTrue(strangerTools.call(ServerToolServer.DELETE_STRANGERS, none).isError)
            assertEquals(3, deleted.size)
        }
}
