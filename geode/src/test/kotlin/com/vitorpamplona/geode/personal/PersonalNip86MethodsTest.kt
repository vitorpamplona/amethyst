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
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Method
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Response
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A personal relay's policy already says who may write, so the NIP-86 allow lists and kind lists,
 * which could only narrow it, aren't offered on any route. Bans and the relay's name still are.
 */
class PersonalNip86MethodsTest {
    private val owner = NostrSignerSync(KeyPair())
    private val stranger = NostrSignerSync(KeyPair())
    private val dir = Files.createTempDirectory("personal-nip86").toFile()
    private val port = ServerSocket(0).use { it.localPort }
    private val config = StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path, pull = false))
    private val http = OkHttpClient()
    private val personal = PersonalServer(config, "ws://127.0.0.1:$port/".normalizeRelayUrl(), verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)
    private val server = KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts, extensions = personal.extensions).start()

    @AfterTest
    fun tearDown() {
        server.stop()
        personal.close()
        dir.deleteRecursively()
    }

    private fun rpc(
        path: String,
        request: Nip86Request,
        signer: NostrSignerSync,
    ): Pair<Int, Nip86Response?> {
        val url = "http://127.0.0.1:$port$path"
        val body = JsonMapper.toJson(request).encodeToByteArray()
        val auth = signer.sign(HTTPAuthorizationEvent.build(url = url, method = "POST", file = body)).toAuthToken()
        val call =
            Request
                .Builder()
                .url(url)
                .post(body.toRequestBody("application/nostr+json+rpc".toMediaType()))
                .header("Authorization", auth)
                .build()
        return http.newCall(call).execute().use { r -> r.code to if (r.code == 200) JsonMapper.fromJson<Nip86Response>(r.body.string()) else null }
    }

    @Test
    fun noRouteOffersAnAllowList() {
        for (path in listOf("/", "/dm", "/private")) {
            val (code, response) = rpc(path, Nip86Request(Nip86Method.SUPPORTED_METHODS), owner)
            assertEquals(200, code, path)
            val methods = (response!!.result as JsonArray).map { it.jsonPrimitive.content }
            NOT_OFFERED.forEach { assertFalse(it in methods, "$path offers $it") }
            listOf(Nip86Method.BAN_PUBKEY, Nip86Method.UNBAN_PUBKEY, Nip86Method.BAN_EVENT, Nip86Method.CHANGE_RELAY_NAME).forEach {
                assertTrue(it in methods, "$path lacks $it")
            }
        }
    }

    @Test
    fun anAllowCallIsRefusedAndChangesNothing() {
        val (code, response) = rpc("/", Nip86Request.allowPubkey(stranger.pubKey, "test"), owner)
        assertEquals(200, code)
        assertEquals("method not supported: ${Nip86Method.ALLOW_PUBKEY}", response!!.error)
        assertNull(response.result)
        // The owner can still ban, so the route itself works.
        val (banCode, ban) = rpc("/", Nip86Request.banPubkey(stranger.pubKey, "spam"), owner)
        assertEquals(200, banCode)
        assertNull(ban!!.error)
    }

    @Test
    fun aStrangerLearnsNothingAboutWhatIsOffered() {
        assertEquals(403, rpc("/", Nip86Request.allowPubkey(stranger.pubKey, "me"), stranger).first)
        assertEquals(403, rpc("/dm", Nip86Request(Nip86Method.DISALLOW_KIND), stranger).first)
    }
}
