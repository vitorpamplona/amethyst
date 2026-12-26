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

import com.vitorpamplona.amethyst.commons.hosting.sovereignhybrid.SovereignHybridProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SovereignHybridTest {
    private val token = "shc_live_test"
    private val api = "https://blesta.sovereignhybridcompute.com/user-api/v2"

    /**
     * Sovereign Hybrid's API as its OpenAPI describes it, for one VM: an order invoices, BTCPay
     * pays, and every gated call answers 409 `confirmation_required` until it comes again with
     * the id. A gated call that skips the gate fails the test.
     */
    private class FakeShc : HostingHttp {
        val calls = mutableListOf<Triple<String, String, String?>>()
        var paid = false
        var credit = "0.00"
        var state = "pending"
        var power = "running"
        var canceled = false
        var cloudInit: String? = null
        var reinstalled = false
        var lint: String? = null
        val pending = mutableMapOf<String, String>()
        val snapshots = mutableListOf<String>()

        /** The largest catalog page that fits the app's cap on an answer; past it, the answer is too large. */
        var catalogFits = Int.MAX_VALUE

        var catalog = CATALOG

        /** The `error` object a 502 on a confirmed cloud-init apply carries, or null to apply it. */
        var applyFailure: String? = null

        /** The `error` object a 403 on `/ordering/submit` carries, or null to take the order. */
        var submitRefusal: String? = null

        private fun ok(json: String) = HostingHttpResponse(200, json)

        private fun gate(
            method: String,
            url: String,
            body: String?,
            headers: Map<String, String>,
        ): HostingHttpResponse? {
            val key = "$method $url $body"
            val confirm = headers["X-User-Api-Confirm"]
            // A spent or unknown confirmation starts a new action, as the live host does.
            if (confirm == null || confirm !in pending) {
                val id = "conf_${pending.size + 1}abcdefgh"
                pending[id] = key
                return HostingHttpResponse(409, """{"error":{"code":"confirmation_required","message":"confirm","request_id":"x","details":[]},"confirmation":{"confirmation_id":"$id"}}""")
            }
            check(pending.remove(confirm) == key) { "confirmed a different call: $key" }
            return null
        }

        override suspend fun request(
            method: String,
            url: String,
            jsonBody: String?,
            headers: Map<String, String>,
        ): HostingHttpResponse {
            calls.add(Triple(method, url, jsonBody))
            if (url == "https://203.0.113.9/") return HostingHttpResponse(if (reinstalled) 200 else 502, "{}")
            // The image registry: the recipe's images are there.
            if (!url.startsWith("https://blesta.sovereignhybridcompute.com/user-api/v2")) return HostingHttpResponse(200, "{}")
            check(headers["Authorization"] == "Bearer shc_live_test")
            val path = url.removePrefix("https://blesta.sovereignhybridcompute.com/user-api/v2")
            return when {
                path == "/account" -> {
                    ok("""{"data":{"email":"me@example.com","first_name":"A","last_name":"B"}}""")
                }

                path == "/account/balance" -> {
                    ok("""{"data":{"due":[],"credit":[{"currency":"USD","amount":"$credit"}]}}""")
                }

                path.startsWith("/ordering/catalog") -> {
                    val limit = Regex("limit=(\\d+)").find(path)!!.groupValues[1].toInt()
                    if (limit > catalogFits) throw ResponseTooLargeException(url)
                    ok(catalog)
                }

                path == "/ordering/submit" && submitRefusal != null -> {
                    HostingHttpResponse(403, """{"error":$submitRefusal}""")
                }

                path == "/ordering/submit" -> {
                    check(headers["Idempotency-Key"] != null)
                    gate(method, url, jsonBody, headers) ?: run {
                        HostingHttpResponse(
                            201,
                            """{"data":{"submitted":true,"order":{"order_id":5,"status":"pending"},"invoice":{"invoice_id":77,"currency":"USD","total":"7.32","paid":"0.00","balance_due":"7.32"},"service_ids":[353],"service_id":353}}""",
                        )
                    }
                }

                path == "/payment/77/checkout" -> {
                    gate(method, url, jsonBody, headers) ?: if (paid) {
                        ok("""{"data":{"status":"paid","invoice_id":77,"paid_at":"2026-12-23T00:00:00Z","applied_credit":"0.00"}}""")
                    } else {
                        ok("""{"data":{"status":"checkout_required","checkout_url":"https://pay.example/i/abc","btcpay_invoice_id":"abc","invoice_id":77,"gateway":"btcpay_server","expires_at":"2099-01-01T00:00:00Z"}}""")
                    }
                }

                path == "/vm/353" -> {
                    if (canceled) {
                        HostingHttpResponse(404, """{"error":{"code":"not_found","message":"no","request_id":"x","details":[]}}""")
                    } else {
                        ok("""{"data":{"id":353,"service_status":"${if (state == "ready") "active" else "pending"}","provisioning_state":"$state","ips":[{"ip":"2001:db8::1","cidr":"64","gateway":null,"type":"v6"},{"ip":"203.0.113.9","cidr":"24","gateway":null,"type":"v4"}],"specs":{"memory_mb":4096}}}""")
                    }
                }

                path.startsWith("/vm/353/payments") -> {
                    ok("""{"items":[{"id":77,"invoice_status":"${if (paid) "paid" else "open"}","total":"7.32","paid":"0.00","currency":"USD"}],"pagination":{"total":1,"limit":100,"offset":0,"has_more":false}}""")
                }

                path == "/vm/353/summary" -> {
                    ok("""{"data":{"id":353,"runtime":{"raw_status":"$power","state":"$power","locked":false,"lock":null,"cpu_percent":1,"mem_percent":10}}}""")
                }

                path == "/virtual-machines/353/cloud-init/validate" -> {
                    lint?.let { HostingHttpResponse(422, it) } ?: ok("""{"data":{"service_id":353,"accepted":true,"lintReport":{"accepted":true,"findings":[]}}}""")
                }

                path == "/virtual-machines/353/cloud-init" -> {
                    check(headers["Idempotency-Key"] != null)
                    // The live host spends the confirmation even when its backend fails the apply.
                    if (applyFailure != null && headers["X-User-Api-Confirm"] != null && pending.remove(headers["X-User-Api-Confirm"]) != null) {
                        return HostingHttpResponse(502, """{"error":$applyFailure}""")
                    }
                    gate(method, url, jsonBody, headers) ?: run {
                        cloudInit =
                            Json
                                .parseToJsonElement(jsonBody!!)
                                .jsonObject["cloudInit"]!!
                                .jsonPrimitive.content
                        ok("""{"data":{"service_id":353,"accepted":true}}""")
                    }
                }

                path == "/vm/353/stop" -> {
                    power = "stopped"
                    ok("{}")
                }

                path == "/vm/353/start" -> {
                    power = "running"
                    ok("{}")
                }

                path == "/vm/353/restart" -> {
                    ok("{}")
                }

                path == "/vm/353/reinstall" -> {
                    check(power == "stopped") { "a reinstall needs the VM off" }
                    check(cloudInit != null) { "the seed goes on before the reinstall" }
                    gate(method, url, jsonBody, headers) ?: run {
                        reinstalled = true
                        ok("""{"data":{"id":353,"action":"reinstall","job_id":9,"template":"ubuntu2404-cloud","gui_choice":"none","message":"queued"}}""")
                    }
                }

                path == "/vm/353/jobs/9" || path == "/vm/353/jobs/10" -> {
                    ok("""{"data":{"job_id":9,"service_id":353,"type":"reinstall","status":"completed","progress":100}}""")
                }

                path.startsWith("/orders?") -> {
                    ok("""{"items":[{"order_id":5,"order_number":"A5","status":"${if (paid) "accepted" else "pending"}","invoice_id":77,"currency":"USD","total":"7.32","paid":"0.00","balance_due":"7.32"}],"pagination":{"total":1,"limit":100,"offset":0,"has_more":false}}""")
                }

                path == "/orders/5/cancel" -> {
                    check(!paid)
                    canceled = true
                    ok("""{"data":{"order_id":5,"status":"canceled","invoice_id":77,"deleted_service_ids":[353]}}""")
                }

                path == "/vm/353/cancel" -> {
                    gate(method, url, jsonBody, headers) ?: run {
                        canceled = true
                        ok("""{"data":{"id":353,"service_status":"canceled"}}""")
                    }
                }

                path == "/vm/353/snapshots" && method == "POST" -> {
                    snapshots += "bk_" + "a".repeat(19)
                    HostingHttpResponse(202, """{"data":{"service_id":353,"job_id":10,"type":"snapshot","message":"queued"}}""")
                }

                path.startsWith("/vm/353/snapshots?") -> {
                    ok(
                        """{"items":[${snapshots.joinToString(",") { """{"kind":"snapshot","backup_id":"$it","name":"before","size_bytes":2000000000,"created_epoch":1798000000,"protected":false,"encrypted":false}""" }}],"pagination":{"total":1,"limit":100,"offset":0,"has_more":false}}""",
                    )
                }

                path == "/vm/353/snapshots/delete" -> {
                    gate(method, url, jsonBody, headers) ?: run {
                        snapshots.clear()
                        ok("""{"data":{"service_id":353,"deleted":true}}""")
                    }
                }

                else -> {
                    HostingHttpResponse(404, """{"error":{"code":"not_found","message":"$path","request_id":"x","details":[]}}""")
                }
            }
        }

        override suspend fun postForm(
            url: String,
            fields: Map<String, String>,
        ) = throw UnsupportedOperationException()
    }

    @Test
    fun plansAreTheMonthlyRowsWithUbuntuAndTheirPlaces() =
        runTest {
            val plans = SovereignHybridProvider(FakeShc(), pollMs = 1).plans(token, 1024)
            assertEquals(listOf("12:120:44", "13:130:template"), plans.map { it.id })
            val starter = plans[0]
            assertEquals(732, starter.monthlyPriceCents)
            assertEquals(4096, starter.memoryMb)
            assertEquals(listOf("3" to "KT1-TX", "4" to "CV1-KS"), starter.regions.map { it.id to it.name })
            assertTrue(starter.regions.all { it.coordinates != null }, "the places are on the map")
            // A plan without a place takes the package's default.
            assertEquals(listOf(SovereignHybridProvider.ANY_REGION), plans[1].regions.map { it.id })
        }

    @Test
    fun theLiveCatalogListsItsOptionsPerBillingTerm() =
        runTest {
            // As the live catalog answered on 2026-12-25, trimmed: the package's default image is
            // Debian, and the operating system is an option under each term's options.
            val shc = FakeShc().apply { catalog = LIVE_CATALOG }
            val plans = SovereignHybridProvider(shc, pollMs = 1).plans(token, 1024)
            assertEquals(listOf("23:24:126"), plans.map { it.id })
            val starter = plans.single()
            assertEquals(778, starter.monthlyPriceCents)
            assertEquals(4096, starter.memoryMb)
            assertEquals(8, starter.diskGb)
            assertEquals(listOf("4" to "Katy, Texas"), starter.regions.map { it.id to it.name })
            assertTrue(starter.regions.single().coordinates != null)
        }

    @Test
    fun aRefusedOrderSaysWhatTheHostSaid() =
        runTest {
            val request = MachineRequest("amethyst-test", "12:120:44", "3", "#cloud-config")
            val scope = FakeShc().apply { submitRefusal = """{"code":"insufficient_scope","message":"This key cannot order"}""" }
            val noScope = assertFailsWith<HostingException> { SovereignHybridProvider(scope, pollMs = 1).create(token, request) }
            assertEquals("Sovereign Hybrid Compute refused the key for this: it needs the Full scope (This key cannot order)", noScope.message)

            // What the live API answers an Operate key's order with.
            val operate = FakeShc().apply { submitRefusal = """{"code":"forbidden","message":"This API key is not authorized for this endpoint"}""" }
            val operateKey = assertFailsWith<HostingException> { SovereignHybridProvider(operate, pollMs = 1).create(token, request) }
            assertEquals("Sovereign Hybrid Compute refused the key for this: it needs the Full scope (This API key is not authorized for this endpoint)", operateKey.message)

            val rule = FakeShc().apply { submitRefusal = """{"code":"forbidden","message":"Verify your email before ordering"}""" }
            val refused = assertFailsWith<HostingException> { SovereignHybridProvider(rule, pollMs = 1).create(token, request) }
            assertEquals("Sovereign Hybrid Compute refused this: Verify your email before ordering (forbidden)", refused.message)
        }

    @Test
    fun aFailedApplyShowsTheHostsErrorNotANewChallenge() =
        runTest {
            val shc = FakeShc().apply { applyFailure = """{"code":"upstream_failure","message":"The seed could not be attached","request_id":"x","details":[]}""" }
            val e = assertFailsWith<HostingException> { SovereignHybridProvider(shc, pollMs = 1).install(token, "353", "#!/bin/bash\necho hi\n") }
            assertEquals("Sovereign Hybrid Compute failed to do it: The seed could not be attached (upstream_failure)", e.message)
            assertEquals(null, shc.cloudInit)
        }

    @Test
    fun aCatalogTooLargeForOnePageComesInSmallerOnes() =
        runTest {
            // The live catalog's 100 items passed the 4 MB cap on an answer.
            val shc = FakeShc().apply { catalogFits = 10 }
            val plans = SovereignHybridProvider(shc, pollMs = 1).plans(token, 1024)
            assertEquals(listOf("12:120:44", "13:130:template"), plans.map { it.id })
            val asked =
                shc.calls
                    .map { it.second }
                    .filter { "/ordering/catalog" in it }
                    .map { it.substringAfter("limit=").substringBefore('&') }
            assertEquals(listOf("100", "25", "6"), asked)
        }

    @Test
    fun anItemTooLargeAloneStillFails() =
        runTest {
            val shc = FakeShc().apply { catalogFits = 0 }
            assertFailsWith<ResponseTooLargeException> { SovereignHybridProvider(shc, pollMs = 1).plans(token, 1024) }
        }

    @Test
    fun aStoppedMachineStillGetsItsSetup() =
        runTest {
            // Paid and provisioned, but turned off before its setup went on: the screen used to
            // wait for it to run, forever.
            val shc = FakeShc()
            val provider = SovereignHybridProvider(shc, pollMs = 1)
            val owner = "a".repeat(64)
            val settings = PersonalServerSettings(owner, "b".repeat(64), "wss://nip85.brainstorm.world", 7)
            val status = PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.23.0"}""").jsonObject)
            val secrets = HostingSecrets(InMemoryVault())
            val hosting = PersonalServerHosting(owner, listOf(provider), secrets, shc, { settings }, { Result.success(status) }, pollMs = 1)
            hosting.load()
            hosting.signIn(provider, token)
            val plan = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value).plans[0]
            shc.paid = true
            shc.state = "ready"
            shc.lint = """{"data":{"accepted":false,"lintReport":{"accepted":false,"findings":[{"class":"host-escape","code":"host_escape","severity":"error","message":"no","line":1}]}}}"""
            hosting.create(provider, plan, plan.regions[0])
            assertIs<PersonalServerHosting.Step.Failed>(hosting.step.value)

            // The next attempt, from a screen opened later, finds the machine off.
            shc.lint = null
            shc.power = "stopped"
            val later = PersonalServerHosting(owner, listOf(provider), secrets, shc, { settings }, { Result.success(status) }, pollMs = 1)
            withContext(Dispatchers.Default) { withTimeout(60_000) { later.load() } }
            val running = assertIs<PersonalServerHosting.Step.Running>(later.step.value)
            assertEquals("203.0.113.9", running.deployment.host)
            assertTrue(shc.reinstalled)
        }

    @Test
    fun anOrderWaitsForItsInvoiceThenGetsTheSetupAndAReinstall() =
        runTest {
            val shc = FakeShc()
            val provider = SovereignHybridProvider(shc, pollMs = 1)
            val owner = "a".repeat(64)
            val vault = InMemoryVault()
            val settings = PersonalServerSettings(owner, "b".repeat(64), "wss://nip85.brainstorm.world", 7)
            val status = PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.23.0"}""").jsonObject)
            val hosting = PersonalServerHosting(owner, listOf(provider), HostingSecrets(vault), shc, { settings }, { Result.success(status) }, pollMs = 1)
            hosting.load()
            hosting.signIn(provider, token)
            val pick = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)
            assertEquals("me@example.com", pick.account.label)

            // The order goes through the gate, then the host waits for the invoice.
            val plan = pick.plans[0]
            val follow =
                backgroundScope.launch {
                    hosting.create(provider, plan, plan.regions[0])
                }
            // The deployment is saved on Dispatchers.IO: wait in real time, not the test's.
            var waited = 0
            while (hosting.step.value.let { it !is PersonalServerHosting.Step.Creating || it.paymentUrl == null } && waited++ < 500) {
                withContext(Dispatchers.Default) { delay(10) }
            }
            val awaiting = assertIs<PersonalServerHosting.Step.Creating>(hosting.step.value)
            assertEquals("https://pay.example/i/abc", awaiting.paymentUrl)
            assertNull(awaiting.deployment.host, "no address until the setup is on")
            assertTrue(awaiting.deployment.installPending)
            val order = shc.calls.first { it.second.endsWith("/ordering/submit") }.third!!
            assertTrue("\"module_group_id\":3" in order && "\"44\":\"ubuntu2404-cloud\"" in order, order)

            // Paid: the host provisions, then the app puts the setup on and reinstalls.
            shc.paid = true
            shc.state = "ready"
            follow.join()
            val running = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertEquals("203.0.113.9", running.deployment.host)
            assertEquals(false, running.deployment.installPending)
            val seed = shc.cloudInit!!
            assertTrue(seed.startsWith("#cloud-config\n"))
            assertTrue("   #!/bin/bash" in seed && "owner = \"$owner\"" in seed)
            assertTrue(shc.reinstalled)
            assertTrue(shc.pending.isEmpty(), "every gated call was confirmed once")

            hosting.destroy()
            assertTrue(shc.canceled)
            assertNull(HostingSecrets(vault).deployment(owner))
        }

    @Test
    fun anUnpaidServerIsDestroyedByCancelingItsOrder() =
        runTest {
            val shc = FakeShc()
            val provider = SovereignHybridProvider(shc, pollMs = 1)
            assertEquals(Machine.Status.AWAITING_PAYMENT, provider.machine(token, "353")?.status)
            provider.destroy(token, "353")
            assertTrue(shc.canceled)
            assertTrue(shc.calls.none { it.second.endsWith("/vm/353/cancel") })
            assertNull(provider.machine(token, "353"))
        }

    @Test
    fun aRefusedSetupSaysWhichRuleItBroke() =
        runTest {
            val shc = FakeShc()
            shc.lint = """{"data":{"accepted":false,"lintReport":{"accepted":false,"findings":[{"class":"remote-shell","code":"remote_shell_pipeline","severity":"error","message":"curl piped to a shell","line":12}]}}}"""
            val e = assertFailsWith<HostingException> { SovereignHybridProvider(shc, pollMs = 1).install(token, "353", "#!/bin/bash\necho hi\n") }
            assertTrue("remote_shell_pipeline: curl piped to a shell (line 12)" in e.message!!, e.message)
            assertNull(shc.cloudInit, "nothing applied")
        }

    @Test
    fun snapshotsCarryTheirServerAndDeleteThroughTheGate() =
        runTest {
            val shc = FakeShc()
            shc.state = "ready"
            val provider = SovereignHybridProvider(shc, pollMs = 1)
            provider.snapshot(token, "353", "before")
            val snaps = provider.snapshots(token, "353")
            assertEquals(1, snaps.size)
            assertEquals(2.0, snaps[0].sizeGb)
            provider.deleteSnapshot(token, snaps[0].id)
            assertTrue(provider.snapshots(token, "353").isEmpty())
            // Gone already counts as done.
            provider.deleteSnapshot(token, snaps[0].id)
        }

    @Test
    fun theWholeSetupFitsTheCloudInitCap() {
        val settings = PersonalServerSettings("a".repeat(64), "b".repeat(64), "wss://nip85.brainstorm.world", 100)
        val seed = SetupScript.cloudConfig(SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings))
        assertTrue(seed.length <= SovereignHybridProvider.MAX_CLOUD_INIT, "${seed.length} bytes")
        assertTrue(seed.all { it.code in 1..127 }, "ASCII only")
        assertTrue(seed.startsWith("#cloud-config\n") && seed.trimEnd().endsWith("- [bash, ${SetupScript.CLOUD_CONFIG_PATH}]"))
        // The script comes back byte for byte once YAML takes the indent off.
        val script = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings)
        val block =
            seed
                .substringAfter("  content: |\n")
                .substringBefore("\nruncmd:")
                .lines()
                .joinToString("\n") { it.removePrefix("   ") }
        assertEquals(script.trimEnd('\n'), block)
    }

    @Test
    fun amountsAndPlaces() {
        assertEquals(732, SovereignHybridProvider.cents("7.32"))
        assertEquals(700, SovereignHybridProvider.cents("7"))
        assertEquals(750, SovereignHybridProvider.cents("7.5"))
        assertNull(SovereignHybridProvider.cents("seven"))
        assertTrue(SovereignHybridProvider.coordinatesOf("KT1-TX") != null)
        assertTrue(SovereignHybridProvider.coordinatesOf("Kansas") != null)
        assertNull(SovereignHybridProvider.coordinatesOf("Atlantis"))
    }

    companion object {
        val LIVE_CATALOG =
            """
            {"items":[{"package_id":23,"name":"NVMe VPS - Starter","cpu":1,"memory_mb":4096,"disk_gb":8,"bandwidth_gb":1000,"ipv4":1,"ipv6":0,
            "template":"debian13-cloud","image":{"name":"debian13-cloud","display_name":"Debian 13","default_user":"debian","cloudinit":true},
            "pricing":[{"pricing_id":55,"term":1,"period":"day","price":"0.26","renew":"0.26","setup_fee":"0.00","currency":"USD"},
            {"pricing_id":24,"term":1,"period":"month","price":"7.78","renew":"7.78","setup_fee":"0.00","currency":"USD"}],
            "module_groups":[{"id":4,"name":"Katy, Texas"}],"default_module_group_id":4,"module_group_required":false,
            "available_config_options":[{"pricing_id":24,"term":1,"period":"month","currency":"USD","options":[
            {"option_id":106,"name":"ram","label":"Total RAM","type":"select","values":[{"value_id":745,"name":"4 GB (Base)","value":"4096","default":true}]},
            {"option_id":126,"name":"template","label":"Operating System","type":"select","values":[
            {"value_id":1189,"name":"Rocky Linux 9","value":"rocky9-cloud","default":false},
            {"value_id":913,"name":"Ubuntu 24.04 LTS","value":"ubuntu2404-cloud","default":false}]}]}]}],
            "pagination":{"has_more":false}}
            """.trimIndent()

        /** Two packages: one listing its Operating System option, one only its default template. A 2 GB one is too small. */
        val CATALOG =
            """
            {"items":[
              {"package_id":12,"name":"Starter","cpu":1,"memory_mb":4096,"disk_gb":8,"bandwidth_gb":0,"ipv4":1,"ipv6":1,"template":"debian13-cloud",
               "pricing":[{"pricing_id":119,"term":1,"period":"day","price":"0.24","renew":null,"setup_fee":"0.00","currency":"USD"},
                          {"pricing_id":120,"term":1,"period":"month","price":"7.32","renew":"7.32","setup_fee":"0.00","currency":"USD"}],
               "config_options":[{"id":44,"name":"template","label":"Operating System","type":"select","values":[{"value":"debian13-cloud"},{"value":"ubuntu2404-cloud"}]}],
               "module_groups":[{"id":3,"name":"KT1-TX"},{"id":4,"name":"CV1-KS"}],"default_module_group_id":null,"module_group_required":true},
              {"package_id":13,"name":"Standard","cpu":2,"memory_mb":8192,"disk_gb":40,"bandwidth_gb":4000,"ipv4":1,"ipv6":1,"template":"ubuntu2404-cloud",
               "pricing":[{"pricing_id":130,"term":1,"period":"month","price":"14.00","renew":null,"setup_fee":"0.00","currency":"USD"}],
               "module_groups":[],"default_module_group_id":null,"module_group_required":false},
              {"package_id":11,"name":"Tiny","cpu":1,"memory_mb":512,"disk_gb":8,"bandwidth_gb":0,"ipv4":1,"ipv6":1,"template":null,
               "pricing":[{"pricing_id":110,"term":1,"period":"month","price":"3.00","renew":null,"setup_fee":"0.00","currency":"USD"}],
               "module_groups":[],"default_module_group_id":null,"module_group_required":false}
            ],"pagination":{"total":3,"limit":100,"offset":0,"has_more":false}}
            """.trimIndent()
    }
}
