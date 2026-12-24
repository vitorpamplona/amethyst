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

import com.vitorpamplona.amethyst.commons.hosting.lunanode.LunaNodeProvider
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * LunaNode's adapter against a stand-in that answers as LunaNode's API pages show and checks every
 * request's signature the way LunaNode's own clients make it, with the JVM's HMAC.
 */
class LunaNodeTest {
    private val apiId = "A".repeat(16)
    private val apiKey = (1..128).map { "abcdef0123456789"[it % 16] }.joinToString("")
    private val token = LunaNodeProvider.token(apiId, apiKey)

    private class FakeLunaNode(
        private val apiId: String,
        private val apiKey: String,
    ) : HostingHttp {
        val calls = mutableListOf<Pair<String, Map<String, String>>>()
        val vms = mutableMapOf<String, String>()
        val images = mutableMapOf("94953" to "Ubuntu 24.04 64-bit (template)", "94954" to "Ubuntu 22.04 64-bit (template)")
        val scripts = mutableMapOf<String, String>()
        var credit = "9.566"
        var plan = "79"

        /** What vm/info says after a resize. */
        var afterResize = "shutoff"

        override suspend fun request(
            method: String,
            url: String,
            jsonBody: String?,
            headers: Map<String, String>,
        ) = throw UnsupportedOperationException("LunaNode takes form posts only")

        override suspend fun postForm(
            url: String,
            fields: Map<String, String>,
        ): HostingHttpResponse {
            val handler = url.removePrefix("https://dynamic.lunanode.com/api/")
            check(fields["handler"] == handler)
            val req = fields.getValue("req")
            val mac = Mac.getInstance("HmacSHA512").apply { init(SecretKeySpec(apiKey.toByteArray(), "HmacSHA512")) }
            val expected = mac.doFinal("$handler|$req|${fields["nonce"]}".toByteArray()).joinToString("") { "%02x".format(it) }
            if (fields["signature"] != expected) return HostingHttpResponse(200, """{"success":"no","error":"bad signature"}""")
            val params = Json.parseToJsonElement(req).jsonObject.mapValues { (it.value as JsonPrimitive).content }
            check(params["api_id"] == apiId && params["api_partialkey"] == apiKey.take(64))
            val p = params - "api_id" - "api_partialkey"
            calls += handler to p
            return HostingHttpResponse(200, answer(handler, p))
        }

        private fun answer(
            handler: String,
            p: Map<String, String>,
        ): String =
            when (handler) {
                "billing/credit/" -> {
                    """{"credit":"$credit","success":"yes"}"""
                }

                "region/list/" -> {
                    """{"regions":{"toronto":"Toronto, Canada"},"success":"yes"}"""
                }

                "plan/list/" -> {
                    """{"plans":[
                    {"plan_id":"80","name":"m.2","vcpu":"1","ram":"2048","storage":"20","bandwidth":"2000","price":"0.00972","price_monthly_nice":"$7","regions":["toronto"]},
                    {"plan_id":"79","name":"m.1s","vcpu":"1","ram":"1024","storage":"15","bandwidth":"1000","price":"0.0049","price_monthly_nice":"$3.5","regions":["toronto"]},
                    {"plan_id":"78","name":"s.half","vcpu":"1","ram":"512","storage":"15","price":"0.00625","price_monthly_nice":"$4.5","regions":["toronto"]}
                    ],"success":"yes"}"""
                }

                "image/list/" -> {
                    val list = images.entries.joinToString { (id, name) -> """{"image_id":"$id","name":"$name","region":"toronto","status":"active"}""" }
                    """{"images":[$list],"success":"yes"}"""
                }

                "image/details/" -> {
                    val id = p.getValue("image_id")
                    """{"details":{"name":"${images[id]}","size":"3000000000","status":"active","time_created":"2026-12-22T1${id.last()}:00:00.000000"},"success":"yes"}"""
                }

                "image/delete/" -> {
                    images.remove(p["image_id"])
                    """{"success":"yes"}"""
                }

                "script/create/" -> {
                    scripts["1064"] = p.getValue("content")
                    """{"script_id":"1064","success":"yes"}"""
                }

                "script/delete/" -> {
                    scripts.remove(p["script_id"])
                    """{"success":"yes"}"""
                }

                "vm/create/" -> {
                    if (p["scripts"] !in scripts) {
                        """{"success":"no","error":"invalid script"}"""
                    } else {
                        vms["16b64847-0a86-42ea-bea8-ed60bd960c68"] = "build"
                        """{"vm_id":"16b64847-0a86-42ea-bea8-ed60bd960c68","success":"yes"}"""
                    }
                }

                "vm/list/" -> {
                    """{"vms":[${vms.keys.joinToString { """{"vm_id":"$it","plan_id":"$plan"}""" }}],"success":"yes"}"""
                }

                "vm/info/" -> {
                    """{"info":{"status_raw":"${vms[p["vm_id"]]}","task_state":"","ip":"172.81.176.21"},"success":"yes"}"""
                }

                "vm/resize/" -> {
                    plan = p.getValue("plan_id")
                    vms[p.getValue("vm_id")] = afterResize
                    """{"success":"yes"}"""
                }

                "vm/start/", "vm/reboot/" -> {
                    vms[p.getValue("vm_id")] = "active"
                    """{"success":"yes"}"""
                }

                "vm/delete/" -> {
                    vms.remove(p["vm_id"])
                    """{"success":"yes"}"""
                }

                "vm/usage/" -> {
                    check(p["key"] == "bandwidth")
                    """{"usage":[],"summary":{"samples":"2","first_time":"${p["start"]}","last_time":"${p["end"]}","incoming":"3145728","outgoing":"524288","total":"3670016"},"success":"yes"}"""
                }

                "vm/snapshot/" -> {
                    val id = (images.keys.maxOf { it.toLong() } + 1).toString()
                    images[id] = p.getValue("name")
                    """{"image_id":"$id","success":"yes"}"""
                }

                else -> {
                    """{"success":"no","error":"unknown action"}"""
                }
            }
    }

    private fun provider(host: FakeLunaNode) = LunaNodeProvider(host, pollMs = 1, now = { 1_766_400_000 })

    @Test
    fun theSignatureIsLunaNodesOwn() {
        // The vector from Python's hmac over the same text: what lndynamic-api sends.
        val req = LunaNodeProvider.signedParams(emptyMap(), apiId, apiKey)
        assertEquals("""{"api_id":"$apiId","api_partialkey":"${apiKey.take(64)}"}""", req)
        val mac = Mac.getInstance("HmacSHA512").apply { init(SecretKeySpec(apiKey.toByteArray(), "HmacSHA512")) }
        val expected = mac.doFinal("vm/list/|$req|1766400000".toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(expected, LunaNodeProvider.signature(apiKey, "vm/list/", req, "1766400000"))
        assertTrue(expected.startsWith("692bf6cc4d8c6866c1b5a3fb9fb4cc47"), "Python's hmac.new(key, text, sha512)")
    }

    @Test
    fun theTokenIsBothHalves() {
        assertEquals(apiId to apiKey, LunaNodeProvider.credentials(token))
        // Pasted the other way round, or with a space, still reads.
        assertEquals(apiId to apiKey, LunaNodeProvider.credentials("$apiKey $apiId"))
        assertFailsWith<HostingException> { LunaNodeProvider.credentials("only-one-part") }
    }

    @Test
    fun noCreditMeansNoServer() =
        runTest {
            val host = FakeLunaNode(apiId, apiKey)
            val funded = provider(host).account(token)
            assertTrue(funded.canCreate)
            assertEquals("LunaNode, $9.57 credit", funded.label)

            host.credit = "0"
            val empty = provider(host).account(token)
            assertFalse(empty.canCreate)
            assertTrue(empty.problem!!.contains("Billing"))
        }

    @Test
    fun plansAreMonthlyInDollarsCheapestFirst() =
        runTest {
            val plans = provider(FakeLunaNode(apiId, apiKey)).plans(token, minMemoryMb = 1024)
            assertEquals(listOf("79", "80"), plans.map { it.id })
            assertEquals(350, plans[0].monthlyPriceCents)
            assertEquals("Toronto, Canada", plans[0].regions.single().name)
            assertEquals(15, plans[0].diskGb)
            assertEquals(450, LunaNodeProvider.monthlyCents(null, "0.00625"))
        }

    @Test
    fun theSetupScriptGoesInAsAStartupScriptAndIsDeletedAfter() =
        runTest {
            val host = FakeLunaNode(apiId, apiKey)
            val machine = provider(host).create(token, MachineRequest("amethyst-ab12", "79", "toronto", "#!/bin/bash\necho hi"))
            assertEquals(Machine.Status.CREATING, machine.status)
            val handlers = host.calls.map { it.first }
            assertEquals(listOf("image/list/", "script/create/", "vm/create/", "script/delete/"), handlers)
            val create = host.calls.first { it.first == "vm/create/" }.second
            assertEquals("94953", create["image_id"], "Ubuntu 24.04, found by name")
            assertEquals("1064", create["scripts"])
            assertEquals("amethyst-ab12", create["hostname"])
            assertEquals("#!/bin/bash\necho hi", host.calls.first { it.first == "script/create/" }.second["content"])
            assertTrue(host.scripts.isEmpty())
        }

    @Test
    fun aMachineIsFollowedUntilItRunsAndIsNullOnceGone() =
        runTest {
            val host = FakeLunaNode(apiId, apiKey)
            val luna = provider(host)
            val id = luna.create(token, MachineRequest("amethyst-ab12", "79", "toronto", "x")).id
            assertEquals(Machine.Status.CREATING, luna.machine(token, id)!!.status)
            host.vms[id] = "active"
            val running = luna.machine(token, id)!!
            assertEquals(Machine.Status.RUNNING, running.status)
            assertEquals("172.81.176.21", running.ipv4)

            luna.destroy(token, id)
            assertNull(luna.machine(token, id))
            // Gone already counts as done.
            luna.destroy(token, id)
        }

    @Test
    fun aResizeThatLeavesItOffStartsItAgain() =
        runTest {
            val host = FakeLunaNode(apiId, apiKey)
            host.vms["vm-1"] = "active"
            provider(host).resize(token, "vm-1", "80")
            assertEquals("80", host.plan)
            assertEquals("active", host.vms["vm-1"])
            assertEquals(listOf("vm/resize/", "vm/info/", "vm/start/"), host.calls.map { it.first }.take(3))
        }

    @Test
    fun snapshotsAreThisMachinesOnly() =
        runTest {
            val host = FakeLunaNode(apiId, apiKey)
            val luna = provider(host)
            host.vms["16b64847-0a86"] = "active"
            host.vms["99999999-0000"] = "active"
            luna.snapshot(token, "16b64847-0a86", "amethyst-1-100")
            luna.snapshot(token, "16b64847-0a86", "amethyst-1-200")
            luna.snapshot(token, "99999999-0000", "amethyst-2-100")

            val mine = luna.snapshots(token, "16b64847-0a86")
            assertEquals(listOf("amethyst-1-200", "amethyst-1-100"), mine.map { it.name })
            assertEquals(3.0, mine[0].sizeGb)
            assertTrue(mine.all { it.ready })

            luna.deleteSnapshot(token, mine[0].id)
            assertEquals(listOf("amethyst-1-100"), luna.snapshots(token, "16b64847-0a86").map { it.name })
            assertEquals(1, luna.snapshots(token, "99999999-0000").size)
        }

    @Test
    fun aRefusalCarriesLunaNodesWords() =
        runTest {
            val wrongKey = LunaNodeProvider.token(apiId, apiKey.reversed())
            val e = assertFailsWith<HostingException> { provider(FakeLunaNode(apiId, apiKey)).account(wrongKey) }
            assertEquals("bad signature", e.message)
        }

    @Test
    fun theMonthsTransferIsLunaNodesOwnCountAgainstThePlan() =
        runTest {
            val host = FakeLunaNode(apiId, apiKey)
            val deployment = Deployment(LunaNodeProvider.ID, "vm-1", "79", "toronto", "geode-personal", "1", 350, "USD", 1, "203.0.113.7", transferGb = 1000)
            val usage = assertNotNull(provider(host).transfer(token, deployment))
            val (start, end) = calendarMonthOf(1_766_400_000)
            // Both directions, from the first of the month until now.
            assertEquals(3_670_016L, usage.usedBytes)
            assertEquals(1_000_000_000_000L, usage.includedBytes)
            assertEquals(start to end, usage.periodStart to usage.periodEnd)
            assertEquals(mapOf("vm_id" to "vm-1", "key" to "bandwidth", "start" to start.toString(), "end" to "1766400000"), host.calls.last().second)
        }
}
