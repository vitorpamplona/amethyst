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
import com.vitorpamplona.quartz.utils.LogLevel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The owner reads geode's recent lines and the host's reports with `logs`; no one else can. */
class PersonalLogsTest {
    private val owner = NostrSignerSync(KeyPair())
    private val stranger = NostrSignerSync(KeyPair())
    private val dir = Files.createTempDirectory("personal-logs").toFile()
    private val shared = File(dir, "update")
    private val port = ServerSocket(0).use { it.localPort }
    private val http = OkHttpClient()

    private fun start(withHost: Boolean): Pair<PersonalServer, KtorRelay> {
        val config = StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path, pull = false, update_dir = if (withHost) shared.path else null))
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

    private fun logs(lines: Int? = null) = Nip86Request(PersonalLogs.METHOD, JsonArray(listOfNotNull(lines?.let(::JsonPrimitive))))

    @Test
    fun theOwnerReadsGeodesLinesAndTheHostsReports() {
        shared.mkdirs()
        File(shared, PersonalLogs.HOST).writeText("at 2026-12-22T10:00:00Z\nreboot required: yes\ndisk 3.1G used of 24G (13%)\n")
        File(shared, PersonalLogs.UPDATES).writeText((1..300).joinToString("\n") { "update line $it" } + "\n")
        running = start(withHost = true)
        val (personal, _) = running!!
        personal.logs.log(LogLevel.DEBUG, "Test", "too chatty to keep", null)
        personal.logs.log(LogLevel.WARN, "Test", "the trust provider did not answer", IllegalStateException("timeout"))

        assertEquals(403, rpc(logs(), stranger).first)

        val listed = rpc(Nip86Request.supportedMethods(), owner).second!!.result as JsonArray
        assertTrue(listed.contains(JsonPrimitive(PersonalLogs.METHOD)))

        val read = rpc(logs(20), owner).second!!.result as JsonObject
        val geode = read["geode"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue(geode.any { "W Test: the trust provider did not answer: IllegalStateException: timeout" in it }, "$geode")
        assertTrue(geode.none { "too chatty" in it })
        assertEquals(listOf("at 2026-12-22T10:00:00Z", "reboot required: yes", "disk 3.1G used of 24G (13%)"), read["host"]!!.jsonArray.map { it.jsonPrimitive.content })
        val updates = read["updates"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals((281..300).map { "update line $it" }, updates, "the last 20")
        assertEquals(JsonNull, read["setup"], "no setup report left")
    }

    @Test
    fun withoutTheHostOnlyGeodesLines() {
        running = start(withHost = false)
        val read = rpc(logs(), owner).second!!.result as JsonObject
        assertNotNull(read["geode"]!!.jsonArray)
        assertEquals(JsonNull, read["host"])
        assertEquals(JsonNull, read["updates"])
    }

    @Test
    fun aLongFileIsReadFromItsEnd() {
        val file = File(dir, "big.log")
        file.writeText((1..20_000).joinToString("\n") { "line $it with some padding to make it longer" })
        assertEquals((19_998..20_000).map { "line $it with some padding to make it longer" }, PersonalLogs.lastLines(file, 3))
    }
}
