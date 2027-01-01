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
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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

/**
 * A scripted HTTP: answers by "METHOD path-suffix", records every request. An image registry's
 * manifest requests answer from [registryHas] (every image, unless a test says otherwise).
 */
class ScriptedHttp(
    private val registryHas: (url: String) -> Boolean = { true },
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
        if (url.contains("/v2/") && url.contains("/manifests/")) return HostingHttpResponse(if (registryHas(url)) 200 else 404, "{}")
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
        assertTrue("IMG=${ServerRecipes.GEODE_PERSONAL.image}\ndocker pull \$IMG" in script)
        assertTrue("\nAMETHYST_EOF\n" in script, "heredoc terminators start the line")
        assertTrue("ufw allow 22" !in script, "SSH stays closed")
        assertTrue('§' !in script && "@IMAGE@" !in script)
    }

    @Test
    fun aSetupWithoutAVolumeNamesNoDeviceAndNoPackageConfig() {
        // Sovereign Hybrid's cloud-init policy refuses any `/dev/` path (host_escape) and writes
        // under /etc/apt (off_net_package_source), even for /dev/null and unattended-upgrades.
        val script = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings)
        // It reads any `/run` before a word break as the host's /run: /var/run, a run-geode.sh.
        assertFalse(Regex("/run\\b").containsMatchIn(script), script.lines().filter { Regex("/run\\b").containsMatchIn(it) }.joinToString("\n"))
        for (path in listOf("/dev/", " /run/", ">/run/", "'/run/", "/proc/", "/sys/")) {
            assertFalse(path in script, script.lines().filter { path in it }.joinToString("\n"))
        }
        assertFalse("/etc/apt" in script, script.lines().filter { "/etc/apt" in it }.joinToString("\n"))
        // The same policy flagged the line with `command -v` as a host command.
        assertFalse("command -v" in script)
        // And a container started with a host path mounted (`-v /opt/…:…`): the host's directories
        // reach the containers as named volumes bound to them instead.
        assertFalse("-v /" in script, script.lines().filter { "-v /" in it }.joinToString("\n"))
        assertTrue("docker volume create amethyst-§v -o type=none -o o=bind -o device=/opt/amethyst/§v".replace('§', '$') in script)
    }

    @Test
    fun theMachineLooksAfterItself() {
        val script = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings)
        assertTrue("systemctl enable --now amethyst-report.timer amethyst-reboot.timer" in script, "kernel fixes take effect")
        assertTrue("OnCalendar=*-*-* 04:00:00 UTC" in script)
        assertTrue("unattended-upgrades/enable_auto_updates boolean true" in script)
        assertTrue("\"max-size\": \"10m\"" in script, "container logs can't fill the disk")
        assertTrue("OUT=/opt/amethyst/update/host.log" in script, "the report is where geode's logs reads it")
        assertTrue("exec >> \"\$DIR/update.log\"" in script)
        assertTrue("cp -f /var/log/amethyst-setup.log /opt/amethyst/update/setup.log" in script && "trap finish EXIT" in script)
        // Behind NAT (LunaNode) the machine asks the cloud's metadata service for its public address.
        assertTrue("http://169.254.169.254/latest/meta-data/public-ipv4" in script)
        // The address is the one the machine fills in itself, once it knows it.
        val placeholders =
            Regex("@[A-Z_]+@")
                .findAll(script)
                .map { it.value }
                .filter { it != "@ADDRESS@" && it != "@ONION@" }
                .toList()
        assertTrue(placeholders.isEmpty(), "unfilled: $placeholders")
    }

    @Test
    fun theRelayAlsoAnswersAtAnOnion() {
        val script = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings)
        // Tor installs on its own: a machine where it fails still gets its relay.
        assertTrue("if apt-get install -y -q tor; then" in script)
        assertFalse(Regex("apt-get install [^\n]*docker[^\n]* tor").containsMatchIn(script))
        // Every stage the script reports is one the app can show.
        val stages = Regex("(?m)^stage ([a-z]+)").findAll(script).map { it.groupValues[1] }.toList()
        assertTrue(stages.all { SetupReport.Stage.of(it) != null }, "unknown stages: $stages")
        assertTrue("HiddenServiceDir ${SetupScript.ONION_DIR}/\nHiddenServicePort 80 127.0.0.1:7447" in script)
        // geode learns its onion from the hostname Tor wrote, before it starts.
        val toml = SetupScript.geodeToml(settings)
        assertTrue(toml.endsWith("[http]\nalternate_urls = [\"ws://@ONION@/\"]"), toml)
        assertTrue("sed -i \"s/@ONION@/\$ONION/g\" /opt/amethyst/geode/geode.toml" in script)
        assertTrue(script.indexOf("HiddenServiceDir") < script.indexOf("start-geode.sh \"\$IMG\""))
        // Without one the line goes, and the relay still comes up at its address.
        assertTrue("sed -i \"/@ONION@/d\" /opt/amethyst/geode/geode.toml" in script)
        assertTrue("[[ \"\$ONION\" =~ ^[a-z2-7]{56}\\.onion\$ ]]" in script)
        // Tor can't take geode's memory.
        assertTrue("[Service]\nMemoryMax=128M\nRestart=on-failure" in script)
        // No port opens for it: Tor only dials out.
        assertFalse("ufw allow 9" in script)
    }

    @Test
    fun theDataGoesOnTheVolumeWhenThereIsOne() {
        val plain = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings)
        assertTrue("mkfs.ext4" !in plain, "no volume, no formatting")
        val script = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings, "/dev/disk/by-id/scsi-0HC_Volume_77")
        assertTrue("DEV=/dev/disk/by-id/scsi-0HC_Volume_77" in script)
        assertTrue("mkfs.ext4 -q -L ${SetupScript.DATA_LABEL}" in script)
        assertTrue(SetupScript.DATA_MOUNT in script)
        assertTrue("@DEVICE@" !in script && "@DATA_DISK@" !in script)
        // The backup before an update checks the room it needs first.
        assertTrue("not enough disk to back up the databases first" in script)
        assertFailsWith<IllegalArgumentException> { SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings, "/dev/sdb; reboot") }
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
    fun aSetupGoesOnInTheBackgroundAndTellsThePopupHowItEnded() =
        runTest {
            var probes = 0
            val http =
                ScriptedHttp { _, url, _ ->
                    when (url) {
                        "https://203.0.113.7/" -> HostingHttpResponse(if (++probes < 4) 502 else 200, "{}")
                        else -> HostingHttpResponse(404, "")
                    }
                }
            val vault = InMemoryVault()
            // A server made here, the app closed before it first answered.
            val unfinished = Deployment(Deployment.EXISTING, "", "", "", "geode-personal", "", 0, "", 0, host = "203.0.113.7", joinOnFirstAnswer = true)
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(unfinished, 1))
            val status = PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.23.0","disk":null,"stores":{},"blobs":null,"trust":null,"pull":null}""").jsonObject)
            val hosting = PersonalServerHosting(owner, emptyList(), HostingSecrets(vault), http, { settings }, { Result.success(status) }, pollMs = 1, lists = FakeLists())
            val seen = mutableListOf<PersonalServerHosting.Work.Kind?>()
            withContext(Dispatchers.Default) {
                val scope = CoroutineScope(coroutineContext + Job())
                val watching = scope.launch { hosting.work.collect { seen += it?.kind } }
                assertTrue(hosting.start(scope))
                assertFalse(hosting.start(scope), "once per app run")
                withTimeout(10_000) { hosting.work.first { it?.kind == PersonalServerHosting.Work.Kind.READY } }
                watching.cancel()

                // It showed as setting up while it ran, then as ready.
                assertTrue(PersonalServerHosting.Work.Kind.SETTING_UP in seen)
                // Opening the screen counts as seeing it: the popup's end goes.
                val closed = hosting.watch()
                assertEquals(1, hosting.watched.value)
                assertNull(hosting.work.value)
                closed()
                closed()
                assertEquals(0, hosting.watched.value)
                scope.cancel()
            }
        }

    @Test
    fun anEndSeenOnTheScreenDoesNotPopUpWhenTheScreenCloses() =
        runTest {
            var probes = 0
            val http =
                ScriptedHttp { _, url, _ ->
                    when (url) {
                        "https://203.0.113.7/" -> HostingHttpResponse(if (++probes < 4) 502 else 200, "{}")
                        else -> HostingHttpResponse(404, "")
                    }
                }
            val vault = InMemoryVault()
            val unfinished = Deployment(Deployment.EXISTING, "", "", "", "geode-personal", "", 0, "", 0, host = "203.0.113.7", joinOnFirstAnswer = true)
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(unfinished, 1))
            val status = PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.23.0","disk":null,"stores":{},"blobs":null,"trust":null,"pull":null}""").jsonObject)
            val hosting = PersonalServerHosting(owner, emptyList(), HostingSecrets(vault), http, { settings }, { Result.success(status) }, pollMs = 1, lists = FakeLists())
            withContext(Dispatchers.Default) {
                val scope = CoroutineScope(coroutineContext + Job())
                // The screen is open the whole time the setup runs and ends.
                val closed = hosting.watch()
                assertTrue(hosting.start(scope))
                withTimeout(10_000) { hosting.step.first { it is PersonalServerHosting.Step.Running } }
                closed()
                // Leaving it: the popup has nothing to say about an end the screen already showed.
                assertNull(hosting.work.value)
                // Nor once the step updates again.
                hosting.refreshStatus()
                assertNull(hosting.work.value)
                scope.cancel()
            }
        }

    @Test
    fun theCloseButtonHasNothingToHideWhenNothingRuns() {
        val hosting = PersonalServerHosting(owner, emptyList(), HostingSecrets(InMemoryVault()), ScriptedHttp { _, _, _ -> HostingHttpResponse(404, "") }, { settings }, { Result.failure(IllegalStateException()) }, pollMs = 1)
        // Nothing under way: the × has nothing to put away.
        hosting.hideWork()
        assertNull(hosting.work.value)
    }

    @Test
    fun createFollowsTheMachineUntilTheServerAnswersThenDestroys() =
        runTest {
            var polls = 0
            var destroyed = false
            var volumeDeleted = false
            val lists = FakeLists()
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
                            HostingHttpResponse(200, """{"sizes":[{"slug":"s-1vcpu-1gb","memory":1024,"vcpus":1,"disk":25,"transfer":1.0,"price_monthly":6.0,"regions":["fra1"],"available":true}]}""")
                        }

                        method == "POST" && url.endsWith("/volumes") -> {
                            HostingHttpResponse(201, """{"volume":{"id":"vol-1","size_gigabytes":10}}""")
                        }

                        method == "DELETE" && url.endsWith("/volumes/vol-1") -> {
                            volumeDeleted = true
                            HostingHttpResponse(204, "")
                        }

                        method == "POST" && url.endsWith("/droplets") -> {
                            val sent = Json.parseToJsonElement(body!!).jsonObject
                            assertEquals("fra1", sent["region"]!!.jsonPrimitive.content)
                            assertEquals("vol-1", sent["volumes"]!!.jsonArray[0].jsonPrimitive.content)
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
                    lists = lists,
                )
            hosting.load()
            assertIs<PersonalServerHosting.Step.PickProvider>(hosting.step.value)

            hosting.signIn(digitalOcean, "  tok  ")
            val pick = assertIs<PersonalServerHosting.Step.PickPlan>(hosting.step.value)
            assertEquals("tok", vault.values["hosting-token-digitalocean-$owner"])
            assertEquals("fra1", pick.recommendation?.region?.id)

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

            // Its first answer put it in the account's lists, once, and the record says so.
            assertEquals(listOf("203.0.113.7"), lists.joins)
            assertEquals(PersonalServerList.entries.toSet(), hosting.joined.value?.lists)
            assertEquals(false, running.deployment.joinOnFirstAnswer)
            assertEquals(false, HostingSecrets(vault).deployment(owner)?.joinOnFirstAnswer)

            // Undo puts back what the join changed.
            hosting.undoJoin()
            assertNull(hosting.joined.value)
            assertEquals(listOf("203.0.113.7" to PersonalServerList.entries.toSet()), lists.leaves)

            // A restart finds it again, and doesn't join it a second time.
            val again = PersonalServerHosting(owner, listOf(digitalOcean), HostingSecrets(vault), http, { settings }, { Result.success(status) }, pollMs = 1, lists = lists)
            again.load()
            assertIs<PersonalServerHosting.Step.Running>(again.step.value)
            assertEquals(1, lists.joins.size)
            assertNull(again.joined.value)

            // Once it answered, it opens as running even when it doesn't answer now: no setup screen.
            assertEquals(true, HostingSecrets(vault).deployment(owner)?.setUp)
            val down = ScriptedHttp { _, _, _ -> HostingHttpResponse(502, "") }
            val offline = PersonalServerHosting(owner, listOf(DigitalOceanProvider(down)), HostingSecrets(vault), down, { settings }, { Result.failure(Exception("not answering")) }, pollMs = 1, lists = lists)
            withContext(Dispatchers.Default) { withTimeout(10_000) { offline.load() } }
            assertEquals("not answering", assertIs<PersonalServerHosting.Step.Running>(offline.step.value).error)

            lists.held = setOf(PersonalServerList.HOME, PersonalServerList.DM)
            again.destroy(leaveLists = true)
            assertTrue(destroyed)
            assertTrue(volumeDeleted, "the data's disk goes with its machine")
            assertEquals("203.0.113.7" to setOf(PersonalServerList.HOME, PersonalServerList.DM), lists.leaves.last())
            assertIs<PersonalServerHosting.Step.PickProvider>(again.step.value)
            assertNull(HostingSecrets(vault).deployment(owner))

            // The token stays: making the next server skips the sign-in.
            again.pickProvider(digitalOcean)
            assertIs<PersonalServerHosting.Step.PickPlan>(again.step.value)
        }

    @Test
    fun hostOfTakesAnyOfTheServersAddresses() {
        assertEquals("203.0.113.7", PersonalServerHosting.hostOf(" wss://203.0.113.7/dm "))
        assertEquals("relay.example.com:8443", PersonalServerHosting.hostOf("https://Relay.Example.com:8443/"))
        assertEquals("203.0.113.7", PersonalServerHosting.hostOf("203.0.113.7"))
        assertNull(PersonalServerHosting.hostOf(""))
        assertNull(PersonalServerHosting.hostOf("wss://a b/"))
        assertNull(PersonalServerHosting.hostOf("host\nowner = \"x\""))
    }

    @Test
    fun connectKeepsOnlyAServerThatKnowsItsOwner() =
        runTest {
            val http = ScriptedHttp { _, url, _ -> HostingHttpResponse(if (url == "https://203.0.113.7/") 200 else 404, "{}") }
            val vault = InMemoryVault()
            val status = PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.24.0"}""").jsonObject)
            var owned = false
            val lists = FakeLists()
            val hosting =
                PersonalServerHosting(
                    owner = owner,
                    providers = listOf(DigitalOceanProvider(http)),
                    secrets = HostingSecrets(vault),
                    http = http,
                    settings = { settings },
                    fetchStatus = { if (owned) Result.success(status) else Result.failure(IllegalStateException("403 forbidden")) },
                    pollMs = 1,
                    lists = lists,
                )

            hosting.connect("not an address")
            assertEquals(PersonalServerHosting.ConnectError.BAD_ADDRESS, assertIs<PersonalServerHosting.Step.Connect>(hosting.step.value).error)

            hosting.connect("wss://198.51.100.1/")
            assertEquals(PersonalServerHosting.ConnectError.NOT_ANSWERING, assertIs<PersonalServerHosting.Step.Connect>(hosting.step.value).error)

            hosting.connect("wss://203.0.113.7/")
            val refused = assertIs<PersonalServerHosting.Step.Connect>(hosting.step.value)
            assertEquals(PersonalServerHosting.ConnectError.NOT_OWNER, refused.error)
            assertEquals("403 forbidden", refused.detail)
            assertNull(HostingSecrets(vault).deployment(owner))

            owned = true
            hosting.connect("wss://203.0.113.7/")
            val running = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertEquals(false, running.deployment.isManaged)
            assertEquals("1.24.0", running.deployment.recipeVersion)
            // A server connected by address isn't put in the lists on its own.
            assertTrue(lists.joins.isEmpty())

            // Restart: no host token is needed to follow it, and destroy only forgets it.
            val again = PersonalServerHosting(owner, listOf(DigitalOceanProvider(http)), HostingSecrets(vault), http, { settings }, { Result.success(status) }, pollMs = 1)
            again.load()
            assertIs<PersonalServerHosting.Step.Running>(again.step.value)
            again.destroy()
            assertIs<PersonalServerHosting.Step.PickProvider>(again.step.value)
            assertNull(HostingSecrets(vault).deployment(owner))
            assertTrue(http.requests.none { it.first == "DELETE" })
        }

    private fun statusWith(update: String) = PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.22.2","update":$update}""").jsonObject)

    @Test
    fun updateFollowsTheHostUntilItRunsTheDigestOrRollsBack() =
        runTest {
            val old = "sha256:" + "0".repeat(64)
            val new = "sha256:" + "a".repeat(64)
            val recipe = ServerRecipes.GEODE_PERSONAL.copy(version = "2", imageDigest = new)
            val http = ScriptedHttp { _, url, _ -> HostingHttpResponse(if (url == "https://203.0.113.7/") 200 else 404, "{}") }
            val vault = InMemoryVault()
            val answers = ArrayDeque<Result<PersonalServerStatus>>()
            var current: Result<PersonalServerStatus> = Result.success(statusWith("""{"current":"$old","wanted":null,"result":null}"""))
            val asked = mutableListOf<String>()
            val hosting =
                PersonalServerHosting(
                    owner = owner,
                    providers = emptyList(),
                    secrets = HostingSecrets(vault),
                    http = http,
                    settings = { settings },
                    fetchStatus = { answers.removeFirstOrNull() ?: current },
                    requestUpdate = { _, digest -> Result.success(Unit).also { asked += digest } },
                    recipe = recipe,
                    pollMs = 1,
                )
            hosting.connect("203.0.113.7")
            val running = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertEquals(new, hosting.updateAvailable(running.status))

            // The server restarts (a failed read), then runs the new digest.
            answers += Result.failure(IllegalStateException("connection refused"))
            answers += Result.success(statusWith("""{"current":"$old","wanted":"$new","result":null}"""))
            current = Result.success(statusWith("""{"current":"$new","wanted":"$new","result":{"state":"ok","digest":"$new","at":1}}"""))
            hosting.update()
            assertEquals(listOf(new), asked)
            val done = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertEquals(false, done.updating)
            assertNull(hosting.updateAvailable(done.status))
            assertEquals("2", done.deployment.recipeVersion)

            // Trying again after a rollback: the earlier rollback is still on the server while the
            // new attempt runs, so the wait goes on until this attempt's own outcome.
            val earlier = statusWith("""{"current":"$old","wanted":"$new","result":{"state":"rolledback","digest":"$new","at":2,"reason":"the relay did not answer"}}""")
            current = Result.success(earlier)
            hosting.refreshStatus()
            answers += Result.success(earlier)
            answers += Result.success(earlier)
            answers += Result.success(earlier)
            current = Result.success(statusWith("""{"current":"$old","wanted":"$new","result":{"state":"rolledback","digest":"$new","at":3,"reason":"the disk filled"}}"""))
            hosting.update()
            val back = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertEquals(
                "the disk filled",
                back.status
                    ?.update
                    ?.result
                    ?.reason,
            )
            assertEquals(new, hosting.updateAvailable(back.status))

            // No update unit (an older server), or a recipe still on a tag: nothing to offer.
            assertNull(hosting.updateAvailable(PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1"}""").jsonObject)))
            val onTag = PersonalServerHosting(owner, emptyList(), HostingSecrets(vault), http, { settings }, { current }, recipe = recipe.copy(imageDigest = null))
            assertNull(onTag.updateAvailable(back.status))
        }
}

/** Records what the hosting asks of the account's lists. */
private class FakeLists : PersonalServerAccountLists {
    val joins = mutableListOf<String>()
    val leaves = mutableListOf<Pair<String, Set<PersonalServerList>>>()
    var held: Set<PersonalServerList> = emptySet()

    override fun holding(addresses: PersonalServerAddresses) = held

    override suspend fun join(addresses: PersonalServerAddresses): PersonalServerJoin {
        joins += addresses.host
        return PersonalServerJoin(PersonalServerList.entries.toSet(), null)
    }

    override suspend fun leave(
        addresses: PersonalServerAddresses,
        lists: Set<PersonalServerList>,
        restoreFileServer: ServerName?,
    ) {
        leaves += addresses.host to lists
    }

    override suspend fun move(
        from: PersonalServerAddresses,
        to: PersonalServerAddresses,
    ) = emptySet<PersonalServerList>()
}
