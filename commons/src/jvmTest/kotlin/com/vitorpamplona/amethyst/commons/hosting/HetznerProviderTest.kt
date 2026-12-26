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

import com.vitorpamplona.amethyst.commons.hosting.hetzner.HetznerProvider
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Hetzner's answers follow its API reference (hcloud-go's `schema` package mirrors them). */
class HetznerProviderTest {
    private val locations =
        """{"locations":[{"name":"fsn1","city":"Falkenstein","country":"DE"},{"name":"nbg1","city":"Nuremberg","country":"DE"},{"name":"ash","city":"Ashburn, VA","country":"US"}]}"""

    private fun type(
        name: String,
        memory: Double,
        prices: String,
        extra: String = "",
    ) = """{"name":"$name","cores":2,"memory":$memory,"disk":40,"architecture":"x86","deprecated":false,"deprecation":null,"prices":[$prices]$extra}"""

    private fun price(
        location: String,
        net: String,
    ) = """{"location":"$location","price_hourly":{"net":"0.01","gross":"0.01"},"price_monthly":{"net":"$net","gross":"9.99"},"included_traffic":21990232555520}"""

    private val types =
        """{"server_types":[
        ${type("cx22", 4.0, price("fsn1", "3.7900000000") + "," + price("nbg1", "3.7900000000") + "," + price("ash", "4.5900000000"))},
        ${type("cx11", 0.25, price("fsn1", "2.0000000000"))},
        ${type("cx21", 2.0, price("fsn1", "1.0000000000"), ""","deprecated":true""").replace("\"deprecated\":false,", "")},
        ${type("cax11", 4.0, price("fsn1", "3.2900000000") + "," + price("nbg1", "3.2900000000"), ""","locations":[{"name":"fsn1","available":false},{"name":"nbg1","available":true}]""")}
        ]}"""

    @Test
    fun plansArePerPriceWithOnlyOrderableLocations() =
        runTest {
            val http =
                ScriptedHttp { _, url, _ ->
                    when {
                        url.endsWith("/locations") -> HostingHttpResponse(200, locations)
                        url.contains("/server_types") -> HostingHttpResponse(200, types)
                        else -> HostingHttpResponse(404, "")
                    }
                }
            val plans = HetznerProvider(http).plans("tok", 512)

            // Too small (256 MB) and deprecated types are gone; cx22 splits into its EU and US prices.
            assertEquals(listOf("cax11" to 329L, "cx22" to 379L, "cx22" to 459L), plans.map { it.id to it.monthlyPriceCents })
            assertEquals(listOf("nbg1"), plans[0].regions.map { it.id }, "fsn1 is out of stock for cax11")
            assertEquals(listOf("Falkenstein, DE", "Nuremberg, DE"), plans[1].regions.map { it.name })
            assertEquals(listOf("ash"), plans[2].regions.map { it.id })
            assertEquals(4096, plans[1].memoryMb)
            assertEquals(20480, plans[1].transferGb)
            assertEquals("EUR", plans[1].currency)
        }

    @Test
    fun createSendsTheScriptAndReadsTheAddress() =
        runTest {
            var body: String? = null
            val http =
                ScriptedHttp { method, url, b ->
                    when {
                        method == "POST" && url.endsWith("/servers") -> {
                            body = b
                            HostingHttpResponse(201, """{"server":{"id":42,"status":"initializing","public_net":{"ipv4":{"ip":"203.0.113.9"}}},"root_password":null}""")
                        }

                        method == "GET" && url.endsWith("/servers/42") -> {
                            HostingHttpResponse(200, """{"server":{"id":42,"status":"running","public_net":{"ipv4":{"ip":"203.0.113.9"}}}}""")
                        }

                        method == "GET" && url.endsWith("/servers/7") -> {
                            HostingHttpResponse(404, """{"error":{"code":"not_found","message":"server not found"}}""")
                        }

                        method == "DELETE" -> {
                            HostingHttpResponse(200, """{"action":{"id":1}}""")
                        }

                        else -> {
                            HostingHttpResponse(401, """{"error":{"code":"unauthorized","message":"unable to authenticate"}}""")
                        }
                    }
                }
            val hetzner = HetznerProvider(http)
            val created = hetzner.create("tok", MachineRequest("amethyst-aaaa", "cx22", "nbg1", "#!/bin/bash\necho hi"))
            assertEquals("42", created.id)
            assertEquals(Machine.Status.CREATING, created.status)
            val sent = Json.parseToJsonElement(body!!).jsonObject
            assertEquals("cx22", sent["server_type"]!!.jsonPrimitive.content)
            assertEquals("nbg1", sent["location"]!!.jsonPrimitive.content)
            assertEquals("ubuntu-24.04", sent["image"]!!.jsonPrimitive.content)
            assertEquals("#!/bin/bash\necho hi", sent["user_data"]!!.jsonPrimitive.content)
            assertEquals("", sent["labels"]!!.jsonObject["amethyst"]!!.jsonPrimitive.content)

            assertEquals(Machine.Status.RUNNING, hetzner.machine("tok", "42")?.status)
            assertEquals("203.0.113.9", hetzner.machine("tok", "42")?.ipv4)
            assertNull(hetzner.machine("tok", "7"))
            hetzner.destroy("tok", "42")

            val e = assertFailsWith<HostingException> { hetzner.account("bad") }
            assertEquals(401, e.status)
            assertEquals("unable to authenticate", e.message)
        }

    @Test
    fun centsFromHetznersDecimalStrings() {
        assertEquals(379L, HetznerProvider.cents("3.7900000000"))
        assertEquals(1000L, HetznerProvider.cents("10"))
        assertNull(HetznerProvider.cents("n/a"))
    }

    @Test
    fun aVolumeIsMadeInTheMachinesLocationAndPricedPerGb() =
        runTest {
            var sent: String? = null
            val http =
                ScriptedHttp { method, url, body ->
                    when {
                        method == "POST" && url.endsWith("/volumes") -> {
                            sent = body
                            HostingHttpResponse(201, """{"volume":{"id":77,"size":10,"linux_device":"/dev/disk/by-id/scsi-0HC_Volume_77","server":null}}""")
                        }

                        url.endsWith("/pricing") -> {
                            HostingHttpResponse(200, """{"pricing":{"currency":"EUR","volume":{"price_per_gb_month":{"net":"0.0440000000","gross":"0.0523600000"}}}}""")
                        }

                        else -> {
                            HostingHttpResponse(404, "")
                        }
                    }
                }
            val hetzner = HetznerProvider(http, pollMs = 1)
            // Hetzner's smallest volume is 10 GB.
            val volume = hetzner.createVolume("tok", "nbg1", 5, "amethyst-data-1")
            val body = Json.parseToJsonElement(sent!!).jsonObject
            assertEquals("nbg1", body["location"]!!.jsonPrimitive.content)
            assertEquals("10", body["size"]!!.jsonPrimitive.content)
            assertEquals(HostingVolume("77", 10, "/dev/disk/by-id/scsi-0HC_Volume_77"), volume)
            assertEquals(44L, hetzner.volumePriceCents("tok", "nbg1", 10))
        }

    @Test
    fun aVolumeIsDeletedOnceItsServerLetGo() =
        runTest {
            var looks = 0
            var deleted = false
            val http =
                ScriptedHttp { method, url, _ ->
                    when {
                        method == "GET" && url.endsWith("/volumes/77") -> {
                            HostingHttpResponse(200, """{"volume":{"id":77,"server":${if (++looks < 3) "42" else "null"}}}""")
                        }

                        method == "DELETE" && url.endsWith("/volumes/77") -> {
                            assertEquals(3, looks, "not while it is still attached")
                            deleted = true
                            HostingHttpResponse(204, "")
                        }

                        else -> {
                            HostingHttpResponse(404, "")
                        }
                    }
                }
            HetznerProvider(http, pollMs = 1).deleteVolume("tok", "77")
            assertEquals(true, deleted)
        }

    @Test
    fun aFullLocationTriesTheNextNearestOneAndDropsItsVolume() =
        runTest {
            // What Hetzner answered a 6.49 EUR server in Europe: "error during placement".
            val made = mutableListOf<String>()
            val deleted = mutableListOf<String>()
            var volumes = 0
            val http =
                ScriptedHttp { method, url, body ->
                    val location =
                        body?.let {
                            Json
                                .parseToJsonElement(it)
                                .jsonObject["location"]
                                ?.jsonPrimitive
                                ?.content
                        }
                    when {
                        method == "POST" && url.endsWith("/volumes") -> {
                            val id = 70 + ++volumes
                            HostingHttpResponse(201, """{"volume":{"id":$id,"size":10,"linux_device":"/dev/disk/by-id/scsi-0HC_Volume_$id","server":null}}""")
                        }

                        method == "POST" && url.endsWith("/servers") && location != "fsn1" -> {
                            made += location!!
                            HostingHttpResponse(412, """{"error":{"code":"resource_unavailable","message":"error during placement","details":{}}}""")
                        }

                        method == "POST" && url.endsWith("/servers") -> {
                            made += location!!
                            HostingHttpResponse(201, """{"server":{"id":42,"status":"initializing","public_net":{"ipv4":{"ip":"203.0.113.9"}}}}""")
                        }

                        method == "GET" && "/volumes/" in url -> {
                            HostingHttpResponse(200, """{"volume":{"id":1,"server":null}}""")
                        }

                        method == "DELETE" && "/volumes/" in url -> {
                            deleted += url.substringAfterLast('/')
                            HostingHttpResponse(204, "")
                        }

                        url == "https://203.0.113.9/" -> {
                            HostingHttpResponse(200, "{}")
                        }

                        else -> {
                            HostingHttpResponse(404, """{"error":{"code":"not_found","message":"gone"}}""")
                        }
                    }
                }
            val hetzner = HetznerProvider(http, pollMs = 1)
            val owner = "a".repeat(64)
            val secrets = HostingSecrets(InMemoryVault())
            secrets.saveToken(hetzner.id, owner, "tok")
            val settings = PersonalServerSettings(owner, "b".repeat(64), "wss://nip85.brainstorm.world", 7)
            val status = PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.23.0"}""").jsonObject)
            val hosting = PersonalServerHosting(owner, listOf(hetzner), secrets, http, { settings }, { Result.success(status) }, pollMs = 1)
            val europe = listOf(HostingRegion("nbg1", "Nuremberg, DE"), HostingRegion("hel1", "Helsinki, FI"), HostingRegion("fsn1", "Falkenstein, DE"))
            val plan = HostingPlan("cx23", 4096, 2, 40, 20480, 649, "EUR", europe)
            hosting.create(hetzner, plan, europe[0])
            // Nuremberg, then the nearest other (Falkenstein, 140 km) before Helsinki.
            assertEquals(listOf("nbg1", "fsn1"), made)
            assertEquals("fsn1", assertIs<PersonalServerHosting.Step.Running>(hosting.step.value).deployment.regionId)
            assertEquals(listOf("71"), deleted, "the full location's volume goes")

            // Every location full: the user hears it in words, and no volume stays.
            made.clear()
            deleted.clear()
            val full = PersonalServerHosting(owner, listOf(hetzner), secrets, http, { settings }, { Result.success(status) }, pollMs = 1)
            val noRoom = HostingPlan("cx23", 4096, 2, 40, 20480, 649, "EUR", europe.take(2))
            full.create(hetzner, noRoom, europe[0])
            assertEquals(listOf("nbg1", "hel1"), made)
            assertEquals(2, deleted.size)
            val failed = assertIs<PersonalServerHosting.Step.Failed>(full.step.value)
            assertEquals("Hetzner has no room for this size in Nuremberg, DE, Helsinki, FI right now. Pick another size, or try again later.", failed.message)
        }
}
