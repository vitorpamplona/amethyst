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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The `blossom` verbs against Blossom servers on loopback. Every call names its server, so no relay is asked. */
class BlossomCommandsTest {
    private val a = StubBlossom()
    private val b = StubBlossom()
    private val dir: File = Files.createTempDirectory("amy-blossom").toFile()

    @AfterTest
    fun cleanup() {
        a.close()
        b.close()
        dir.deleteRecursively()
    }

    private fun json(vararg argv: String) = amy("--json", "--secret-backend", "plaintext", *argv)

    private fun withAccount(body: () -> Unit) =
        withSharedAmyHome {
            assertEquals(0, json("--account", "alice", "init").exit)
            body()
        }

    private fun hashOf(text: String) = sha256(text.encodeToByteArray()).toHexKey()

    private fun put(text: String) = a.put(text.encodeToByteArray())

    private fun file(
        name: String,
        text: String,
    ) = File(dir, name).apply { writeText(text) }.path

    private fun CliResult.objects() = stdoutLines.map(JsonNode::parse)

    private fun CliResult.errors() =
        stderr
            .lines()
            .filter { it.startsWith("{") }
            .map(JsonNode::parse)

    private fun piped(
        stdin: String,
        vararg argv: String,
    ) = amyPiped(stdin, "--json", "--secret-backend", "plaintext", *argv)

    // ── list ─────────────────────────────────────────────────────────────

    @Test
    fun aListIsJsonUnderTheDescriptorsOwnNames() =
        withAccount {
            val hash = put("one")
            val r = json("blossom", "list", "--server", a.url)
            assertEquals(0, r.exit, r.stderr)
            val blob = r.objects().single()["blobs"].single()
            assertEquals(listOf("url", "sha256", "size", "type", "uploaded"), listOf("url", "sha256", "size", "type", "uploaded").filter { blob.has(it) })
            assertEquals(hash, blob["sha256"].asText())
            put("two")
            val lines = amy("--jsonl", "blossom", "list", "--server", a.url)
            assertEquals(2, lines.objects().size, lines.stderr)
            assertEquals(hash, lines.objects().first()["sha256"].asText())
        }

    @Test
    fun someoneElsesListNeedsNoAccount() {
        put("one")
        val r = json("blossom", "list", "ab".repeat(32), "--server", a.url)
        assertEquals(0, r.exit, r.stderr)
        assertEquals(null, a.requests.single().auth)
        assertEquals(2, amy("--jsonl", "blossom", "check", "--server", a.url, "ab".repeat(32)).exit)
    }

    // ── check and delete ─────────────────────────────────────────────────

    @Test
    fun checkLooksAtEveryHashItWasGiven() {
        val one = put("one")
        val two = put("two")
        assertEquals(0, json("blossom", "check", "--server", a.url, one, two.uppercase()).exit)
        val missing = "0".repeat(64)
        val r = json("blossom", "check", "--server", a.url, "$one,$two", missing, "${a.url}/$one.png")
        assertEquals(1, r.exit)
        val result = r.objects().single()
        assertEquals(false, result["all_found"].asBoolean())
        assertEquals(listOf(one, two, missing, one), result["results"].map { it["sha256"].asText() })
        assertEquals(404, result["results"][2]["status"].asInt())
        assertEquals(2, json("blossom", "check", "--server", a.url, one, "nothex").exit)
    }

    @Test
    fun checkTellsAnUnreachableServerFromAMissingBlob() {
        val url = b.url
        b.close()
        val result =
            json("blossom", "check", "--server", url, "0".repeat(64))
                .also { assertEquals(1, it.exit) }
                .objects()
                .single()["results"]
                .single()
        assertEquals(true, result["unreachable"].asBoolean())
        assertEquals(false, result["found"].asBoolean())
    }

    @Test
    fun aHostWithoutASchemeIsAMistakeAndNotAMissingBlob() {
        for (argv in listOf(listOf("check", "0".repeat(64)), listOf("list", "ab".repeat(32)), listOf("download", "0".repeat(64)))) {
            val r = json("blossom", *argv.toTypedArray(), "--server", "cdn.example.com")
            assertEquals(2, r.exit, "$argv")
            assertContains(r.stderr, "https://cdn.example.com")
        }
    }

    @Test
    fun deleteTakesSeveralAndSignsEachOnItsOwn() =
        withAccount {
            val one = put("one")
            val two = put("two")
            val r = json("blossom", "delete", one, "0".repeat(64), two, "--server", a.url)
            assertEquals(1, r.exit)
            assertEquals(listOf(true, false, true), r.objects().map { it["deleted"].asBoolean() })
            assertEquals(404, r.objects()[1]["status"].asInt())
            assertTrue(a.blobs.isEmpty())
            assertEquals(listOf(listOf(one), listOf("0".repeat(64)), listOf(two)), a.requests.map { it.authTag("x") })
            assertEquals(2, json("blossom", "delete", "nothex", "--server", a.url).exit)
        }

    // ── download ─────────────────────────────────────────────────────────

    @Test
    fun oneOutIsALiteralNameAndSeveralGoByPosition() {
        val one = put("one")
        val two = put("two")
        val comma = File(dir, "a,b.txt")
        assertEquals(0, json("blossom", "download", "${a.url}/$one", "--out", comma.path).exit)
        assertEquals("one", comma.readText())

        val x = File(dir, "x")
        val y = File(dir, "y")
        assertEquals(0, json("blossom", "download", one, two, "--server", a.url, "--out", "${x.path},${y.path}").exit)
        assertEquals("one two", "${x.readText()} ${y.readText()}")
        assertEquals(2, json("blossom", "download", one, two, "--server", a.url, "--out", x.path).exit)
        assertEquals(2, json("blossom", "download", one, "--out", x.path, "--out-dir", dir.path, "--server", a.url).exit)
    }

    @Test
    fun aDirectoryGetsEachBlobUnderItsHash() {
        val one = put("one")
        val out = File(dir, "new")
        val r = piped("$one.txt\n${"0".repeat(64)}\n${a.url}/$one\n", "blossom", "download", "--server", a.url, "--out-dir", out.path)
        assertEquals(1, r.exit)
        assertEquals(setOf(one, "$one.txt"), out.list()!!.toSet())
        assertEquals(1, r.errors().single()["input_index"].asInt())
        assertEquals("not_found", r.errors().single()["error"].asText())
    }

    @Test
    fun forgedBytesAreNotSaved() {
        val hash = "ab".repeat(32)
        a.blobs[hash] = "forged".encodeToByteArray()
        val out = File(dir, "f").apply { writeText("old") }
        val r = json("blossom", "download", hash, "--server", a.url, "--out", out.path)
        assertEquals(1, r.exit)
        assertEquals("hash_mismatch", r.errors().single()["error"].asText())
        assertEquals("old", out.readText())
    }

    @Test
    fun aUrlWithoutAHashStillDownloads() {
        a.refuse = { null }
        a.blobs["page"] = "hello".encodeToByteArray()
        val r = json("blossom", "download", "${a.url}/page.html")
        assertEquals(0, r.exit, r.stderr)
        assertEquals(hashOf("hello"), r.objects().single()["sha256"].asText())
        assertTrue(r.objects().single()["saved_to"].isNull)
        assertTrue(r.objects().single().has("note"))
    }

    @Test
    fun stdoutCarriesTheBytesAndStderrTheResult() {
        val one = put("one\u0000\nraw")
        val r = json("blossom", "download", one, "--server", a.url, "--out", "-")
        assertEquals("one\u0000\nraw", r.stdout)
        assertEquals("-", JsonNode.parse(r.stderr.trim())["saved_to"].asText())
    }

    @Test
    fun aRefusalSaysItsStatusAndReason() {
        a.refuse = { StubBlossom.Refusal(403, "members only") }
        val r = json("blossom", "download", "0".repeat(64), "--server", a.url)
        assertEquals(1, r.exit)
        val error = r.errors().single()
        assertEquals("http_error 403 members only", "${error["error"].asText()} ${error["status"].asInt()} ${error["reason"].asText()}")
        assertEquals(1, a.requests.size, "without an account there is nothing to sign with")
    }

    @Test
    fun aPrivateBlobIsAskedForAgainSigned() =
        withAccount {
            val one = put("one")
            a.refuse = { if (it.auth == null) StubBlossom.Refusal(401, "log in") else null }
            assertEquals(0, json("blossom", "download", one, "--server", a.url).exit)
            assertEquals(0, json("blossom", "check", one, "--server", a.url).exit)
            assertEquals(listOf(null, "get", null, "get"), a.requests.map { it.authTag("t").firstOrNull() })
            assertEquals(listOf(one), a.requests[1].authTag("x"))
            assertEquals(listOf("127.0.0.1"), a.requests[1].authTag("server"))
            // Nothing to scope a token to: a plain page is not signed for.
            a.requests.clear()
            assertEquals(1, json("blossom", "download", "${a.url}/page.html").exit)
            assertEquals(1, a.requests.size)
        }

    // ── upload ───────────────────────────────────────────────────────────

    @Test
    fun severalServersEachGetTheBytesUnderOneToken() =
        withAccount {
            val r = json("blossom", "upload", file("1", "one"), file("2", "two"), "--server", "${a.url},${b.url}")
            assertEquals(0, r.exit, r.stderr)
            val results = r.objects()
            assertEquals(listOf(hashOf("one"), hashOf("two")), results.map { it["sha256"].asText() })
            assertEquals(listOf(a.url), results.map { it["server"].asText() }.distinct())
            assertEquals(b.url, results[0]["mirrored"].single().asText())
            assertEquals(2, b.blobs.size)
            assertEquals(1, (a.uploads() + b.uploads()).map { it.auth!!.id }.toSet().size)
        }

    @Test
    fun aNamedServerThatFailsIsAFailureAndNoneStandsIn() =
        withAccount {
            a.refuse = { r -> if (r.method == "PUT") StubBlossom.Refusal(507, "full") else null }
            val r = json("blossom", "upload", file("1", "one"), "--server", a.url, "--server", b.url)
            assertEquals(1, r.exit)
            val result = r.objects().single()
            assertEquals(b.url, result["server"].asText())
            assertEquals(507, result["mirror_failed"].single()["status"].asInt())
            b.refuse = a.refuse
            val none = json("blossom", "upload", file("2", "two"), "--server", "${a.url},${b.url}")
            assertEquals(1, none.exit)
            assertEquals("upload_failed", none.errors().single()["error"].asText())
        }

    @Test
    fun everyFileIsCheckedBeforeTheFirstIsSent() =
        withAccount {
            assertEquals(2, json("blossom", "upload", file("1", "one"), "${dir.path}/nope", "--server", "${a.url},${b.url}").exit)
            assertEquals(2, json("blossom", "upload", dir.path, "--server", a.url).exit)
            assertTrue(a.requests.isEmpty())
        }

    @Test
    fun stdinIsReadWhenAskedForAndNeverEmpty() =
        withAccount {
            val servers = "${a.url},${b.url}"
            val r = piped("piped", "blossom", "upload", "-", "--mime-type", "text/plain", "--server", servers)
            assertEquals(0, r.exit, r.stderr)
            assertEquals(hashOf("piped"), r.objects().single()["sha256"].asText())
            assertEquals("text/plain", a.uploads().single().headers["content-type"])
            assertEquals(2, piped("", "blossom", "upload", "-", "--server", servers).exit)
            assertEquals(2, piped("piped", "blossom", "upload", "--server", servers).exit)
            assertEquals(1, a.uploads().size)
        }

    // ── mirror ───────────────────────────────────────────────────────────

    @Test
    fun aListFeedsMirrorAsItIs() =
        withAccount {
            val hashes = listOf("one", "two", "three").map(::put)
            val listed = json("blossom", "list", "--server", a.url).stdout
            val r = piped(listed, "blossom", "mirror", "--server", b.url)
            assertEquals(0, r.exit, r.stderr)
            assertEquals(hashes, r.objects().map { it["sha256"].asText() })
            assertEquals(hashes.toSet(), b.blobs.keys)
            assertEquals(
                1,
                b
                    .uploads()
                    .mapNotNull { it.auth?.id }
                    .toSet()
                    .size,
                "one signature for the lot",
            )
        }

    @Test
    fun mirrorReadsLinesAndDescriptorsAndSkipsWhatIsNeither() =
        withAccount {
            val one = put("one")
            val two = put("two")
            val lines = "${a.url}/$one.txt\nnot a url\n{\"url\":\"${a.url}/$two\",\n \"sha256\":\"$two\"}\n{\"url\":\"${a.url}/$two\",\"sha256\":\"$one\"}\n"
            val r = piped(lines, "blossom", "mirror", "-", "--server", b.url)
            assertEquals(1, r.exit)
            assertEquals(listOf(one, two), r.objects().map { it["sha256"].asText() })
            assertEquals(listOf(1, 3), r.errors().map { it["input_index"].asInt() })
        }

    @Test
    fun mirrorFromListsAndCopiesInOneGo() =
        withAccount {
            put("one")
            put("two")
            val r = json("blossom", "mirror", "--from", a.url, "--server", b.url)
            assertEquals(0, r.exit, r.stderr)
            assertEquals(a.blobs.keys, b.blobs.keys)
            assertEquals(2, r.objects().size)
        }

    // ── What goes wrong, and whose fault it is ───────────────────────────

    @Test
    fun aRefusedListIsTheServersAnswer() =
        withAccount {
            a.refuse = { StubBlossom.Refusal(401, "login first") }
            val e = json("blossom", "list", "--server", a.url).also { assertEquals(1, it.exit) }.errors().last()
            assertEquals("http_error", e["error"].asText())
            assertEquals(401, e["status"].asInt())
            assertEquals("login first", e["reason"].asText())
        }

    @Test
    fun aFileThatCantBeWrittenIsNotAnUnreachableServer() {
        val hash = put("one")
        // Nothing can be created in /proc, by root neither; nothing can be written to /dev/full.
        for (out in listOf("/proc/amy", "/dev/full").filter { File(it).parentFile.isDirectory && (it != "/dev/full" || File(it).exists()) }) {
            val e = json("blossom", "download", "${a.url}/$hash", "--out", out).also { assertEquals(1, it.exit) }.errors().last()
            assertEquals("write_failed", e["error"].asText())
            assertEquals(out, e["path"].asText())
            assertEquals(false, e.has("unreachable"))
        }
    }

    @Test
    fun checkAsksForSeveralAtOnceAndAnswersInOrder() {
        val now = AtomicInteger()
        val most = AtomicInteger()
        a.refuse = {
            most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            Thread.sleep(50)
            null.also { now.decrementAndGet() }
        }
        val hashes = (1..16).map { put("blob $it") }
        val r = json("blossom", "check", "--server", a.url, *hashes.toTypedArray())
        assertEquals(0, r.exit, r.stderr)
        assertEquals(hashes, r.objects().single()["results"].map { it["sha256"].asText() })
        assertTrue(most.get() in 2..8, "${most.get()} at once")
    }

    @Test
    fun aFileChangedAfterItWasHashedAheadGoesUpAsItIsNow() =
        withAccount {
            val second = file("two", "two")
            a.refuse = { r -> null.also { if (r.method == "PUT" && r.body.decodeToString() == "one") File(second).writeText("changed") } }
            val r = json("blossom", "upload", file("one", "one"), second, "--server", "${a.url},${b.url}")
            assertEquals(0, r.exit, r.stderr)
            assertEquals(listOf(hashOf("one"), hashOf("changed")), r.objects().map { it["sha256"].asText() })
            assertEquals("changed", a.blobs.getValue(hashOf("changed")).decodeToString())
        }

    @Test
    fun httpAuthSignsTheHashOfTheBody() =
        withAccount {
            for (r in listOf(json("http-auth", "https://api.example/x", "--payload", file("body", "hi")), piped("hi", "http-auth", "https://api.example/x", "--payload", "-"))) {
                assertEquals(0, r.exit, r.stderr)
                val result = r.objects().single()
                assertEquals(hashOf("hi"), result["payload_sha256"].asText())
                val event = Event.fromJson(Base64.getDecoder().decode(result["authorization"].asText().removePrefix("Nostr ")).decodeToString())
                assertEquals(listOf(hashOf("hi")), event.tags.filter { it[0] == "payload" }.map { it[1] })
            }
        }
}
