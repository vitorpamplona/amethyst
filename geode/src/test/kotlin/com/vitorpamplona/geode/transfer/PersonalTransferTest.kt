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
package com.vitorpamplona.geode.transfer

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.geode.personal.PersonalServer
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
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
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Moving a personal server: the new one copies the old one over real sockets and HTTP, signed in
 * as its own key, which the owner granted reads on the old one. Without the grant, the old one's
 * DM and private relays and its file list stay closed to it.
 */
class PersonalTransferTest {
    private val owner = NostrSignerInternal(KeyPair())
    private val stranger = NostrSignerInternal(KeyPair())
    private val http = OkHttpClient()

    private inner class Machine {
        val dir: File = Files.createTempDirectory("personal-transfer").toFile()
        val port = ServerSocket(0).use { it.localPort }
        val base = "http://127.0.0.1:$port"
        val inboxUrl = "ws://127.0.0.1:$port/".normalizeRelayUrl()
        val personal =
            PersonalServer(
                StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path)),
                inboxUrl,
                verify = true,
                parallelVerify = false,
                fullTextSearch = false,
                Nip11RelayInformation(),
                NegentropySettings.Default,
                transferHttp = http,
            )
        val server = KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts, extensions = personal.extensions).start()

        fun close() {
            server.stop()
            personal.close()
            dir.deleteRecursively()
        }
    }

    private val old = Machine()
    private val new = Machine()

    @AfterTest
    fun tearDown() {
        old.close()
        new.close()
    }

    private val bytes = ByteArray(150_000) { (it * 17 % 253).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(bytes).toHexKey()

    private suspend fun fillTheOldServer(): Triple<String, String, String> {
        val post = owner.sign(TextNoteEvent.build("my post"))
        val wrap = GiftWrapEvent.create(stranger.sign(TextNoteEvent.build("hi") { pTag(PTag(owner.pubKey)) }), owner.pubKey)
        val secret = owner.sign(TextNoteEvent.build("private"))
        assertTrue(old.personal.inbox.ingest(post))
        assertTrue(old.personal.dm.ingest(wrap))
        assertTrue(old.personal.private.ingest(secret))
        val auth = BlossomAuthorizationEvent.createUploadAuth(hash, bytes.size.toLong(), "upload", owner, listOf(old.base)).toAuthorizationHeader()
        val upload =
            Request
                .Builder()
                .url("${old.base}/$hash")
                .header("Authorization", auth)
                .put(bytes.toRequestBody("image/png".toMediaType()))
                .build()
        http.newCall(upload).execute().use { assertEquals(201, it.code) }
        return Triple(post.id, wrap.id, secret.id)
    }

    private suspend fun copy(): JsonObject {
        new.personal.importFrom(JsonArray(listOf(JsonPrimitive(old.inboxUrl.url))))
        return withTimeout(60_000) {
            while (new.personal.transfer.running) delay(100)
            new.personal.transfer.status()
        }
    }

    private fun JsonObject.relay(name: String) = this["relays"]!!.jsonArray.map { it.jsonObject }.first { it["name"]!!.jsonPrimitive.content == name }

    private fun JsonObject.str(key: String) = this[key]!!.jsonPrimitive.content

    @Test
    fun aGrantedServerCopiesEverything() =
        runBlocking<Unit> {
            val (post, wrap, secret) = fillTheOldServer()
            val self =
                new.personal
                    .status()["self"]!!
                    .jsonPrimitive.content
            old.personal.grants.grant(JsonArray(listOf(JsonPrimitive(self))))

            val status = copy()
            assertEquals("done", status.str("state"), status.toString())
            assertEquals(
                listOf(post),
                new.personal.inbox.store
                    .query<Event>(Filter())
                    .map { it.id },
            )
            assertEquals(
                listOf(wrap),
                new.personal.dm.store
                    .query<Event>(Filter())
                    .map { it.id },
            )
            assertEquals(
                listOf(secret),
                new.personal.private.store
                    .query<Event>(Filter())
                    .map { it.id },
            )

            val files = status["files"]!!.jsonObject
            assertEquals(1, files["copied"]!!.jsonPrimitive.long.toInt())
            http.newCall(Request.Builder().url("${new.base}/$hash").build()).execute().use { response ->
                assertEquals(200, response.code)
                assertEquals("image/png", response.header("Content-Type"))
                assertContentEquals(bytes, response.body.bytes())
            }

            // Again, after a new DM: only that one comes over, and the file is already here.
            val later = GiftWrapEvent.create(stranger.sign(TextNoteEvent.build("again") { pTag(PTag(owner.pubKey)) }), owner.pubKey)
            assertTrue(old.personal.dm.ingest(later))
            val again = copy()
            assertEquals("done", again.str("state"), again.toString())
            assertEquals(
                1,
                again
                    .relay("dm")["downloaded"]!!
                    .jsonPrimitive.long
                    .toInt(),
            )
            assertEquals(
                0,
                again
                    .relay("inbox")["downloaded"]!!
                    .jsonPrimitive.long
                    .toInt(),
            )
            assertEquals(
                1,
                again["files"]!!
                    .jsonObject["present"]!!
                    .jsonPrimitive.long
                    .toInt(),
            )
            assertEquals(
                2,
                new.personal.dm.store
                    .count(Filter()),
            )
        }

    @Test
    fun whatTheNewServerBannedStaysOut() =
        runBlocking<Unit> {
            val (post, wrap, _) = fillTheOldServer()
            val self =
                new.personal
                    .status()["self"]!!
                    .jsonPrimitive.content
            old.personal.grants.grant(JsonArray(listOf(JsonPrimitive(self))))
            // The owner took a spam DM out on the new server, and banned an author on its inbox.
            new.personal.dm.nip86Server.banStore
                .banEvent(wrap, "spam")
            new.personal.inbox.nip86Server.banStore
                .banPubkey(owner.pubKey, "test")

            val status = copy()
            assertEquals("done", status.str("state"), status.toString())
            assertEquals(
                0,
                new.personal.dm.store
                    .count(Filter()),
                "the banned wrap came back",
            )
            assertEquals(
                0,
                new.personal.inbox.store
                    .count(Filter()),
                "the banned author's $post came back",
            )
        }

    @Test
    fun withoutTheGrantOnlyThePublicInboxComesOver() =
        runBlocking<Unit> {
            val (post, _, _) = fillTheOldServer()
            val status = copy()
            assertEquals("failed", status.str("state"), status.toString())
            assertEquals("done", status.relay("inbox").str("state"))
            // A relay that refuses the copier says so, instead of looking done and empty.
            assertEquals("failed", status.relay("dm").str("state"), status.toString())
            assertEquals("failed", status.relay("private").str("state"), status.toString())
            assertEquals(
                listOf(post),
                new.personal.inbox.store
                    .query<Event>(Filter())
                    .map { it.id },
            )
            assertEquals(
                0,
                new.personal.dm.store
                    .count(Filter()),
            )
            assertEquals(
                0,
                new.personal.private.store
                    .count(Filter()),
            )
            assertEquals("failed", status["files"]!!.jsonObject.str("state"))
            assertNotNull(status["files"]!!.jsonObject["error"])
        }

    @Test
    fun grantsEndAndSurviveARestart() {
        var now = 1_000L
        val file = File(old.dir, "grants-test")
        val grants = ReadGrants(file) { now }
        val key = "a".repeat(64)
        val until = grants.grant(JsonArray(listOf(JsonPrimitive(key), JsonPrimitive(now + 3_600)))).jsonPrimitive.long
        assertEquals(4_600, until)
        assertTrue(ReadGrants(file) { now }.isGranted(key), "kept on disk")
        now = 5_000
        assertTrue(!grants.isGranted(key), "ended by itself")
        // Never longer than the cap.
        val capped = grants.grant(JsonArray(listOf(JsonPrimitive(key), JsonPrimitive(now + 365L * 24 * 3600)))).jsonPrimitive.long
        assertEquals(now + ReadGrants.MAX_SECONDS, capped)
        grants.revoke(JsonArray(listOf(JsonPrimitive(key))))
        assertTrue(!grants.isGranted(key))
    }
}
