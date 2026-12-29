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

import com.vitorpamplona.amethyst.commons.hosting.digitalocean.DigitalOceanProvider
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PersonalServerMoveTest {
    private val owner = "a".repeat(64)
    private val settings = PersonalServerSettings(owner, "b".repeat(64), "wss://nip85.brainstorm.world", 7)
    private val newSelf = "c".repeat(64)

    private val old =
        Deployment(
            providerId = DigitalOceanProvider.ID,
            machineId = "1",
            planId = "s-1vcpu-1gb",
            regionId = "fra1",
            recipeId = ServerRecipes.GEODE_PERSONAL.id,
            recipeVersion = ServerRecipes.GEODE_PERSONAL.version,
            monthlyPriceCents = 600,
            currency = "USD",
            createdAt = 1,
            host = "203.0.113.7",
        )

    /** One DigitalOcean account: the old droplet 1, then the new droplet 42 on a 10 GB volume. */
    private class Account {
        val deleted = mutableSetOf<String>()
        var sentVolumes: JsonElement? = null
        var sentUserData: String? = null

        /** Runs while the host deletes a droplet: what the screen shows meanwhile. */
        var whileDeleting: () -> Unit = {}

        val http =
            ScriptedHttp { method, url, body ->
                when {
                    url.endsWith("/account") -> {
                        HostingHttpResponse(200, """{"account":{"status":"active","droplet_limit":10}}""")
                    }

                    url.contains("/regions") -> {
                        HostingHttpResponse(200, """{"regions":[{"slug":"fra1","name":"Frankfurt 1"}]}""")
                    }

                    url.contains("/sizes") -> {
                        HostingHttpResponse(200, """{"sizes":[{"slug":"s-1vcpu-2gb","memory":2048,"vcpus":1,"disk":50,"transfer":2.0,"price_monthly":12.0,"regions":["fra1"],"available":true}]}""")
                    }

                    method == "POST" && url.endsWith("/volumes") -> {
                        val sent = Json.parseToJsonElement(body!!).jsonObject
                        assertEquals("fra1", sent["region"]!!.jsonPrimitive.content)
                        assertEquals("amethyst-data", sent["filesystem_label"]!!.jsonPrimitive.content)
                        HostingHttpResponse(201, """{"volume":{"id":"vol-9","size_gigabytes":10}}""")
                    }

                    method == "POST" && url.endsWith("/droplets") -> {
                        val sent = Json.parseToJsonElement(body!!).jsonObject
                        sentVolumes = sent["volumes"]
                        sentUserData = sent["user_data"]!!.jsonPrimitive.content
                        HostingHttpResponse(202, """{"droplet":{"id":42,"status":"new","networks":{"v4":[]}}}""")
                    }

                    method == "GET" && (url.endsWith("/droplets/1") || url.endsWith("/droplets/42")) -> {
                        val id = url.substringAfterLast('/')
                        val ip = if (id == "1") "203.0.113.7" else "203.0.113.8"
                        if (id in deleted) {
                            HostingHttpResponse(404, "")
                        } else {
                            HostingHttpResponse(200, """{"droplet":{"id":$id,"status":"active","networks":{"v4":[{"ip_address":"$ip","type":"public"}]}}}""")
                        }
                    }

                    method == "DELETE" && url.contains("/droplets/") -> {
                        whileDeleting()
                        deleted += url.substringAfterLast('/')
                        HostingHttpResponse(204, "")
                    }

                    method == "DELETE" && url.contains("/volumes/") -> {
                        deleted += url.substringAfterLast('/')
                        HostingHttpResponse(204, "")
                    }

                    url.startsWith("https://203.0.113.") -> {
                        HostingHttpResponse(200, "{}")
                    }

                    else -> {
                        HostingHttpResponse(404, "")
                    }
                }
            }
    }

    /** Both servers' owner calls: the old one grants and lists its bans, the new one copies when asked. */
    private inner class Servers(
        val oldGrants: Boolean = true,
    ) {
        val calls = mutableListOf<Triple<String, String, JsonArray>>()
        var imports = 0
        var polled = 0

        val rpc =
            PersonalServerRpc { relay, method, params ->
                calls += Triple(relay.url, method, params)
                when {
                    method == "grantread" && !oldGrants -> Result.failure(IllegalStateException("method not supported"))
                    method == "listbannedpubkeys" && "203.0.113.7" in relay.url -> Result.success(Json.parseToJsonElement("""[{"pubkey":"${"d".repeat(64)}","reason":"spam"}]"""))
                    method.startsWith("listbanned") -> Result.success(JsonArray(emptyList()))
                    method == "importfrom" -> Result.success(null).also { imports++ }
                    else -> Result.success(null)
                }
            }

        val fetchStatus: suspend (PersonalServerAddresses) -> Result<PersonalServerStatus> = { addresses ->
            val json =
                if (addresses.host == "203.0.113.8") {
                    polled++
                    // The copy each importfrom started is done by the next look.
                    val transfer = if (imports == 0) "null" else """{"state":"done","relays":[{"name":"inbox","state":"done","downloaded":${imports * 100}}],"files":{"state":"done","total":3,"copied":3,"present":0}}"""
                    """{"version":"1.24.0","self":"$newSelf","import":$transfer}"""
                } else {
                    """{"version":"1.23.0"}"""
                }
            Result.success(PersonalServerStatus.parse(Json.parseToJsonElement(json).jsonObject))
        }
    }

    /** The account's lists, held by one server at a time; [failOnce] adds the new one, then fails to drop the old. */
    private class Lists(
        var failOnce: Boolean = false,
    ) : PersonalServerAccountLists {
        val moves = mutableListOf<Pair<String, String>>()
        val holders = mutableSetOf("203.0.113.7")

        override fun holding(addresses: PersonalServerAddresses) = if (addresses.host in holders) PersonalServerList.entries.toSet() else emptySet()

        override suspend fun join(addresses: PersonalServerAddresses) = PersonalServerJoin(emptySet(), null)

        override suspend fun leave(
            addresses: PersonalServerAddresses,
            lists: Set<PersonalServerList>,
            restoreFileServer: ServerName?,
        ) {}

        override suspend fun move(
            from: PersonalServerAddresses,
            to: PersonalServerAddresses,
        ): Set<PersonalServerList> {
            moves += from.host to to.host
            holders += to.host
            if (failOnce) {
                failOnce = false
                throw IllegalStateException("the relays refused the list")
            }
            holders -= from.host
            return PersonalServerList.entries.toSet()
        }
    }

    private suspend fun hostingWith(
        account: Account,
        servers: Servers,
        lists: Lists,
        vault: InMemoryVault,
        release: RecipeRelease? = null,
    ): PersonalServerHosting {
        val secrets = HostingSecrets(vault)
        secrets.saveToken(DigitalOceanProvider.ID, owner, "tok")
        if (secrets.deployment(owner) == null) secrets.saveRecord(owner, DeploymentRecord(old, TimeUtils.nowMillis()))
        return PersonalServerHosting(
            owner = owner,
            providers = listOf(DigitalOceanProvider(account.http)),
            secrets = secrets,
            http = account.http,
            settings = { settings },
            fetchStatus = servers.fetchStatus,
            pollMs = 1,
            lists = lists,
            rpc = servers.rpc,
            release = release ?: RecipeRelease(ServerRecipes.GEODE_PERSONAL, ImageRegistry(account.http)),
        )
    }

    @Test
    fun anotherTokenForgetsTheSavedOneAndKeepsTheMove() =
        runTest {
            // A key the host refuses to order with: the user swaps it without leaving the move.
            val account = Account()
            val vault = InMemoryVault()
            val hosting = hostingWith(account, Servers(), Lists(), vault)
            hosting.load()
            hosting.startMove()
            val provider = hosting.provider(DigitalOceanProvider.ID)!!
            hosting.pickProvider(provider)
            assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)

            hosting.useAnotherToken(provider)
            assertEquals(provider, assertIs<PersonalServerHosting.Step.SignIn>(hosting.step.value).provider)
            assertEquals("203.0.113.7", hosting.moving.value?.host)
            // Picking the host again asks for a token instead of reusing the old one.
            hosting.pickProvider(provider)
            assertIs<PersonalServerHosting.Step.SignIn>(hosting.step.value)
        }

    @Test
    fun aMoveCopiesSwitchesTheListsCatchesUpAndThenTheOldServerGoes() =
        runTest {
            val account = Account()
            val servers = Servers()
            val lists = Lists()
            val vault = InMemoryVault()
            val hosting = hostingWith(account, servers, lists, vault)
            hosting.load()
            assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)

            hosting.startMove()
            assertEquals("203.0.113.7", hosting.moving.value?.host)
            val provider = hosting.provider(DigitalOceanProvider.ID)!!
            hosting.pickProvider(provider)
            val pick = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)
            assertEquals(100L, pick.volumePriceCents, "10 GB at 10 cents")

            hosting.create(provider, pick.plans[0], pick.plans[0].regions[0])

            // The new machine started on its own data disk.
            assertEquals(
                "vol-9",
                account.sentVolumes!!
                    .jsonArray[0]
                    .jsonPrimitive.content,
            )
            assertTrue("/dev/disk/by-label/amethyst-data" in account.sentUserData!!)

            val running = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertEquals("203.0.113.8", running.deployment.host)
            assertEquals(MoveStage.DONE, running.deployment.moveStage)
            assertEquals("203.0.113.7", running.deployment.movingFrom?.host)
            assertEquals("vol-9", running.deployment.volumeId)
            assertEquals(10, running.deployment.volumeGb)
            assertEquals(false, running.deployment.joinOnFirstAnswer, "a move switches the lists, it doesn't join")
            assertNull(hosting.moving.value)

            // The old server let the new one's key read, twice: the copy and the catch-up.
            val grants = servers.calls.filter { it.second == "grantread" }
            assertEquals(2, grants.size)
            assertTrue(grants.all { "203.0.113.7" in it.first && it.third[0].jsonPrimitive.content == newSelf })
            assertEquals(2, servers.imports)
            assertTrue(servers.calls.filter { it.second == "importfrom" }.all { "203.0.113.8" in it.first && it.third[0].jsonPrimitive.content == "wss://203.0.113.7/" })
            // Its bans came along.
            assertTrue(servers.calls.any { it.second == "banpubkey" && "203.0.113.8" in it.first && it.third[0].jsonPrimitive.content == "d".repeat(64) })
            assertEquals(listOf("203.0.113.7" to "203.0.113.8"), lists.moves)
            assertEquals(MoveStage.DONE, HostingSecrets(vault).deployment(owner)?.moveStage)

            var shownWhileDeleting: PersonalServerHosting.Step? = null
            account.whileDeleting = { shownWhileDeleting = hosting.step.value }
            hosting.destroyOld()
            // The button spins while the host deletes it, then the card goes.
            assertEquals(true, (shownWhileDeleting as? PersonalServerHosting.Step.Running)?.destroyingOld)
            assertTrue("1" in account.deleted)
            assertTrue("42" !in account.deleted)
            val after = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertNull(after.deployment.movingFrom)
            assertEquals(false, after.destroyingOld)
            assertNull(HostingSecrets(vault).deployment(owner)?.movingFrom)
        }

    @Test
    fun anOldServerThatCantGrantStopsTheMoveAndCancelGoesBack() =
        runTest {
            val account = Account()
            val servers = Servers(oldGrants = false)
            val lists = Lists()
            val vault = InMemoryVault()
            val hosting = hostingWith(account, servers, lists, vault)
            hosting.load()
            hosting.startMove()
            val provider = hosting.provider(DigitalOceanProvider.ID)!!
            hosting.pickProvider(provider)
            val pick = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)
            hosting.create(provider, pick.plans[0], pick.plans[0].regions[0])

            val moving = assertIs<PersonalServerHosting.Step.Moving>(hosting.step.value)
            assertEquals(PersonalServerMove.Problem.OLD_SERVER_TOO_OLD, moving.problem)
            assertEquals(MoveStage.COPYING, moving.deployment.moveStage)
            assertEquals(0, servers.imports)
            assertTrue(lists.moves.isEmpty())

            hosting.cancelMove()
            // The new machine and its volume are gone; the old server is the one again.
            assertTrue("42" in account.deleted && "vol-9" in account.deleted)
            val back = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertEquals("203.0.113.7", back.deployment.host)
            assertNull(back.deployment.movingFrom)
            assertEquals("1", HostingSecrets(vault).deployment(owner)?.machineId)
            assertTrue(lists.moves.isEmpty(), "the lists never left the old server")
        }

    @Test
    fun updatingTheOldServerWithNoReleaseToGoToSaysWhy() =
        runTest {
            // A release build while the image registry is down: no digest to send the old server to.
            val down =
                object : HostingHttp {
                    override suspend fun request(
                        method: String,
                        url: String,
                        jsonBody: String?,
                        headers: Map<String, String>,
                    ) = HostingHttpResponse(503, "")

                    override suspend fun postForm(
                        url: String,
                        fields: Map<String, String>,
                    ) = throw UnsupportedOperationException()
                }
            val account = Account()
            val release = RecipeRelease(ServerRecipes.geodePersonal("1.23.0"), ImageRegistry(down))
            val hosting = hostingWith(account, Servers(oldGrants = false), Lists(), InMemoryVault(), release)
            hosting.load()
            hosting.startMove()
            val provider = hosting.provider(DigitalOceanProvider.ID)!!
            hosting.pickProvider(provider)
            val pick = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)
            hosting.create(provider, pick.plans[0], pick.plans[0].regions[0])
            assertEquals(PersonalServerMove.Problem.OLD_SERVER_TOO_OLD, assertIs<PersonalServerHosting.Step.Moving>(hosting.step.value).problem)

            hosting.updateOldAndRetry()
            val moving = assertIs<PersonalServerHosting.Step.Moving>(hosting.step.value)
            assertEquals(PersonalServerMove.Problem.OLD_SERVER_TOO_OLD, moving.problem, "the update stays on offer")
            assertEquals(PersonalServerHosting.NO_RELEASE, moving.error)
        }

    /** A move stopped after the lists took the new server but before it said so: the stage is still COPYING. */
    private suspend fun moveStoppedMidSwitch(
        account: Account,
        lists: Lists,
        vault: InMemoryVault,
    ): PersonalServerHosting {
        val hosting = hostingWith(account, Servers(), lists, vault)
        hosting.load()
        hosting.startMove()
        val provider = hosting.provider(DigitalOceanProvider.ID)!!
        hosting.pickProvider(provider)
        val pick = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)
        hosting.create(provider, pick.plans[0], pick.plans[0].regions[0])
        val moving = assertIs<PersonalServerHosting.Step.Moving>(hosting.step.value)
        assertEquals(MoveStage.COPYING, moving.deployment.moveStage)
        assertTrue("203.0.113.8" in lists.holders, "the new server is in the lists already")
        return hosting
    }

    @Test
    fun cancellingAMoveTakesTheListsBackWhateverItsStageSays() =
        runTest {
            val account = Account()
            val lists = Lists(failOnce = true)
            val hosting = moveStoppedMidSwitch(account, lists, InMemoryVault())
            hosting.cancelMove()
            assertTrue("42" in account.deleted)
            assertEquals(setOf("203.0.113.7"), lists.holders)
            assertEquals("203.0.113.8" to "203.0.113.7", lists.moves.last())
        }

    @Test
    fun destroyingAMovesNewServerTakesTheListsBackToo() =
        runTest {
            val account = Account()
            val lists = Lists(failOnce = true)
            val hosting = moveStoppedMidSwitch(account, lists, InMemoryVault())
            hosting.destroy()
            assertTrue("42" in account.deleted)
            assertEquals("203.0.113.7", assertIs<PersonalServerHosting.Step.Running>(hosting.step.value).deployment.host)
            assertEquals(setOf("203.0.113.7"), lists.holders)
        }

    @Test
    fun connectingWhilePickingAMoveLeavesTheRentedServerAlone() =
        runTest {
            val vault = InMemoryVault()
            val hosting = hostingWith(Account(), Servers(), Lists(), vault)
            hosting.load()
            hosting.startMove()
            hosting.startConnect()
            hosting.connect("203.0.113.9")
            // The rented server is still the one on record, on this device and the relays.
            assertEquals("1", HostingSecrets(vault).deployment(owner)?.machineId)
            assertEquals("203.0.113.7", hosting.moving.value?.host)

            // Back from a step of the move goes back to its host list, still moving.
            hosting.startConnect()
            hosting.back()
            assertIs<PersonalServerHosting.Step.PickProvider>(hosting.step.value)
            assertEquals("203.0.113.7", hosting.moving.value?.host)
        }
}
