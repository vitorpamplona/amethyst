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

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip5aStaticWebsites.RootSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServersEvent
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `nsite publish`, `fetch` and `download` over a relay and Blossom servers on loopback. */
class NsiteCommandsTest {
    private val engine = RelayEngine(url = "ws://127.0.0.1:7785/".normalizeRelayUrl())
    private val relay = KtorRelay(engine, host = "127.0.0.1", port = 0).start()
    private val a = StubBlossom()
    private val b = StubBlossom()
    private val dir: File = Files.createTempDirectory("amy-nsite").toFile()
    private val site = File(dir, "site")

    @AfterTest
    fun cleanup() {
        a.close()
        b.close()
        relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine.close()
        dir.deleteRecursively()
    }

    private fun write(
        path: String,
        text: String,
    ) = File(site, path).apply {
        check(parentFile.isDirectory || parentFile.mkdirs())
        writeText(text)
    }

    private fun nsite(vararg argv: String) = amy("--json", "--secret-backend", "plaintext", "nsite", *argv, "--relay", relay.url.normalizeRelayUrl().url)

    private fun CliResult.json() = JsonNode.parse(stdoutLines.single())

    private fun CliResult.error() = JsonNode.parse(stderr.lines().last { it.startsWith("{") })

    private fun withAccount(body: () -> Unit) =
        withSharedAmyHome {
            assertEquals(0, amy("--secret-backend", "plaintext", "--account", "alice", "init").exit)
            body()
        }

    private fun stored(): List<Event> = runBlocking { engine.store.query<Event>(Filter(kinds = listOf(15128, 35128))) }

    @Test
    fun aPublishedSiteReachesEveryServerAndComesBack() =
        withAccount {
            write("index.html", "home")
            write("js/app.js", "app")
            val r = nsite("publish", site.path, "--d", "blog", "--server", "${a.url},${b.url}", "--tag", "client=amy", "--tag", "t=blog")
            assertEquals(0, r.exit, r.stderr)
            val result = r.json()
            assertEquals(listOf(a.url, b.url), result["servers"].map { it.asText() })
            assertEquals(a.blobs.keys, b.blobs.keys)
            val event = stored().single()
            assertEquals(event.id, result["event"]["id"].asText())
            assertTrue(event.tags.any { it.toList() == listOf("client", "amy") })
            assertEquals(listOf(a.url, b.url), event.tags.filter { it[0] == "server" }.map { it[1] })

            // Every way of naming it.
            val npub = result["npub"].asText()
            for (name in listOf(listOf(npub, "--d", "blog"), listOf(result["naddr"].asText()), listOf(NEvent.create(event.id, null, null, emptyList())))) {
                val fetched = nsite("fetch", *name.toTypedArray(), "--path", "/js/app.js")
                assertEquals(0, fetched.exit, "$name: ${fetched.stderr}")
                assertEquals("app", fetched.json()["content"].asText())
                assertEquals("blog", fetched.json()["d"].asText())
            }
            assertEquals(2, nsite("fetch", result["naddr"].asText(), "--d", "other").exit)

            val copy = File(dir, "copy")
            val downloaded = nsite("download", result["naddr"].asText(), copy.path)
            assertEquals(0, downloaded.exit, downloaded.stderr)
            assertEquals(2, downloaded.json()["count"].asInt())
            assertEquals("app", File(copy, "js/app.js").readText())
            assertEquals("exists", nsite("download", npub, copy.path, "--d", "blog").error()["error"].asText())
        }

    @Test
    fun hiddenFilesStopAPublishBeforeAnythingLeaves() =
        withAccount {
            write("index.html", "home")
            write(".env", "SECRET=1")
            val refused = nsite("publish", site.path, "--root", "--server", a.url)
            assertEquals(1, refused.exit)
            assertEquals("hidden_files", refused.error()["error"].asText())
            assertEquals("/.env", refused.error()["hidden_files"].single().asText())
            assertFalse(refused.stderr.contains("SECRET"))
            assertTrue(a.requests.isEmpty())
            assertTrue(stored().isEmpty())

            assertEquals(0, nsite("publish", site.path, "--root", "--server", a.url, "--include-hidden").exit)
            assertEquals(2, a.blobs.size)
        }

    @Test
    fun aDryRunSendsNothingAndNeedsNoAccount() {
        write("index.html", "home")
        val r = nsite("publish", site.path, "--server", a.url, "--dry-run")
        assertEquals(0, r.exit, r.stderr)
        assertEquals(15128, r.json()["kind"].asInt())
        assertEquals("/index.html", r.json()["files"].single()["path"].asText())
        assertContains(r.stderr, "--root")
        assertTrue(a.requests.isEmpty())
        assertTrue(stored().isEmpty())
    }

    @Test
    fun theTagsTheManifestOwnsCantBeSet() {
        write("index.html", "home")
        for (tag in listOf("d=x", "path=/x;y", "x=1", "server=https://evil.example")) {
            assertEquals(2, nsite("publish", site.path, "--root", "--server", a.url, "--tag", tag).exit, tag)
        }
        assertEquals(2, nsite("publish", site.path, "--root", "--d", "x", "--server", a.url).exit)
    }

    /** A manifest someone else signed, straight into the relay. */
    private fun manifest(
        vararg paths: Pair<String, String>,
        servers: List<String> = emptyList(),
        listed: List<String> = emptyList(),
    ): String {
        val signer = NostrSignerSync(KeyPair())
        runBlocking {
            engine.store.insert(signer.sign(RootSiteEvent.build(paths.map { PathTag(it.first, it.second) }, servers)))
            if (listed.isNotEmpty()) engine.store.insert(signer.sign(BlossomServersEvent.build(listed)))
        }
        return NPub.create(signer.pubKey)
    }

    @Test
    fun aManifestWithoutServersUsesItsAuthorsList() {
        val hash = b.put("home".encodeToByteArray())
        val npub = manifest("/index.html" to hash, listed = listOf(b.url))
        val r = nsite("fetch", "https://$npub.nsite.lol/")
        assertEquals(0, r.exit, r.stderr)
        assertEquals(b.url, r.json()["server"].asText())
        assertEquals("no_servers", nsite("fetch", manifest("/index.html" to hash)).error()["error"].asText())
    }

    @Test
    fun aHostileManifestWritesNothing() {
        val hash = a.put("x".encodeToByteArray())
        for (path in listOf("/../../evil", "/a/../../evil", "/x\\..\\evil", "//evil")) {
            val target = File(dir, "out")
            val r = nsite("download", manifest("/index.html" to hash, path to hash, servers = listOf(a.url)), target.path)
            assertEquals(1, r.exit, path)
            assertEquals("invalid_manifest", r.error()["error"].asText())
            assertFalse(target.exists())
        }
        assertTrue(a.requests.isEmpty(), "no blob is asked for once a path is refused")
        val forged = "ab".repeat(32).also { a.blobs[it] = "forged".encodeToByteArray() }
        assertEquals("unresolvable", nsite("download", manifest("/index.html" to forged, servers = listOf(a.url)), File(dir, "out").path).error()["error"].asText())
        assertEquals(emptyList(), dir.list()!!.toList())
    }

    @Test
    fun aBase36LabelSaysWhatToGiveInstead() {
        val r = nsite("fetch", "https://" + "0" + "a".repeat(49) + "blog.nsite.lol")
        assertEquals(2, r.exit)
        assertContains(r.stderr, "naddr")
    }
}
