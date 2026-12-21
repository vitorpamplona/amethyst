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
package com.vitorpamplona.geode.perf

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The load for the personal server's memory test (geode/plans/2026-12-20-personal-relay.md, step 5).
 * Off unless `-DpersonalMemTest=<phase>`:
 *
 *  - `generate`: into `-DpersonalMemDir`, the owner's and the provider's keys, 300k signed NIP-85
 *    cards (`cards.ndjson`, for the provider relay) and 100k of the owner's notes (`inbox.ndjson`,
 *    imported into the inbox before it starts).
 *  - `load`: against the personal server at `-DpersonalMemUrl`, 100 clients each holding a live
 *    subscription, then 2,000 of the owner's notes published through them, every one delivered
 *    to all 100.
 *
 * The container, its memory limit and the sampling are the shell's; see the plan.
 */
class PersonalMemoryHarness {
    private val phase = System.getProperty("personalMemTest")
    private val dir = File(System.getProperty("personalMemDir") ?: "/tmp/personal-memtest")

    private fun ownerKeys() = KeyPair(Hex.decode(File(dir, "owner.sec").readText().trim()))

    @Test
    fun generate() {
        if (phase != "generate") return
        dir.mkdirs()
        val owner = KeyPair()
        val provider = NostrSignerSync()
        File(dir, "owner.sec").writeText(owner.privKey!!.toHexKey())
        File(dir, "owner.pub").writeText(owner.pubKey.toHexKey())
        File(dir, "provider.pub").writeText(provider.pubKey)

        val random = Random(7)
        val at = TimeUtils.now() - 3600
        File(dir, "cards.ndjson").bufferedWriter().use { out ->
            repeat(300_000) { i ->
                val subject = Hex.encode(random.nextBytes(32))
                val rank = 1 + random.nextInt(100)
                // A provider signs in batches that share a created_at, like Brainstorm.
                val card = provider.sign<Event>(at - i / 5_000, UserAssertionEvent.KIND, arrayOf(arrayOf("d", subject), arrayOf("rank", rank.toString())), "")
                out.write(card.toJson())
                out.newLine()
            }
        }
        val signer = NostrSignerSync(owner)
        File(dir, "inbox.ndjson").bufferedWriter().use { out ->
            repeat(100_000) { i ->
                out.write(signer.sign(TextNoteEvent.build("note $i: " + "x".repeat(random.nextInt(40, 400)), createdAt = at - i * 30L)).toJson())
                out.newLine()
            }
        }
        println("generated in $dir")
    }

    @Test
    fun load() =
        runBlocking {
            if (phase != "load") return@runBlocking
            val url: NormalizedRelayUrl = requireNotNull(System.getProperty("personalMemUrl")).normalizeRelayUrl()
            val owner = NostrSignerSync(ownerKeys())
            // OkHttp runs at most 64 calls at once (5 per host) and a socket holds its call open:
            // without this, client 65 never connects.
            val http =
                OkHttpClient
                    .Builder()
                    .dispatcher(
                        Dispatcher().apply {
                            maxRequests = 1_000
                            maxRequestsPerHost = 1_000
                        },
                    ).build()
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val delivered = AtomicInteger(0)
            val listener =
                object : SubscriptionListener {
                    override suspend fun onEvent(
                        event: Event,
                        isLive: Boolean,
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        if (isLive) delivered.incrementAndGet()
                    }
                }
            val clients =
                List(100) { i ->
                    NostrClient(BasicOkHttpWebSocket.Builder { http }, scope).also {
                        it.subscribe("live$i", mapOf(url to listOf(Filter(authors = listOf(owner.pubKey), since = TimeUtils.now()))), listener)
                    }
                }
            delay(5_000)
            val started = System.currentTimeMillis()
            repeat(2_000) { i ->
                val note = owner.sign(TextNoteEvent.build("live $i") { pTag(PTag(owner.pubKey)) })
                assertTrue(clients[i % clients.size].publishAndConfirm(note, setOf(url)), "note $i refused")
            }
            val deadline = System.currentTimeMillis() + 60_000
            while (delivered.get() < 200_000 && System.currentTimeMillis() < deadline) delay(250)
            println("published 2000 in ${System.currentTimeMillis() - started} ms; delivered ${delivered.get()} of 200000 live")
            clients.forEach { it.disconnect() }
            scope.cancel()
        }

    /** Streams [UPLOAD_BYTES] of seeded noise; the same seed gives the same bytes on every pass. */
    private fun noise(sink: (ByteArray, Int) -> Unit) {
        val random = Random(11)
        val chunk = ByteArray(1 shl 20)
        var left = UPLOAD_BYTES
        while (left > 0) {
            random.nextBytes(chunk)
            val n = minOf(left, chunk.size.toLong()).toInt()
            sink(chunk, n)
            left -= n
        }
    }

    @Test
    fun upload() =
        runBlocking {
            if (phase != "upload") return@runBlocking
            val url = requireNotNull(System.getProperty("personalMemUrl")).normalizeRelayUrl()
            val base = url.url.replaceFirst("ws", "http").trimEnd('/')
            val digest = MessageDigest.getInstance("SHA-256")
            noise { b, n -> digest.update(b, 0, n) }
            val hash = digest.digest().toHexKey()
            val owner = NostrSignerInternal(ownerKeys())
            val auth = BlossomAuthorizationEvent.createUploadAuth(hash, UPLOAD_BYTES, "memory test", owner, listOf(base)).toAuthorizationHeader()
            val body =
                object : RequestBody() {
                    override fun contentType() = "application/octet-stream".toMediaType()

                    override fun contentLength() = UPLOAD_BYTES

                    override fun writeTo(sink: BufferedSink) = noise { b, n -> sink.write(b, 0, n) }
                }
            val http =
                OkHttpClient
                    .Builder()
                    .readTimeout(5, TimeUnit.MINUTES)
                    .writeTimeout(5, TimeUnit.MINUTES)
                    .build()
            val started = System.currentTimeMillis()
            http
                .newCall(
                    Request
                        .Builder()
                        .url("$base/$hash")
                        .put(body)
                        .header("Authorization", auth)
                        .build(),
                ).execute()
                .use {
                    assertTrue(it.code == 201 || it.code == 200, "upload answered ${it.code}: ${it.header("X-Reason")}")
                }
            val uploaded = System.currentTimeMillis() - started
            val back = MessageDigest.getInstance("SHA-256")
            http.newCall(Request.Builder().url("$base/$hash").build()).execute().use { response ->
                val buffer = ByteArray(1 shl 16)
                response.body.byteStream().use { input ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        back.update(buffer, 0, n)
                    }
                }
            }
            assertTrue(back.digest().toHexKey() == hash, "download differs")
            println("uploaded ${UPLOAD_BYTES shr 20} MiB in $uploaded ms; downloaded in ${System.currentTimeMillis() - started - uploaded} ms")
        }

    companion object {
        private const val UPLOAD_BYTES = 300L shl 20
    }
}
