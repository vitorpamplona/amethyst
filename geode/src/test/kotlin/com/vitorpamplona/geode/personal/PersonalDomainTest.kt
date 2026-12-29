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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Response
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The owner's own domain: set over `setdomain`, kept across restarts, signed in for, and asked about by the proxy. */
class PersonalDomainTest {
    private val owner = NostrSignerSync(KeyPair())
    private val stranger = NostrSignerSync(KeyPair())
    private val dir = Files.createTempDirectory("personal-domain").toFile()
    private val port = ServerSocket(0).use { it.localPort }
    private val http = OkHttpClient()
    private val domain = "relay.example.com"

    private fun start(): Pair<PersonalServer, KtorRelay> {
        val config = StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path, pull = false))
        val personal = PersonalServer(config, "ws://127.0.0.1:$port/".normalizeRelayUrl(), verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)
        return personal to KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts, extensions = personal.extensions).start()
    }

    private var running: Pair<PersonalServer, KtorRelay>? = null

    private fun stop() {
        running?.let { (p, s) ->
            s.stop()
            p.close()
        }
        running = null
    }

    @AfterTest
    fun tearDown() {
        stop()
        dir.deleteRecursively()
    }

    /** A NIP-86 call to this machine whose token names [signedFor], as a client reaching it at that address would sign it. */
    private fun rpc(
        request: Nip86Request,
        signer: NostrSignerSync = owner,
        signedFor: String = "http://127.0.0.1:$port/",
    ): Pair<Int, Nip86Response?> {
        val body = JsonMapper.toJson(request).encodeToByteArray()
        val auth = signer.sign(HTTPAuthorizationEvent.build(url = signedFor, method = "POST", file = body)).toAuthToken()
        val call =
            Request
                .Builder()
                .url("http://127.0.0.1:$port/")
                .post(body.toRequestBody("application/nostr+json+rpc".toMediaType()))
                .header("Authorization", auth)
                .build()
        return http.newCall(call).execute().use { r -> r.code to if (r.code == 200) JsonMapper.fromJson<Nip86Response>(r.body.string()) else null }
    }

    private fun setDomain(value: JsonElement) = Nip86Request(PersonalDomain.METHOD, JsonArray(listOf(value)))

    private fun stats() = rpc(Nip86Request(PersonalStatus.METHOD, JsonArray(emptyList()))).second!!.result as JsonObject

    @Test
    fun parseTakesOnlyAHostName() {
        assertEquals(domain, PersonalDomain.parse("Relay.Example.COM."))
        assertEquals("a-b.example.co.uk", PersonalDomain.parse("a-b.example.co.uk"))
        listOf("203.0.113.7", "example", "https://$domain", "$domain:443", "$domain/dm", "-a.example.com", "a..com", "a b.com", "").forEach {
            assertNull(PersonalDomain.parse(it), it)
        }
    }

    @Test
    fun theOwnerSetsItAndItOutlivesARestart() {
        running = start()
        assertEquals(403, rpc(setDomain(JsonPrimitive(domain)), stranger).first)
        assertNotNull(rpc(setDomain(JsonPrimitive("203.0.113.7"))).second!!.error)
        // Not yet: a token signed for the domain is a token for another server. (The test relay is ws://, so http.)
        assertEquals(401, rpc(Nip86Request.supportedMethods(), signedFor = "http://$domain/").first)

        assertEquals(JsonPrimitive(domain), rpc(setDomain(JsonPrimitive("Relay.Example.com"))).second!!.result)
        assertEquals(domain, stats()["domain"]!!.jsonPrimitive.content)
        assertEquals(200, rpc(Nip86Request.supportedMethods(), signedFor = "http://$domain/").first)
        assertEquals("$domain\n", File(dir, PersonalDomain.FILE).readText())

        val (personal, _) = running!!
        assertEquals(listOf("ws://$domain/dm"), personal.domain.aliases(personal.dmUrl).map { it.url })

        stop()
        running = start()
        assertEquals(domain, running!!.first.domain.current)
        assertEquals(200, rpc(Nip86Request.supportedMethods(), signedFor = "http://$domain/").first)

        val dropped = rpc(setDomain(JsonNull)).second!!
        assertNull(dropped.error)
        assertTrue(dropped.result == null || dropped.result == JsonNull)
        assertNull(running!!.first.domain.current)
        assertTrue(!File(dir, PersonalDomain.FILE).exists())
        assertEquals(401, rpc(Nip86Request.supportedMethods(), signedFor = "http://$domain/").first)
    }

    @Test
    fun blossomTakesTokensForTheDomainAndLinksToIt() =
        runBlocking {
            running = start()
            val signer = NostrSignerInternal(owner.keyPair)
            val bytes = ByteArray(1000) { it.toByte() }
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).toHexKey()

            fun upload(): Int {
                val auth = runBlocking { BlossomAuthorizationEvent.createUploadAuth(hash, bytes.size.toLong(), "upload", signer, listOf("https://$domain")).toAuthorizationHeader() }
                val call =
                    Request
                        .Builder()
                        .url("http://127.0.0.1:$port/$hash")
                        .put(bytes.toRequestBody("image/png".toMediaType()))
                        .header("Authorization", auth)
                        .build()
                return http.newCall(call).execute().use { r ->
                    if (r.code == 201) assertTrue(r.body.string().contains("\"url\":\"https://$domain/$hash.png\""))
                    r.code
                }
            }

            assertEquals(401, upload())
            rpc(setDomain(JsonPrimitive(domain)))
            assertEquals(201, upload())
        }

    @Test
    fun theProxyMayGetACertificateOnlyForTheOwnersDomain() {
        running = start()
        val ask =
            running!!
                .first.domain
                .AskServer("127.0.0.1", 0)
                .start()
        try {
            fun asked(name: String) = http.newCall(Request.Builder().url("http://127.0.0.1:${ask.boundPort}/?domain=$name").build()).execute().use { it.code }

            assertEquals(404, asked(domain))
            rpc(setDomain(JsonPrimitive(domain)))
            assertEquals(200, asked(domain))
            assertEquals(200, asked("RELAY.example.com"))
            assertEquals(404, asked("evil.example.com"))
            assertEquals(404, http.newCall(Request.Builder().url("http://127.0.0.1:${ask.boundPort}/").build()).execute().use { it.code })
        } finally {
            ask.close()
        }
    }
}
