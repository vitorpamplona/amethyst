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
import com.vitorpamplona.geode.server.OnionLocation
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The server at its .onion (`[http].alternate_urls`, what the setup's Tor hidden service serves):
 * clients that reach it there sign in and call NIP-86 for that address, and answers at the
 * clearnet address point browsers to it with `Onion-Location`. The onion name resolves to loopback
 * here, as Tor's own proxy would hand the connection to the relay.
 */
class PersonalOnionTest {
    private val owner = NostrSignerSync()
    private val port = ServerSocket(0).use { it.localPort }
    private val onion = "a".repeat(56) + ".onion"
    private val onionRoot = "ws://$onion:$port/".normalizeRelayUrl()

    private val config =
        StaticConfig(
            personal = StaticConfig.PersonalSection(owner = owner.pubKey),
            http = StaticConfig.HttpSection(alternate_urls = listOf(onionRoot.url)),
        )
    private val personal = PersonalServer(config, "ws://127.0.0.1:$port/".normalizeRelayUrl(), verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)
    private val server =
        KtorRelay(
            personal.inbox,
            host = "127.0.0.1",
            port = port,
            mounts = personal.mounts,
            httpCommands = config.http.toSettings(),
            alternateUrls = config.http.alternateUrls(),
        ).start()

    /** Dials the onion name at loopback; everything else as usual. */
    private val overTor =
        OkHttpClient
            .Builder()
            .dns { host -> if (host == onion) listOf(InetAddress.getLoopbackAddress()) else Dns.SYSTEM.lookup(host) }
            .build()
    private val clearnet = OkHttpClient.Builder().followRedirects(false).build()

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @AfterTest
    fun teardown() {
        scope.cancel()
        server.stop()
        personal.close()
    }

    private fun get(
        client: OkHttpClient,
        url: String,
    ) = client.newCall(Request.Builder().url(url).build()).execute().use { it.code to it.header(OnionLocation.HEADER) }

    @Test
    fun clearnetAnswersPointBrowsersToTheOnion() {
        assertEquals(426 to "http://$onion:$port/", get(clearnet, "http://127.0.0.1:$port/"))
        assertEquals("http://$onion:$port/dm?from=web", get(clearnet, "http://127.0.0.1:$port/dm?from=web").second)
        // The onion itself doesn't point anywhere.
        assertNull(get(overTor, "http://$onion:$port/").second)
    }

    @Test
    fun aServerWithoutAnOnionSendsNoHeader() {
        val plainPort = ServerSocket(0).use { it.localPort }
        val plainConfig = StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey))
        val plain = PersonalServer(plainConfig, "ws://127.0.0.1:$plainPort/".normalizeRelayUrl(), verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)
        val relay = KtorRelay(plain.inbox, host = "127.0.0.1", port = plainPort, mounts = plain.mounts).start()
        try {
            assertNull(get(clearnet, "http://127.0.0.1:$plainPort/").second)
        } finally {
            relay.stop()
            plain.close()
        }
    }

    @Test
    fun theOwnerSignsInForTheOnionAddress() =
        runBlocking {
            val client = NostrClient(BasicOkHttpWebSocket.Builder { overTor }, scope)
            RelayAuthenticator(client = client, scope = scope) { _, template, _ -> listOf(owner.sign(template)) }
            val privateOverTor = onionRoot.withPath(config.personal.private_path)
            assertEquals("ws://$onion:$port/private", privateOverTor.url)

            val note = owner.sign(TextNoteEvent.build("over tor"))
            var landed = false
            repeat(5) {
                if (!landed) landed = client.publishAndConfirm(note, setOf(privateOverTor), timeoutInSeconds = 3)
                if (!landed) delay(200)
            }
            assertTrue(landed, "the private relay took the owner's note, signed in for the onion")
            val read =
                withTimeout(15_000) {
                    var got = client.fetchAll(privateOverTor.url, Filter(), idleTimeoutMs = 2_000)
                    while (got.isEmpty()) {
                        delay(200)
                        got = client.fetchAll(privateOverTor.url, Filter(), idleTimeoutMs = 2_000)
                    }
                    got
                }
            assertEquals(listOf(note.id), read.map { it.id })
            client.disconnect()
        }

    @Test
    fun nip86TakesATokenSignedForTheOnion() {
        val body = JsonMapper.toJson(Nip86Request.supportedMethods()).encodeToByteArray()

        fun call(signedFor: String): Int {
            val auth = owner.sign(HTTPAuthorizationEvent.build(url = signedFor, method = "POST", file = body)).toAuthToken()
            val request =
                Request
                    .Builder()
                    .url("http://$onion:$port/dm")
                    .post(body.toRequestBody("application/nostr+json+rpc".toMediaType()))
                    .header("Authorization", auth)
                    .build()
            return overTor.newCall(request).execute().use { it.code }
        }
        assertEquals(200, call("http://$onion:$port/dm"))
        assertEquals(401, call("http://${"b".repeat(56)}.onion:$port/dm"))
    }
}
