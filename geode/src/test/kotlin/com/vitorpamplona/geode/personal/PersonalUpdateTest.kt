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
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Response
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The owner asks for another image with `update`; geode only writes the digest for the host's unit. */
class PersonalUpdateTest {
    private val owner = NostrSignerSync(KeyPair())
    private val stranger = NostrSignerSync(KeyPair())
    private val dir = Files.createTempDirectory("personal-update").toFile()
    private val updateDir = File(dir, "update")
    private val port = ServerSocket(0).use { it.localPort }
    private val http = OkHttpClient()
    private val digest = "sha256:" + "ab".repeat(32)

    private fun start(update: Boolean): Pair<PersonalServer, KtorRelay> {
        val config = StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path, pull = false, update_dir = if (update) updateDir.path else null))
        val personal = PersonalServer(config, "ws://127.0.0.1:$port/".normalizeRelayUrl(), verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)
        return personal to KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts, extensions = personal.extensions).start()
    }

    private var running: Pair<PersonalServer, KtorRelay>? = null

    @AfterTest
    fun tearDown() {
        running?.let { (p, s) ->
            s.stop()
            p.close()
        }
        dir.deleteRecursively()
    }

    private fun rpc(
        request: Nip86Request,
        signer: NostrSignerSync,
    ): Pair<Int, Nip86Response?> {
        val url = "http://127.0.0.1:$port/"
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

    private fun update(value: String) = Nip86Request(PersonalUpdate.METHOD, JsonArray(listOf(JsonPrimitive(value))))

    @Test
    fun theOwnerWritesTheWantedDigestForTheHost() {
        running = start(update = true)

        val listed = rpc(Nip86Request.supportedMethods(), owner).second!!.result as JsonArray
        assertTrue(listed.contains(JsonPrimitive(PersonalUpdate.METHOD)))

        assertEquals(403, rpc(update(digest), stranger).first)
        assertFalse(File(updateDir, PersonalUpdate.WANTED).exists())

        // Only a digest: never an image name, a tag, or anything that could reach the host's shell.
        listOf("ghcr.io/evil/geode@$digest", "latest", "sha256:" + "AB".repeat(32), "$digest; reboot").forEach {
            val (code, response) = rpc(update(it), owner)
            assertEquals(200, code)
            assertNotNull(response!!.error, "refused $it")
        }
        assertFalse(File(updateDir, PersonalUpdate.WANTED).exists())

        val (code, response) = rpc(update(digest), owner)
        assertEquals(200, code)
        assertEquals(null, response!!.error)
        assertEquals("$digest\n", File(updateDir, PersonalUpdate.WANTED).readText())

        // The host's unit reports back through the same folder.
        File(updateDir, PersonalUpdate.CURRENT).writeText("sha256:" + "cd".repeat(32) + "\n")
        File(updateDir, PersonalUpdate.RESULT).writeText("rolledback $digest 1766000000 the relay did not answer\n")
        val stats = rpc(Nip86Request(PersonalStatus.METHOD), owner).second!!.result as JsonObject
        val reported = stats["update"]!!.jsonObject
        assertEquals(digest, reported["wanted"]!!.jsonPrimitive.content)
        assertEquals("sha256:" + "cd".repeat(32), reported["current"]!!.jsonPrimitive.content)
        val result = reported["result"]!!.jsonObject
        assertEquals("rolledback", result["state"]!!.jsonPrimitive.content)
        assertEquals(1766000000L, result["at"]!!.jsonPrimitive.long)
        assertEquals("the relay did not answer", result["reason"]!!.jsonPrimitive.content)
    }

    @Test
    fun withoutTheHostsUnitThereIsNoUpdateMethod() {
        running = start(update = false)
        val listed = rpc(Nip86Request.supportedMethods(), owner).second!!.result as JsonArray
        assertFalse(listed.contains(JsonPrimitive(PersonalUpdate.METHOD)))
        val stats = rpc(Nip86Request(PersonalStatus.METHOD), owner).second!!.result as JsonObject
        assertEquals(JsonNull, stats["update"])
    }
}
