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
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The checks that keep a setup from failing silently: the image exists, and the machine says how it went. */
class SetupReportTest {
    private val owner = "a".repeat(64)
    private val settings = PersonalServerSettings(owner, "b".repeat(64), "wss://nip85.brainstorm.world", 7)

    @Test
    fun imageReferencesSplitTheWayDockerReadsThem() {
        assertEquals(ImageRegistry.Reference("registry-1.docker.io", "library/caddy", "2.11"), ImageRegistry.parse("caddy:2.11"))
        assertEquals(ImageRegistry.Reference("registry-1.docker.io", "library/caddy", "latest"), ImageRegistry.parse("caddy"))
        assertEquals(ImageRegistry.Reference("registry-1.docker.io", "someone/relay", "1"), ImageRegistry.parse("someone/relay:1"))
        assertEquals(ImageRegistry.Reference("registry-1.docker.io", "library/caddy", "2"), ImageRegistry.parse("docker.io/library/caddy:2"))
        assertEquals(ImageRegistry.Reference("ghcr.io", "vitorpamplona/geode", "1.23.0"), ImageRegistry.parse("ghcr.io/vitorpamplona/geode:1.23.0"))
        val digest = "sha256:" + "0".repeat(64)
        assertEquals(ImageRegistry.Reference("ghcr.io", "vitorpamplona/geode", digest), ImageRegistry.parse("ghcr.io/vitorpamplona/geode@$digest"))
        assertEquals(ImageRegistry.Reference("localhost:5000", "relay", "latest"), ImageRegistry.parse("localhost:5000/relay"))
        assertNull(ImageRegistry.parse(""))
        assertNull(ImageRegistry.parse("two words"))
    }

    @Test
    fun theRegistryIsAskedAnonymouslyThroughItsChallenge() =
        runTest {
            val asked = ArrayList<Pair<String, Map<String, String>>>()
            val http =
                object : HostingHttp {
                    override suspend fun request(
                        method: String,
                        url: String,
                        jsonBody: String?,
                        headers: Map<String, String>,
                    ): HostingHttpResponse {
                        asked += url to headers
                        return when {
                            url.startsWith("https://ghcr.io/token") -> {
                                HostingHttpResponse(200, """{"token":"pull-token"}""")
                            }

                            headers["Authorization"] != "Bearer pull-token" -> {
                                HostingHttpResponse(401, "", mapOf("www-authenticate" to "Bearer realm=\"https://ghcr.io/token\",service=\"ghcr.io\",scope=\"repository:vitorpamplona/geode:pull\""))
                            }

                            url.endsWith("/manifests/1.22.2") -> {
                                HostingHttpResponse(200, "{}")
                            }

                            else -> {
                                HostingHttpResponse(404, "")
                            }
                        }
                    }

                    override suspend fun postForm(
                        url: String,
                        fields: Map<String, String>,
                    ) = throw UnsupportedOperationException()
                }
            val registry = ImageRegistry(http)
            assertEquals(true, registry.exists("ghcr.io/vitorpamplona/geode:1.22.2"))
            assertEquals(false, registry.exists("ghcr.io/vitorpamplona/geode:1.23.0"))
            assertEquals("https://ghcr.io/token?service=ghcr.io&scope=repository%3Avitorpamplona%2Fgeode%3Apull", asked[1].first)
            assertTrue(asked[0].second["Accept"]!!.contains("application/vnd.oci.image.index.v1+json"))
        }

    @Test
    fun aRegistryThatCantBeAskedDoesNotSayTheImageIsMissing() =
        runTest {
            fun registry(answer: () -> HostingHttpResponse) =
                ImageRegistry(
                    object : HostingHttp {
                        override suspend fun request(
                            method: String,
                            url: String,
                            jsonBody: String?,
                            headers: Map<String, String>,
                        ) = answer()

                        override suspend fun postForm(
                            url: String,
                            fields: Map<String, String>,
                        ) = throw UnsupportedOperationException()
                    },
                )
            assertNull(registry { throw IllegalStateException("offline") }.exists("caddy:2.11"))
            assertNull(registry { HostingHttpResponse(500, "") }.exists("caddy:2.11"))
            assertNull(registry { HostingHttpResponse(401, "") }.exists("caddy:2.11"), "no challenge to follow")
            assertNull(registry { HostingHttpResponse(404, "") }.exists("not an image"))
        }

    @Test
    fun aMissingImageStopsTheCreateBeforeAnythingIsRented() =
        runTest {
            val http =
                ScriptedHttp(registryHas = { !it.endsWith("/manifests/${ImageRegistry.parse(ServerRecipes.GEODE_PERSONAL.image)!!.reference}") }) { method, url, _ ->
                    when {
                        url.endsWith("/account") -> HostingHttpResponse(200, """{"account":{"email":"me@example.com","status":"active","droplet_limit":10}}""")
                        url.contains("/regions") -> HostingHttpResponse(200, """{"regions":[{"slug":"fra1","name":"Frankfurt 1"}]}""")
                        url.contains("/sizes") -> HostingHttpResponse(200, """{"sizes":[{"slug":"s-1vcpu-1gb","memory":1024,"vcpus":1,"disk":25,"transfer":1.0,"price_monthly":6.0,"regions":["fra1"],"available":true}]}""")
                        else -> HostingHttpResponse(500, "unexpected $method $url")
                    }
                }
            val digitalOcean = DigitalOceanProvider(http)
            val hosting = PersonalServerHosting(owner, listOf(digitalOcean), HostingSecrets(InMemoryVault()), http, { settings }, { Result.failure(IllegalStateException()) }, pollMs = 1)
            hosting.signIn(digitalOcean, "tok")
            val pick = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)
            hosting.create(digitalOcean, pick.plans[0], pick.plans[0].regions[0])

            val after = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)
            assertEquals(ServerRecipes.GEODE_PERSONAL.image, after.missingImage)
            assertTrue(http.requests.none { it.first == "POST" && it.second.endsWith("/droplets") })
        }

    @Test
    fun reportsParse() {
        assertEquals(SetupReport(SetupReport.Stage.PACKAGES, failed = false), SetupReport.parse("running packages\n"))
        assertEquals(SetupReport(null, failed = false), SetupReport.parse("running something-newer"))
        assertEquals(SetupReport(null, failed = false, done = true), SetupReport.parse("done\n"))
        val failed = SetupReport.parse("failed images\nsetup: stage images\nmanifest unknown\n\n")!!
        assertTrue(failed.failed)
        assertEquals(SetupReport.Stage.IMAGES, failed.stage)
        assertEquals(listOf("setup: stage images", "manifest unknown"), failed.log)
        assertNull(SetupReport.parse("<html>502 Bad Gateway</html>"))
        assertNull(SetupReport.parse(""))
        val long = SetupReport.parse("failed certificate\n" + (1..100).joinToString("\n") { "line $it" })!!
        assertEquals(SetupReport.MAX_LOG_LINES, long.log.size)
        assertEquals("line 100", long.log.last())
    }

    @Test
    fun aFailedSetupEndsTheWaitWithTheMachinesReport() =
        runTest {
            var reportPolls = 0
            val http =
                ScriptedHttp { method, url, _ ->
                    when {
                        url == "https://203.0.113.7/" -> {
                            HostingHttpResponse(502, "")
                        }

                        url == "http://203.0.113.7/amethyst-setup" -> {
                            if (++reportPolls < 3) {
                                HostingHttpResponse(200, "running images\n")
                            } else {
                                HostingHttpResponse(200, "failed images\nsetup: stage images\nError response from daemon: manifest unknown\nsetup: failed at images (exit 1)\n")
                            }
                        }

                        else -> {
                            HostingHttpResponse(404, "unexpected $method $url")
                        }
                    }
                }
            val deployment =
                Deployment(
                    providerId = Deployment.EXISTING,
                    machineId = "",
                    planId = "",
                    regionId = "",
                    recipeId = "geode-personal",
                    recipeVersion = "",
                    monthlyPriceCents = 0,
                    currency = "",
                    createdAt = 0,
                    host = "203.0.113.7",
                    // Not answered yet: a new server joins the lists on its first answer.
                    joinOnFirstAnswer = true,
                )
            val hosting = PersonalServerHosting(owner, emptyList(), HostingSecrets(InMemoryVault()), http, { settings }, { Result.failure(IllegalStateException()) }, pollMs = 1)
            hosting.resume(deployment)

            val failed = assertIs<PersonalServerHosting.Step.Failed>(hosting.step.value)
            assertEquals(deployment, failed.deployment)
            assertEquals(SetupReport.Stage.IMAGES, failed.setup!!.stage)
            assertEquals("Error response from daemon: manifest unknown", failed.setup.log[1])
            assertEquals(3, reportPolls)
        }

    @Test
    fun theScriptReportsEveryStageAndCaddyKeepsServingTheReport() {
        val script = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings)
        SetupReport.Stage.entries.forEach { assertTrue(script.contains("stage ${it.code}\n"), it.code) }
        assertTrue(script.contains("trap finish EXIT"))
        assertTrue(script.contains("python3 -m http.server 80"))
        assertTrue(script.contains("-v amethyst-status:/srv/status:ro"))
        assertTrue(script.contains("handle /amethyst-setup {"))
        // Clients send no SNI for an IP; Caddy must still pick the address's certificate.
        assertTrue(script.contains("default_sni @ADDRESS@"))
        assertTrue(script.contains("report \"done\""))
        // The small server leaves port 80 to Caddy before Caddy starts.
        assertTrue(script.indexOf("systemctl stop amethyst-setup-status >>/var/log/q 2>&1 || true\ndocker run -d --name caddy") > 0)
        assertFalse(script.contains('§'))
    }

    @Test
    fun newDropletsGoInThePersonalRelaysProject() =
        runTest {
            var assigned: String? = null
            val http =
                ScriptedHttp { method, url, body ->
                    when {
                        method == "POST" && url.endsWith("/droplets") -> {
                            HostingHttpResponse(202, """{"droplet":{"id":42,"status":"new","networks":{"v4":[]}}}""")
                        }

                        method == "GET" && url.contains("/projects") -> {
                            HostingHttpResponse(200, """{"projects":[{"id":"p-default","name":"first project"}]}""")
                        }

                        method == "POST" && url.endsWith("/projects") -> {
                            assertEquals(
                                DigitalOceanProvider.PROJECT,
                                Json
                                    .parseToJsonElement(body!!)
                                    .jsonObject["name"]!!
                                    .jsonPrimitive.content,
                            )
                            HostingHttpResponse(201, """{"project":{"id":"p-relays","name":"Personal Relays"}}""")
                        }

                        method == "POST" && url.endsWith("/projects/p-relays/resources") -> {
                            assigned =
                                Json
                                    .parseToJsonElement(body!!)
                                    .jsonObject["resources"]!!
                                    .jsonArray[0]
                                    .jsonPrimitive.content
                            HostingHttpResponse(200, "{}")
                        }

                        else -> {
                            HostingHttpResponse(404, "")
                        }
                    }
                }
            val machine = DigitalOceanProvider(http).create("tok", MachineRequest(name = "n", planId = "p", regionId = "r", userData = "#!/bin/bash"))
            assertEquals("42", machine.id)
            assertEquals("do:droplet:42", assigned)
        }

    @Test
    fun aTokenWithoutProjectScopesStillCreatesTheDroplet() =
        runTest {
            val http =
                ScriptedHttp { method, url, _ ->
                    when {
                        method == "POST" && url.endsWith("/droplets") -> HostingHttpResponse(202, """{"droplet":{"id":42,"status":"new","networks":{"v4":[]}}}""")
                        url.contains("/projects") -> HostingHttpResponse(403, """{"id":"forbidden","message":"You are not authorized to perform this operation"}""")
                        else -> HostingHttpResponse(404, "")
                    }
                }
            assertEquals("42", DigitalOceanProvider(http).create("tok", MachineRequest(name = "n", planId = "p", regionId = "r", userData = "#!/bin/bash")).id)
        }
}
