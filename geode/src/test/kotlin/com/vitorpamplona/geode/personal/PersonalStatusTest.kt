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

import com.vitorpamplona.geode.BuildConfig
import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Response
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The owner manages their server over plain NIP-86 with NIP-98: `stats` tells them how it is doing,
 * and `banevent` takes a spam DM out for good, even when an old relay offers it again.
 */
class PersonalStatusTest {
    private val owner = NostrSignerSync(KeyPair())
    private val stranger = NostrSignerSync(KeyPair())
    private val dir = Files.createTempDirectory("personal-status").toFile()
    private val port = ServerSocket(0).use { it.localPort }
    private val config = StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path, pull = false))
    private val http = OkHttpClient()

    private fun personal() = PersonalServer(config, "ws://127.0.0.1:$port/".normalizeRelayUrl(), verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)

    private var personal = personal()
    private var server = KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts, extensions = personal.extensions).start()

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
    fun onlyTheOwnerReadsTheStats() {
        // A store's file appears with its first event.
        assertTrue(runBlocking { personal.admit(owner.sign(TextNoteEvent.build("hello"))) })
        val (code, response) = rpc("/", Nip86Request(PersonalStatus.METHOD), owner)
        assertEquals(200, code)
        val stats = response!!.result as JsonObject
        assertEquals(BuildConfig.VERSION, stats["version"]!!.jsonPrimitive.content)
        val disk = stats["disk"]!!.jsonObject
        assertTrue(disk["free"]!!.jsonPrimitive.long > 0 && disk["total"]!!.jsonPrimitive.long >= disk["free"]!!.jsonPrimitive.long)
        assertTrue(stats["stores"]!!.jsonObject["inbox"]!!.jsonPrimitive.long > 0, "the inbox's database is on disk")
        assertEquals(0L, stats["blobs"]?.let { if (it is JsonNull) 0L else it.jsonObject["count"]!!.jsonPrimitive.long })
        assertEquals(0L, stats["trust"]!!.jsonObject["follows"]!!.jsonPrimitive.long)
        assertEquals(JsonNull, stats["pull"])

        // From the DM relay too, and listed.
        val listed = rpc("/dm", Nip86Request.supportedMethods(), owner).second!!.result as JsonArray
        assertTrue(listed.contains(JsonPrimitive(PersonalStatus.METHOD)))

        assertEquals(403, rpc("/", Nip86Request(PersonalStatus.METHOD), stranger).first)
        assertEquals(403, rpc("/dm", Nip86Request(PersonalStatus.METHOD), stranger).first)
    }

    @Test
    fun aBannedSpamDmStaysOutAfterARestart() =
        runBlocking {
            val wrap = GiftWrapEvent.create(stranger.sign(TextNoteEvent.build("buy now")), owner.pubKey)
            assertTrue(personal.admit(wrap))

            val (code, response) = rpc("/dm", Nip86Request("banevent", JsonArray(listOf(JsonPrimitive(wrap.id), JsonPrimitive("spam")))), owner)
            assertEquals(200, code)
            assertEquals(null, response!!.error)
            assertEquals(0, personal.dm.store.count(Filter(ids = listOf(wrap.id))), "the ban removed it")
            assertTrue(File(dir, "dm.state.json").isFile)

            server.stop()
            personal.close()
            personal = personal()
            server = KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts, extensions = personal.extensions).start()

            assertFalse(personal.admit(wrap), "an old relay offering it again doesn't bring it back")
            assertEquals(0, personal.dm.store.count(Filter(ids = listOf(wrap.id))))
        }
}
