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
import com.vitorpamplona.amethyst.commons.hosting.sovereignhybrid.SovereignHybridProvider
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What lets the owner reach their server without the app: their own domain, an SSH key, the guide. */
class OwnAccessTest {
    private val owner = "a".repeat(64)
    private val settings = PersonalServerSettings(owner, "b".repeat(64), "wss://nip85.brainstorm.world", 7)

    /** A well-formed key of [type]: the wire format starts with the type's name. */
    private fun keyBody(
        type: String,
        size: Int = 32,
    ): String {
        val name = type.encodeToByteArray()
        val bytes = byteArrayOf(0, 0, 0, name.size.toByte()) + name + byteArrayOf(0, 0, 0, size.toByte()) + ByteArray(size) { (it * 7).toByte() }
        return Base64.encode(bytes)
    }

    private val ed25519 = "ssh-ed25519 ${keyBody("ssh-ed25519")} me@laptop"

    @Test
    fun sshKeysAreCheckedBeforeTheyReachTheShell() {
        val key = assertNotNull(SshPublicKey.parse("  $ed25519\n"))
        assertEquals("ssh-ed25519", key.type)
        assertEquals("me@laptop", key.comment)
        assertNotNull(SshPublicKey.parse("ecdsa-sha2-nistp256 ${keyBody("ecdsa-sha2-nistp256", 65)}"))

        listOf(
            "",
            "ssh-ed25519",
            "ssh-dss ${keyBody("ssh-dss")}",
            // The body says it's another type: a key pasted with the wrong prefix, or cut short.
            "ssh-rsa ${keyBody("ssh-ed25519")}",
            "ssh-ed25519 AAAA",
            "ssh-ed25519 ${keyBody("ssh-ed25519")} me\$(reboot)\nAMETHYST_EOF",
            "ssh-ed25519 ${keyBody("ssh-ed25519")}\nrm -rf /",
            "ssh-ed25519 ${keyBody("ssh-ed25519")} caf\u00e9",
        ).forEach { assertNull(SshPublicKey.parse(it), it) }
    }

    @Test
    fun aKeyOpensSshForThatKeyAlone() {
        val closed = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings)
        assertTrue("ufw allow 22" !in closed && "authorized_keys" !in closed && "@SSH@" !in closed)

        val open = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings, sshKey = SshPublicKey.parse(ed25519))
        assertTrue("<<'AMETHYST_EOF'\n$ed25519\nAMETHYST_EOF\n" in open, "the key goes through a quoted heredoc")
        assertTrue("PasswordAuthentication no" in open)
        assertTrue("ufw allow 22/tcp\nufw --force enable" in open, "opened before the firewall comes up")
        // SHC takes 64 KB of startup script: a setup with a key still fits.
        assertTrue(open.encodeToByteArray().size <= SovereignHybridProvider.MAX_STARTUP_SCRIPT, "${open.length} bytes")
    }

    @Test
    fun caddyAsksGeodeBeforeACertificateForAnotherName() {
        val script = SetupScript.render(ServerRecipes.GEODE_PERSONAL, settings)
        assertTrue("on_demand_tls {\n\t\task http://127.0.0.1:7449/\n\t}" in script)
        // A handshake without SNI asks for the address itself: Caddy says yes to that one and asks
        // geode for every other name.
        assertTrue("http://127.0.0.1:7449 {\n\tbind 127.0.0.1\n\t@address query domain=@ADDRESS@\n\trespond @address 200\n\treverse_proxy geode:7448\n}" in script)
        assertTrue("https:// {\n\ttls {\n\t\ton_demand\n\t}\n\treverse_proxy geode:7447\n}" in script)
        assertTrue("domain_ask_port = 7448" in script)
        // The port is never published: only Caddy, on the Docker network, reaches it.
        assertTrue("7448:7448" !in script)
    }

    @Test
    fun domainsAreHostNamesOnly() {
        assertEquals("relay.example.com", PersonalServerDomain.parse(" https://Relay.Example.com/ "))
        assertEquals("me.example.co.uk", PersonalServerDomain.parse("me.example.co.uk."))
        listOf("", "203.0.113.7", "localhost", "relay.example.com:443", "relay.example.com/dm", "-a.example.com", "a..com", "a b.com").forEach {
            assertNull(PersonalServerDomain.parse(it), it)
        }
    }

    private class Calls : PersonalServerRpc {
        val made = mutableListOf<Triple<String, String, JsonArray>>()
        var refuse: String? = null

        override suspend fun call(
            relay: NormalizedRelayUrl,
            method: String,
            params: JsonArray,
        ): Result<JsonElement?> {
            made += Triple(relay.url, method, params)
            return refuse?.let { Result.failure(IllegalStateException(it)) } ?: Result.success(params.firstOrNull())
        }
    }

    private class Moves(
        val fail: Boolean = false,
    ) : PersonalServerAccountLists {
        val moved = mutableListOf<Pair<String, String>>()

        override fun holding(addresses: PersonalServerAddresses) = emptySet<PersonalServerList>()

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
            if (fail) throw IllegalStateException("the relays refused the list")
            moved += from.host to to.host
            return emptySet()
        }
    }

    @Test
    fun theListsMoveToTheDomainOnlyOnceItAnswersAsThisServer() =
        runTest {
            val self = "c".repeat(64)
            var dnsReady = false
            var answeringSelf = self
            val http =
                ScriptedHttp { _, url, _ ->
                    when (url) {
                        "https://203.0.113.7/" -> HostingHttpResponse(200, """{"self":"$self"}""")
                        "https://relay.example.com/" -> if (dnsReady) HostingHttpResponse(200, """{"self":"$answeringSelf"}""") else throw IllegalStateException("no such host")
                        else -> HostingHttpResponse(404, "")
                    }
                }
            var serverDomain: String? = null
            val calls = Calls()
            val moves = Moves()
            val vault = InMemoryVault()
            val hosting =
                PersonalServerHosting(
                    owner = owner,
                    providers = listOf(DigitalOceanProvider(http)),
                    secrets = HostingSecrets(vault),
                    http = http,
                    settings = { settings },
                    fetchStatus = {
                        val domain = serverDomain?.let { "\"$it\"" } ?: "null"
                        Result.success(PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.24.0","self":"$self","domain":$domain,"domain_ready":true}""").jsonObject))
                    },
                    pollMs = 1,
                    lists = moves,
                    rpc = { relay, method, params -> calls.call(relay, method, params).also { if (method == PersonalServerDomain.METHOD) serverDomain = (params.firstOrNull() as? JsonPrimitive)?.takeIf { it != JsonNull }?.content } },
                    domainTimeoutMs = 50,
                )
            hosting.connect("wss://203.0.113.7/")
            assertTrue(assertIs<PersonalServerHosting.Step.Running>(hosting.step.value).status!!.domainReady)

            hosting.setDomain("not a domain")
            assertEquals(PersonalServerHosting.DomainCheck.State.INVALID, hosting.domainCheck.value!!.state)
            assertTrue(calls.made.isEmpty())

            // The record isn't there yet: the server knows the name, nothing else changes.
            hosting.setDomain("Relay.Example.com")
            assertEquals(Triple("wss://203.0.113.7/", "setdomain", JsonArray(listOf(JsonPrimitive("relay.example.com")))), calls.made.single())
            assertEquals(PersonalServerHosting.DomainCheck.State.NOT_YET, hosting.domainCheck.value!!.state)
            assertTrue(moves.moved.isEmpty())
            assertNull(assertIs<PersonalServerHosting.Step.Running>(hosting.step.value).deployment.domain)

            // Something else answers there: not this server.
            dnsReady = true
            answeringSelf = "d".repeat(64)
            hosting.checkDomain()
            assertEquals(PersonalServerHosting.DomainCheck.State.NOT_YET, hosting.domainCheck.value!!.state)
            assertTrue(moves.moved.isEmpty())

            answeringSelf = self
            hosting.checkDomain()
            assertNull(hosting.domainCheck.value)
            assertEquals(listOf("203.0.113.7" to "relay.example.com"), moves.moved)
            val running = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertEquals("relay.example.com", running.deployment.domain)
            assertEquals(
                "wss://relay.example.com/dm",
                running.deployment.addresses!!
                    .dm.url,
            )
            assertEquals("203.0.113.7", running.deployment.ipAddresses!!.host)
            assertEquals("relay.example.com", HostingSecrets(vault).deployment(owner)!!.domain)

            // Back to the IP: the lists first, then the server forgets the name, asked at the IP.
            hosting.removeDomain()
            assertEquals("relay.example.com" to "203.0.113.7", moves.moved.last())
            assertEquals(Triple("wss://203.0.113.7/", "setdomain", JsonArray(listOf(JsonNull))), calls.made.last())
            assertNull(assertIs<PersonalServerHosting.Step.Running>(hosting.step.value).deployment.domain)
            assertNull(HostingSecrets(vault).deployment(owner)!!.domain)
        }

    private fun deployment(
        providerId: String,
        sshKey: String? = null,
        domain: String? = null,
        volume: Boolean = false,
    ) = Deployment(
        providerId = providerId,
        machineId = "42",
        planId = "s-1vcpu-1gb",
        regionId = "fra1",
        recipeId = "geode-personal",
        recipeVersion = "2",
        monthlyPriceCents = 600,
        currency = "USD",
        createdAt = 0,
        host = "203.0.113.7",
        volumeId = if (volume) "vol-1" else null,
        domain = domain,
        sshKey = sshKey,
    )

    @Test
    fun theGuideSaysHowToReachUpdateExportAndMoveThisServer() {
        val npub = "npub1owner"
        val plain = PersonalServerGuide.render(deployment(DigitalOceanProvider.ID), npub, "DigitalOcean")
        assertTrue("`wss://203.0.113.7/dm`" in plain)
        assertTrue("Launch Recovery Console" in plain, "no key: the host's console")
        assertTrue("ssh root@" !in plain)
        assertTrue("/var/lib/docker/volumes/geode-data/_data" in plain)
        assertTrue("/opt/amethyst/update/wanted" in plain)
        assertTrue("grantread" in plain && "importfrom" in plain)
        assertTrue("kind 10063" in plain, "without a domain a move changes the lists")
        assertTrue("private key must never be pasted" in plain)

        val withKey = PersonalServerGuide.render(deployment(DigitalOceanProvider.ID, sshKey = ed25519, domain = "relay.example.com", volume = true), npub, "DigitalOcean")
        assertTrue("ssh root@203.0.113.7" in withKey)
        assertTrue("Launch Recovery Console" !in withKey)
        assertTrue("`wss://relay.example.com/private`" in withKey)
        assertTrue("Point `relay.example.com`'s A record at the new IP" in withKey)
        assertTrue("${SetupScript.DATA_MOUNT}/geode" in withKey)

        assertTrue("no console is documented" in PersonalServerGuide.render(deployment(SovereignHybridProvider.ID), npub, "Sovereign Hybrid Compute"))
    }

    private val onDomain =
        Deployment(
            providerId = Deployment.EXISTING,
            machineId = "",
            planId = "",
            regionId = "",
            recipeId = "geode-personal",
            recipeVersion = "",
            monthlyPriceCents = 0,
            currency = "",
            createdAt = 1,
            host = "203.0.113.7",
            domain = "relay.example.com",
        )

    @Test
    fun theDomainStaysWhenTheListsCantGoBackToTheIp() =
        runTest {
            val vault = InMemoryVault()
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(onDomain, 1))
            val calls = Calls()
            val http = ScriptedHttp { _, _, _ -> HostingHttpResponse(200, "{}") }
            val hosting =
                PersonalServerHosting(
                    owner = owner,
                    providers = emptyList(),
                    secrets = HostingSecrets(vault),
                    http = http,
                    settings = { settings },
                    fetchStatus = { Result.success(PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.24.0","domain":"relay.example.com"}""").jsonObject)) },
                    pollMs = 1,
                    lists = Moves(fail = true),
                    rpc = calls,
                )
            hosting.load()
            hosting.removeDomain()
            // The lists still name the domain, so the server keeps serving it.
            val running = assertIs<PersonalServerHosting.Step.Running>(hosting.step.value)
            assertNotNull(running.error)
            assertEquals("relay.example.com", running.deployment.domain)
            assertEquals("relay.example.com", HostingSecrets(vault).deployment(owner)?.domain)
            assertTrue(calls.made.none { it.second == PersonalServerDomain.METHOD })
        }

    @Test
    fun theAssistantsRemoveDomainStopsWhenTheListsCantGoBack() =
        runTest {
            val vault = InMemoryVault()
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(onDomain, 1))
            val calls = Calls()
            val maintenance =
                PersonalServerMaintenance(
                    owner = owner,
                    providers = emptyList(),
                    secrets = HostingSecrets(vault),
                    sync = DeploymentSync.None,
                    fetchStatus = { Result.failure(IllegalStateException("not asked")) },
                    fetchLogs = { _, _ -> Result.failure(IllegalStateException("not asked")) },
                    requestUpdate = { _, _ -> Result.failure(IllegalStateException("not asked")) },
                    rpc = calls,
                    lists = Moves(fail = true),
                )
            assertFailsWith<IllegalStateException> { maintenance.removeDomain() }
            assertEquals("relay.example.com", HostingSecrets(vault).deployment(owner)?.domain)
            assertTrue(calls.made.isEmpty())
        }
}
