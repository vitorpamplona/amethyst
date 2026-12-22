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
import com.vitorpamplona.amethyst.commons.keystorage.PrivateKeyVault
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InMemoryVault : PrivateKeyVault {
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

/** A scripted HTTP: answers by "METHOD path-suffix", records every request. */
class ScriptedHttp(
    private val answers: (method: String, url: String, body: String?) -> HostingHttpResponse,
) : HostingHttp {
    val requests = ArrayList<Triple<String, String, String?>>()

    override suspend fun request(
        method: String,
        url: String,
        jsonBody: String?,
        headers: Map<String, String>,
    ): HostingHttpResponse {
        requests.add(Triple(method, url, jsonBody))
        return answers(method, url, jsonBody)
    }

    override suspend fun postForm(
        url: String,
        fields: Map<String, String>,
    ) = throw UnsupportedOperationException()
}

class HostingTest {
    private val owner = "a".repeat(64)
    private val provider = "b".repeat(64)
    private val settings = PersonalServerSettings(owner, provider, "wss://nip85.brainstorm.world", 7)

    @Test
    fun theScriptCarriesTheSettingsAndTheMemoryLimits() {
        val script = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings)
        assertTrue(script.startsWith("#!/bin/bash\n"))
        assertTrue("owner = \"$owner\"" in script)
        assertTrue("trust_provider = \"$provider\"" in script)
        assertTrue("trust_relay = \"wss://nip85.brainstorm.world\"" in script)
        assertTrue("min_rank = 7" in script)
        assertTrue("-e MALLOC_ARENA_MAX=2 -e JAVA_OPTS=-XX:MaxRAMPercentage=50" in script)
        assertTrue("profile shortlived" in script)
        assertTrue("docker pull ghcr.io/vitorpamplona/geode:" in script)
        assertTrue("\nAMETHYST_EOF\n" in script, "heredoc terminators start the line")
        assertTrue("ufw allow 22" !in script, "SSH stays closed")
        assertTrue('§' !in script && "@IMAGE@" !in script)
    }

    @Test
    fun settingsThatCouldEscapeTheConfigAreRefused() {
        assertFailsWith<IllegalArgumentException> { PersonalServerSettings("npub1x") }
        assertFailsWith<IllegalArgumentException> { PersonalServerSettings(owner, provider, "wss://x\"\n[network]") }
        assertFailsWith<IllegalArgumentException> { PersonalServerSettings(owner, provider, "wss://a.b/\$(reboot)") }
        assertFailsWith<IllegalArgumentException> { PersonalServerSettings(owner, minRank = 101) }
    }

    @Test
    fun digitalOceanPlansAreTheSizesThatFitCheapestFirst() =
        runTest {
            val http =
                ScriptedHttp { _, url, _ ->
                    when {
                        url.endsWith("/account") -> {
                            HostingHttpResponse(200, """{"account":{"email":"me@example.com","status":"active","droplet_limit":10}}""")
                        }

                        url.contains("/regions") -> {
                            HostingHttpResponse(200, """{"regions":[{"slug":"nyc3","name":"New York 3"},{"slug":"fra1","name":"Frankfurt 1"}]}""")
                        }

                        url.contains("/sizes") -> {
                            HostingHttpResponse(
                                200,
                                """{"sizes":[
                                {"slug":"s-1vcpu-1gb","memory":1024,"vcpus":1,"disk":25,"transfer":1.0,"price_monthly":6.0,"regions":["nyc3","fra1"],"available":true},
                                {"slug":"s-1vcpu-512mb-10gb","memory":512,"vcpus":1,"disk":10,"transfer":0.5,"price_monthly":4.0,"regions":["fra1"],"available":true},
                                {"slug":"tiny","memory":256,"vcpus":1,"disk":5,"transfer":0.5,"price_monthly":2.0,"regions":["fra1"],"available":true},
                                {"slug":"gone","memory":2048,"vcpus":1,"disk":50,"transfer":2.0,"price_monthly":12.0,"regions":[],"available":true}
                                ]}""",
                            )
                        }

                        else -> {
                            HostingHttpResponse(404, "")
                        }
                    }
                }
            val digitalOcean = DigitalOceanProvider(http)
            val account = digitalOcean.account("tok")
            assertEquals("me@example.com", account.label)
            assertTrue(account.canCreate)

            val plans = digitalOcean.plans("tok", 512)
            assertEquals(listOf("s-1vcpu-512mb-10gb", "s-1vcpu-1gb"), plans.map { it.id })
            assertEquals(400L, plans[0].monthlyPriceCents)
            assertEquals(1000, plans[1].transferGb)
            assertEquals(listOf("New York 3", "Frankfurt 1"), plans[1].regions.map { it.name })
        }

    @Test
    fun digitalOceanErrorsCarryTheHostsMessage() =
        runTest {
            val http = ScriptedHttp { _, _, _ -> HostingHttpResponse(401, """{"id":"Unauthorized","message":"Unable to authenticate you"}""") }
            val e = assertFailsWith<HostingException> { DigitalOceanProvider(http).account("bad") }
            assertEquals(401, e.status)
            assertEquals("Unable to authenticate you", e.message)
        }

    @Test
    fun createFollowsTheMachineUntilTheServerAnswersThenDestroys() =
        runTest {
            var polls = 0
            var destroyed = false
            val http =
                ScriptedHttp { method, url, body ->
                    when {
                        url.endsWith("/account") -> {
                            HostingHttpResponse(200, """{"account":{"email":"me@example.com","status":"active","droplet_limit":10}}""")
                        }

                        url.contains("/regions") -> {
                            HostingHttpResponse(200, """{"regions":[{"slug":"fra1","name":"Frankfurt 1"}]}""")
                        }

                        url.contains("/sizes") -> {
                            HostingHttpResponse(200, """{"sizes":[{"slug":"s-1vcpu-512mb-10gb","memory":512,"vcpus":1,"disk":10,"transfer":0.5,"price_monthly":4.0,"regions":["fra1"],"available":true}]}""")
                        }

                        method == "POST" && url.endsWith("/droplets") -> {
                            val sent = Json.parseToJsonElement(body!!).jsonObject
                            assertEquals("fra1", sent["region"]!!.jsonPrimitive.content)
                            assertTrue(sent["user_data"]!!.jsonPrimitive.content.startsWith("#!/bin/bash"))
                            HostingHttpResponse(202, """{"droplet":{"id":42,"status":"new","networks":{"v4":[]}}}""")
                        }

                        method == "GET" && url.endsWith("/droplets/42") -> {
                            if (destroyed) {
                                HostingHttpResponse(404, "")
                            } else if (++polls < 3) {
                                HostingHttpResponse(200, """{"droplet":{"id":42,"status":"new","networks":{"v4":[]}}}""")
                            } else {
                                HostingHttpResponse(200, """{"droplet":{"id":42,"status":"active","networks":{"v4":[{"ip_address":"10.0.0.2","type":"private"},{"ip_address":"203.0.113.7","type":"public"}]}}}""")
                            }
                        }

                        method == "DELETE" && url.endsWith("/droplets/42") -> {
                            destroyed = true
                            HostingHttpResponse(204, "")
                        }

                        url == "https://203.0.113.7/" -> {
                            HostingHttpResponse(if (polls < 4) 502.also { polls++ } else 200, "{}")
                        }

                        else -> {
                            HostingHttpResponse(404, "")
                        }
                    }
                }
            val vault = InMemoryVault()
            val digitalOcean = DigitalOceanProvider(http)
            val status = PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.23.0","disk":{"free":1000,"total":100000},"stores":{"inbox":5},"blobs":null,"trust":{"follows":3,"network":null},"pull":null}""").jsonObject)
            val hosting =
                PersonalServerHosting(
                    owner = owner,
                    providers = listOf(digitalOcean),
                    secrets = HostingSecrets(vault),
                    http = http,
                    settings = { settings },
                    fetchStatus = { Result.success(status) },
                    pollMs = 1,
                )
            hosting.load()
            assertIs<PersonalServerHosting.Step.PickProvider>(hosting.step.value)

            hosting.signIn(digitalOcean, "  tok  ")
            val pick = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)
            assertEquals("tok", vault.values["hosting-token-digitalocean-$owner"])

            hosting.create(digitalOcean, pick.plans[0], pick.plans[0].regions[0])
            val running = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertEquals("203.0.113.7", running.deployment.host)
            assertEquals(
                "wss://203.0.113.7/dm",
                running.deployment.addresses!!
                    .dm.url,
            )
            assertEquals(status, running.status)
            assertTrue(status.diskLow)

            // A restart finds it again.
            val again = PersonalServerHosting(owner, listOf(digitalOcean), HostingSecrets(vault), http, { settings }, { Result.success(status) }, pollMs = 1)
            again.load()
            assertIs<PersonalServerHosting.Step.Running>(again.step.value)

            again.destroy()
            assertTrue(destroyed)
            assertIs<PersonalServerHosting.Step.PickProvider>(again.step.value)
            assertNull(vault.values["hosting-deployment-$owner"])
        }
}
