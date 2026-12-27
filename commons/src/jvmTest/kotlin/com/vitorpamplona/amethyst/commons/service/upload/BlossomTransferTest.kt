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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.Buffer
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Uploads to several servers, downloads and answers, against Blossom servers on loopback. */
class BlossomTransferTest {
    private val a = StubBlossom()
    private val b = StubBlossom()
    private val client = BlossomClient(OkHttpClient())
    private val signer = NostrSignerInternal(KeyPair())
    private val dir = createTempDirectory("blossom").toFile()

    @AfterTest
    fun cleanup() {
        a.close()
        b.close()
        dir.deleteRecursively()
    }

    private fun blob(text: String): BlossomBlob {
        val bytes = text.encodeToByteArray()
        return BlossomBlob(sha256(bytes).toHexKey(), bytes.size.toLong(), "text/plain", HttpBody("text/plain", bytes.size.toLong()) { Buffer().write(bytes) })
    }

    private suspend fun send(blobs: List<BlossomBlob>): List<List<BlossomDelivery>> {
        val servers = listOf(a.url, b.url)
        val tokens = BlossomUploadTokens(signer, servers, "test")
        val batch = tokens.batch(blobs.map { it.hash })
        return blobs.map { BlossomFanOut { client }.upload(it, servers, tokens, batch) }
    }

    @Test
    fun oneTokenCoversEveryBlobAndNamesEveryServer() =
        runBlocking<Unit> {
            val blobs = listOf(blob("one"), blob("two"), blob("three"))
            assertTrue(send(blobs).flatten().all { it.stored != null })
            assertEquals(3, a.blobs.size)
            assertEquals(3, b.blobs.size)
            val ids = (a.uploads() + b.uploads()).map { it.auth!!.id }.toSet()
            assertEquals(1, ids.size)
            val token = a.uploads().first()
            assertEquals(blobs.map { it.hash }, token.authTag("x"))
            assertEquals(listOf("upload"), token.authTag("t"))
            assertEquals(1, token.authTag("server").distinct().size, "both are on 127.0.0.1")
            assertEquals(1, token.authTag("expiration").size)
        }

    @Test
    fun aServerThatReadsOnlyTheFirstHashGetsOneTokenPerBlob() =
        runBlocking<Unit> {
            a.refuse = { r -> if (r.method == "PUT" && r.authTag("x").first() != sha256(r.body).toHexKey()) StubBlossom.Refusal(403, "x tag") else null }
            assertTrue(send(listOf(blob("one"), blob("two"), blob("three"))).flatten().all { it.stored != null })
            // one: the batch token does. two: refused, then its own. three: its own at once.
            assertEquals(listOf(3, 3, 1, 1), a.uploads().map { it.authTag("x").size })
            assertEquals(listOf(3, 3, 3), b.uploads().map { it.authTag("x").size })
        }

    @Test
    fun aServerThatRefusesTheUserCostsOneExtraSignature() =
        runBlocking<Unit> {
            a.refuse = { r -> if (r.method == "PUT") StubBlossom.Refusal(403, "not on the list") else null }
            val deliveries = send(listOf(blob("one"), blob("two"), blob("three")))
            assertTrue(deliveries.all { it[0].status == 403 && it[1].stored != null })
            assertEquals(
                2,
                a
                    .uploads()
                    .map { it.auth!!.id }
                    .toSet()
                    .size,
            )
            assertTrue(deliveries[0][0].error!!.message!!.contains("not on the list"))
        }

    @Test
    fun aRefusedContentDigestIsLeftOut() =
        runBlocking<Unit> {
            a.refuse = { r -> if ("content-digest" in r.headers) StubBlossom.Refusal(400, "bad digest") else null }
            val sent = blob("one")
            val stored = client.upload(sent.body, a.url, null, sha256 = sent.hash, contentDigest = true)
            assertEquals(sent.hash, stored.sha256)
            assertEquals(2, a.uploads().size)
            assertEquals(sent.hash, a.uploads().last().headers["x-sha-256"])
        }

    @Test
    fun aDownloadReplacesTheFileOnlyWithTheRightBytes() =
        runBlocking<Unit> {
            val hash = a.put("new".encodeToByteArray())
            val other = "0".repeat(64)
            a.blobs[other] = "forged".encodeToByteArray()
            val file = File(dir, "f").apply { writeText("old") }

            val mismatch = assertFailsWith<BlossomHashMismatchException> { client.downloadInto("${a.url}/$other", dir.toOkioPath(), expectedHash = other) { "f" } }
            assertEquals(other, mismatch.expected)
            assertEquals("old", file.readText())
            assertNull(client.downloadInto("${a.url}/${"1".repeat(64)}", dir.toOkioPath()) { "f" }.blob)
            assertEquals("old", file.readText())

            val answer = client.downloadInto("${a.url}/$hash", dir.toOkioPath(), expectedHash = hash) { "f" }
            assertEquals(3L, answer.blob!!.size)
            assertEquals("new", file.readText())
            assertEquals(listOf("f"), dir.list()!!.toList(), "no temporary file is left")
        }

    @Test
    fun anAnswerSaysWhyAndAnUnreachableServerThrows() =
        runBlocking<Unit> {
            a.refuse = { StubBlossom.Refusal(401, "log in") }
            val probe = client.probe("0".repeat(64), a.url)
            assertEquals(401, probe.status)
            assertEquals("log in", probe.reason)
            assertTrue(probe.isAuthRefusal)
            assertEquals(401, client.deleteAnswer("0".repeat(64), a.url, null).status)
            assertIs<ServedHead.NeedsAuth>(client.head("${a.url}/x"))
            b.close()
            assertFailsWith<IOException> { client.probe("0".repeat(64), b.url) }
            // The apps' Boolean says no in both cases, as it did.
            assertEquals(false, client.has("0".repeat(64), b.url))
        }

    @Test
    fun aTokenDoesNotFollowARedirectToAnotherHost() =
        runBlocking<Unit> {
            val hash = b.put("moved".encodeToByteArray())
            // localhost and 127.0.0.1 are two hosts to an HTTP client.
            val elsewhere = b.url.replace("127.0.0.1", "localhost")
            a.refuse = { StubBlossom.Refusal(302, location = "$elsewhere/$hash") }
            val answer = client.stream("${a.url}/$hash", BlossomAuth.createGetAuth(hash, "get", signer, listOf(a.url)))
            assertEquals(hash, answer.blob!!.sha256)
            assertTrue("authorization" in a.requests.single().headers)
            assertTrue("authorization" !in b.requests.single().headers)
        }

    @Test
    fun aGetTokenIsForOneBlobOnOneHost() =
        runBlocking<Unit> {
            val header = BlossomAuth.createGetAuth("a".repeat(64), "get", signer, listOf("https://cdn.example.com/x/${"a".repeat(64)}"))
            val token =
                Event.fromJson(
                    Base64
                        .getDecoder()
                        .decode(header.removePrefix("Nostr "))
                        .decodeToString(),
                )
            assertEquals(listOf("cdn.example.com"), token.tags.filter { it[0] == "server" }.map { it[1] })
            assertEquals(listOf("a".repeat(64)), token.tags.filter { it[0] == "x" }.map { it[1] })
        }

    // ── Sites ────────────────────────────────────────────────────────────

    private fun tree(vararg files: Pair<String, String>): File =
        File(dir, "site").apply {
            files.forEach { (path, text) ->
                File(this, path).apply {
                    check(parentFile.isDirectory || parentFile.mkdirs())
                    writeText(text)
                }
            }
        }

    @Test
    fun aPlanFlagsWhatNobodyMeansToPublish() {
        val plan = StaticSitePublisher.plan(tree("index.html" to "x", ".env" to "KEY", ".git/config" to "x", ".well-known/nostr.json" to "{}", "a/.DS_Store" to "x", ".well-known/.x" to "x"))
        assertEquals(setOf("/.env", "/.git/config", "/a/.DS_Store", "/.well-known/.x"), plan.hidden.map { it.path }.toSet())
        assertEquals(6, plan.files.size)
    }

    @Test
    fun aSiteGoesToEveryServerAndTheResultSaysWhoHoldsIt() =
        runBlocking<Unit> {
            b.refuse = { r -> if (r.method == "PUT" && r.body.decodeToString() == "big") StubBlossom.Refusal(413, "too big") else null }
            val plan = StaticSitePublisher.plan(tree("index.html" to "home", "a/one.js" to "same", "a/two.js" to "same", "big.bin" to "big"))
            val result = StaticSitePublisher(client).upload(plan, listOf(b.url, a.url), signer)
            assertEquals(listOf(a.url, b.url), result.holding)
            val refused = result.servers.first { it.server == b.url }
            assertEquals(listOf<Any?>(3, 1, 413), listOf(refused.stored, refused.failed, refused.status))
            assertEquals(listOf(a.url), result.uploaded.first { it.path == "/big.bin" }.servers)
            assertEquals(3, a.uploads().size, "the same bytes under two paths go up once")
            assertEquals(4, result.pathTags.size)
        }

    @Test
    fun aFileNoServerTakesStopsThePublish() =
        runBlocking<Unit> {
            listOf(a, b).forEach { it.refuse = { r -> if (r.method == "PUT") StubBlossom.Refusal(507, "full") else null } }
            val e = assertFailsWith<StaticSitePublisher.FileRefusedException> { StaticSitePublisher(client).upload(StaticSitePublisher.plan(tree("index.html" to "x")), listOf(a.url, b.url), signer) }
            assertEquals("/index.html", e.path)
            assertEquals(listOf<Int?>(507, 507), e.deliveries.map { it.status })
        }

    @Test
    fun aPublishedSiteDownloadsAsItWas() =
        runBlocking<Unit> {
            val source = tree("index.html" to "home", "a/b/one.js" to "same", "a/two.js" to "same", "a%20b.txt" to "x")
            val result = StaticSitePublisher(client).upload(StaticSitePublisher.plan(source), listOf(a.url), signer)
            val target = File(dir, "new/copy")
            val files = StaticSiteDownloader(client).download(result.pathTags, SiteBlobServers(listOf(b.url, a.url)), target)
            assertEquals(result.uploaded.map { it.path }.sorted(), files.map { it.path })
            assertTrue(files.all { it.server == a.url })
            source.walk().filter { it.isFile }.forEach { assertContentEquals(it.readBytes(), File(target, it.relativeTo(source).path).readBytes()) }
            assertEquals(listOf("copy"), target.parentFile.list()!!.toList(), "no temporary directory is left")
        }

    @Test
    fun aSiteWithAMissingOrForgedBlobLeavesNothing() =
        runBlocking<Unit> {
            val result = StaticSitePublisher(client).upload(StaticSitePublisher.plan(tree("index.html" to "home", "b.js" to "b")), listOf(a.url), signer)
            a.blobs[result.uploaded.first { it.path == "/b.js" }.sha256] = "evil".encodeToByteArray()
            val target = File(dir, "copy")
            val e = assertFailsWith<StaticSiteDownloader.UnresolvableFileException> { StaticSiteDownloader(client).download(result.pathTags, SiteBlobServers(listOf(a.url)), target) }
            assertEquals("/b.js", e.path)
            assertEquals(listOf("site"), dir.list()!!.toList())
        }

    @Test
    fun aTargetThatExistsOrIsALinkIsLeftAlone() =
        runBlocking<Unit> {
            val hash = a.put("x".encodeToByteArray())
            val paths =
                listOf(
                    PathTag("/index.html", hash),
                )
            val outside = File(dir, "outside")
            val link = File(dir, "link")
            Files.createSymbolicLink(link.toPath(), outside.toPath())
            assertFailsWith<FileAlreadyExistsException> { StaticSiteDownloader(client).download(paths, SiteBlobServers(listOf(a.url)), link) }
            assertEquals(false, outside.exists())
            assertEquals(0, a.requests.size)
        }

    @Test
    fun blobsRefusedTogetherWaitForOneAnswerAboutTheServer() =
        runBlocking<Unit> {
            a.refuse = { r ->
                if (r.method == "PUT" && r.authTag("x").first() != sha256(r.body).toHexKey()) {
                    StubBlossom.Refusal(403, "x tag")
                } else {
                    // Long enough for the other refusals to arrive while the first blob is being tried again.
                    null.also { Thread.sleep(50) }
                }
            }
            val blobs = (1..6).map { blob("blob $it") }
            val tokens = BlossomUploadTokens(signer, listOf(a.url), "test")
            val batch = tokens.batch(blobs.map { it.hash })
            val answers = coroutineScope { blobs.map { async { BlossomFanOut { client }.upload(it, listOf(a.url), tokens, batch).single() } }.awaitAll() }
            assertEquals(emptyList(), answers.mapNotNull { it.error?.message })
            assertEquals(6, a.blobs.size)
        }

    @Test
    fun aServerThatRefusesTheUserIsProbedOnceHoweverManyBlobsAreRefusedTogether() =
        runBlocking<Unit> {
            a.refuse = { r -> if (r.method == "PUT") StubBlossom.Refusal(403, "not on the list").also { Thread.sleep(50) } else null }
            val blobs = (1..6).map { blob("blob $it") }
            val tokens = BlossomUploadTokens(signer, listOf(a.url), "test")
            val batch = tokens.batch(blobs.map { it.hash })
            val answers = coroutineScope { blobs.map { async { BlossomFanOut { client }.upload(it, listOf(a.url), tokens, batch).single() } }.awaitAll() }
            assertTrue(answers.all { it.status == 403 })
            assertEquals(1, a.uploads().count { it.authTag("x").size == 1 })
        }

    @Test
    fun serversWithoutMirrorShareOneDownload() =
        runBlocking<Unit> {
            StubBlossom().use { c ->
                val hash = a.put("mirrored".encodeToByteArray())
                val outcomes = BlossomUploadMirror.mirror("${a.url}/$hash", hash, 8, "text/plain", listOf(b.url, c.url), signer) { client }
                assertEquals(listOf(null, null), outcomes.map { it.error })
                assertEquals("mirrored", b.blobs.getValue(hash).decodeToString())
                assertEquals("mirrored", c.blobs.getValue(hash).decodeToString())
                assertEquals(1, a.requests.count { it.method == "GET" })
            }
        }

    @Test
    fun aListRefusalKeepsItsStatusAndReason() =
        runBlocking<Unit> {
            a.refuse = { StubBlossom.Refusal(401, "log in") }
            val e = assertFailsWith<BlossomRequestException> { client.list(a.url, "ab".repeat(32), null) }
            assertEquals(401, e.status)
            assertEquals("log in", e.reason)
        }

    @Test
    fun aSiteIsPublishedAFewFilesAtATime() =
        runBlocking<Unit> {
            val now = AtomicInteger()
            val most = AtomicInteger()
            a.refuse = {
                most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
                Thread.sleep(50)
                null.also { now.decrementAndGet() }
            }
            val files = (1..12).map { "f$it.txt" to "file $it" }.toTypedArray()
            val result = StaticSitePublisher(client).upload(StaticSitePublisher.plan(tree(*files)), listOf(a.url), signer)
            assertEquals(12, a.blobs.size)
            assertEquals(result.uploaded.map { it.path }.sorted(), result.uploaded.map { it.path })
            assertTrue(most.get() in 2..4, "${most.get()} at once")
        }
}
