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
package com.vitorpamplona.geode.grasp

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.geode.ServedAddresses
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.minutes

/** The git server with real git behind it. Anyone can push to one, so most of this is what it must refuse. */
class GraspGitHostTest {
    private val tmp = Files.createTempDirectory("grasp").toFile()
    private val root = File(tmp, "repos")
    private val port = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { it.localPort }
    private val addresses = ServedAddresses.of("127.0.0.1", port, "/")
    private val rules = GraspRules(addresses)
    private val engine = RelayEngine(addresses.primary)
    private val seen = CopyOnWriteArrayList<GitAccess>()
    private val host =
        GraspGitHost(
            root = root,
            store = engine.store,
            publicBase = { addresses.httpRoots.first() },
            alternateBases = { addresses.httpRoots },
            rules = rules,
            onAccess = { seen += it },
        )
    private val server = KtorRelay(engine, port = port, extensions = listOf(host)).start()
    private val http = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()
    private val base = "http://127.0.0.1:$port"

    private val maintainer = NostrSignerSync(KeyPair())
    private val stranger = NostrSignerSync(KeyPair())
    private val npub = NPub.create(maintainer.pubKey)
    private val work = File(tmp, "work")

    @AfterTest
    fun stop() {
        server.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine.close()
        tmp.deleteRecursively()
    }

    private fun sign(
        signer: NostrSignerSync,
        kind: Int,
        vararg tags: Array<String>,
        at: Long = TimeUtils.now() - 100,
    ): Event = signer.sign(EventTemplate<Event>(at, kind, arrayOf(*tags), ""))

    private fun store(event: Event) = event.also { runBlocking { engine.store.insert(it) } }

    private fun announcement(
        identifier: String,
        vararg more: Array<String>,
        clone: String = "$base/$npub/$identifier.git",
        relay: String = addresses.primary.url,
    ) = sign(maintainer, 30617, arrayOf("d", identifier), arrayOf("clone", clone), arrayOf("relays", relay), *more)

    private fun git(vararg args: String): Pair<Int, String> {
        val process =
            ProcessBuilder(listOf("git", "-c", "user.email=t@t", "-c", "user.name=T", "-c", "commit.gpgsign=false", "-c", "http.proxy=") + args)
                .directory(work.apply { mkdirs() })
                .redirectErrorStream(true)
                .apply { environment().putAll(mapOf("GIT_TERMINAL_PROMPT" to "0", "GIT_CONFIG_GLOBAL" to "/dev/null", "NO_PROXY" to "*")) }
                .start()
        val output = process.inputStream.readBytes().decodeToString()
        assertTrue(process.waitFor(1, TimeUnit.MINUTES))
        return process.exitValue() to output
    }

    private fun gitOk(vararg args: String): String = git(*args).let { (code, output) -> output.also { assertEquals(0, code, output) } }.trim()

    /** A repository with one commit, whose id this returns. */
    private fun commit(): String {
        gitOk("init", "-q", "-b", "main")
        File(work, "a.txt").writeText("a\n")
        gitOk("add", ".")
        gitOk("commit", "-q", "-m", "a")
        return gitOk("rev-parse", "HEAD")
    }

    private fun request(
        path: String,
        method: String = "GET",
        body: ByteArray? = null,
        authorization: String? = null,
        address: String = base,
    ): Response {
        val builder = Request.Builder().url("$address$path").method(method, body?.toRequestBody())
        authorization?.let { builder.header("Authorization", it) }
        return http.newCall(builder.build()).execute()
    }

    /** What a push that updates one ref starts with. The server must refuse from this alone. */
    private fun push(
        identifier: String,
        ref: String,
        old: String = NOTHING,
        new: String = COMMIT,
    ): Pair<Int, String> {
        val line = "$old $new $ref\u0000 report-status\n"
        val body = "%04x".format(line.length + 4) + line + "0000"
        return request("/$npub/$identifier.git/git-receive-pack", "POST", body.encodeToByteArray()).use { it.code to it.body.string() }
    }

    private fun token(
        signer: NostrSignerSync,
        url: String,
    ) = signer.sign(HTTPAuthorizationEvent.build(url, "GET")).toAuthToken()

    @Test
    fun aBranchMovesOnlyToWhatAMaintainerSigned() {
        val tip = commit()
        store(announcement("app"))
        assertEquals(403 to "refs/heads/main must match the maintainers' signed state (none), not $COMMIT", push("app", "refs/heads/main"))
        store(sign(stranger, 30618, arrayOf("d", "app"), arrayOf("refs/heads/main", COMMIT)))
        assertEquals(403, push("app", "refs/heads/main").first, "a stranger's state counted")

        store(sign(maintainer, 30618, arrayOf("d", "app"), arrayOf("refs/heads/main", tip), arrayOf("HEAD", "ref: refs/heads/main")))
        assertEquals(403, push("app", "refs/heads/main").first, "another commit than the signed one")
        assertEquals(403, push("app", "refs/heads/main", old = tip, new = NOTHING).first, "a signed branch was deleted")
        assertEquals(403, push("app", "refs/heads/other").first)
        assertEquals(403, push("app", "refs/notes/x").first)
        gitOk("push", "-q", "$base/$npub/app.git", "main")
        assertContains(gitOk("ls-remote", "$base/$npub/app.git"), "$tip\trefs/heads/main")
        assertEquals(1, host.repositoryCount())
    }

    @Test
    fun aPullRequestRefIsMadeOnceAndMatchesItsEvent() {
        val tip = commit()
        store(announcement("app"))
        val event = store(sign(stranger, 1618, arrayOf("c", tip), arrayOf("a", "30617:${maintainer.pubKey}:app")))
        val ref = "refs/nostr/${event.id}"
        assertEquals(403 to "$ref must be the commit its event names ($tip), not $COMMIT", push("app", ref))
        assertEquals(403, push("app", "refs/nostr/main").first)
        gitOk("push", "-q", "$base/$npub/app.git", "main:$ref")
        assertEquals(403 to "$ref can only be created", push("app", ref, old = tip))
        assertEquals(403 to "$ref can only be created", push("app", ref, old = tip, new = NOTHING))
    }

    @Test
    fun aPullRequestWhoseEventNeverCameIsDeleted() {
        val tip = commit()
        store(announcement("app"))
        val event = store(sign(stranger, 1618, arrayOf("c", tip)))
        val orphan = "refs/nostr/${"ab".repeat(32)}"
        gitOk("push", "-q", "$base/$npub/app.git", "main:refs/nostr/${event.id}", "main:$orphan")
        runBlocking {
            assertEquals(0, host.sweep(), "it has twenty minutes")
            assertEquals(1, host.sweep(now = System.currentTimeMillis() + 21.minutes.inWholeMilliseconds))
            assertEquals(0, host.sweep(now = System.currentTimeMillis() + 1000, olderThan = ZERO))
        }
        val left = gitOk("ls-remote", "$base/$npub/app.git")
        assertContains(left, event.id)
        assertFalse(orphan in left)
    }

    @Test
    fun anAnnouncementMustListThisServer() {
        val policy = GraspAnnouncementPolicy(rules)

        fun verdict(event: Event) = policy.accept(EventCmd(event))
        assertIs<PolicyResult.Accepted<*>>(verdict(announcement("app")))
        assertIs<PolicyResult.Accepted<*>>(verdict(announcement("app", clone = "http://localhost:$port/$npub/app.git", relay = "ws://localhost:$port")))
        assertIs<PolicyResult.Accepted<*>>(verdict(sign(stranger, 1)))
        val elsewhere = "https://grasp.example/$npub/app.git"
        for (refused in listOf(announcement("app", clone = elsewhere), announcement("app", relay = "wss://relay.example"), announcement("app", clone = "$base.example/$npub/app.git"))) {
            assertTrue(assertIs<PolicyResult.Rejected<*>>(verdict(refused)).reason.startsWith("blocked: "))
        }

        // One that was already in the store never passed the policy.
        store(announcement("app", clone = elsewhere))
        assertEquals(404, request("/$npub/app.git/info/refs?service=git-upload-pack").use { it.code })
        assertEquals(0, host.repositoryCount())
    }

    @Test
    fun aPrivateRepositoryWantsAMaintainer() {
        store(announcement("secret", arrayOf("private", "true")))
        val path = "/$npub/secret.git/info/refs?service=git-upload-pack"
        val url = "$base/$npub/secret.git"
        assertEquals(401, request(path).use { it.code })
        assertEquals(401, request("/$npub/secret.git").use { it.code }, "the page names it")
        assertEquals(401, request(path, authorization = token(stranger, url)).use { it.code })
        assertEquals(401, request(path, authorization = token(maintainer, "$base/$npub/other.git")).use { it.code }, "a token for another repository")
        assertEquals(401, request(path, authorization = token(maintainer, "https://evil.example/$npub/secret.git")).use { it.code }, "a token for another server")
        assertEquals(200, request(path, authorization = token(maintainer, url)).use { it.code })
        val localhost = "http://localhost:$port"
        assertEquals(200, request(path, authorization = token(maintainer, "$localhost/$npub/secret.git"), address = localhost).use { it.code })
        // Never the header, whose token signs a request in.
        assertEquals(setOf("/$npub/secret.git/info/refs", "/$npub/secret.git"), seen.map { it.path }.toSet())
        assertContains(seen.map { it.status }, 401)
    }

    @Test
    fun aBrowserCanReadEveryAnswer() {
        store(announcement("app"))
        store(announcement("secret", arrayOf("private", "true")))
        val answers =
            listOf(
                200 to request("/$npub/app.git"),
                200 to request("/$npub/app.git/info/refs?service=git-upload-pack"),
                404 to request("/$npub/none.git"),
                401 to request("/$npub/secret.git"),
                204 to request("/$npub/app.git/git-upload-pack", "OPTIONS"),
            )
        for ((code, response) in answers) {
            response.use {
                assertEquals(code, it.code)
                assertEquals("*", it.header("Access-Control-Allow-Origin"), "on a $code")
                assertEquals("GET, POST", it.header("Access-Control-Allow-Methods"), "on a $code")
                assertEquals("Content-Type", it.header("Access-Control-Allow-Headers"), "on a $code")
            }
        }
    }

    @Test
    fun theAnnouncementCannotAddMarkupToThePage() {
        store(announcement("app", arrayOf("name", "<script>alert(1)</script>"), arrayOf("description", "\"><img src=x onerror=alert(1)>")))
        request("/$npub/app.git").use {
            val page = it.body.string()
            assertContains(it.header("Content-Type").orEmpty(), "text/html")
            assertContains(page, "&lt;script&gt;alert(1)&lt;/script&gt;")
            assertFalse("<script" in page || "<img" in page, page)
        }
    }

    @Test
    fun anIdentifierReachesTheDiskAsOneDirectory() {
        for ((identifier, inUrl, directory) in listOf(
            Triple("my app", "my%20app", "my app"),
            Triple("a.git/hooks", "a.git%2Fhooks", "a.git%2Fhooks"),
            Triple("caf\u00e9", "caf%C3%A9", "caf\u00e9"),
            Triple("100%", "100%25", "100%25"),
        )) {
            store(announcement(identifier, clone = "$base/$npub/$inUrl.git"))
            val (code, body) = request("/$npub/$inUrl.git/info/refs?service=git-upload-pack").use { it.code to it.body.string() }
            assertEquals(200, code, "$identifier: $body")
            assertTrue(File(root, "$npub/$directory.git/HEAD").isFile, "$identifier is in ${File(root, npub).list().orEmpty().toList()}")
        }
    }

    @Test
    fun noPathLeavesTheRepository() {
        store(announcement("app"))
        File(tmp, "outside.git").mkdirs()
        for (path in listOf("/$npub/%2e%2e%2foutside.git/HEAD", "/$npub/app.git/%252e%252e/%252e%252e/outside.git/HEAD", "/$npub/app.git/..%2f..%2foutside.git/HEAD", "/${maintainer.pubKey}/app.git/HEAD")) {
            assertNotEquals(200, request(path).use { it.code }, path)
        }
        assertEquals(emptyList(), root.walk().filter { "outside" in it.name }.toList())
    }

    /** The decoder takes an npub with anything after it, and the text used to name the directory: this made repositories anywhere. */
    @Test
    fun anOwnerIsAnNpubAndNothingMore() {
        store(announcement("app"))
        for (owner in listOf("$npub%2F..%2F..%2Fescaped", "${npub}zzz", "nostr:$npub", "@$npub", "$npub%20")) {
            assertEquals(404, request("/$owner/app.git/info/refs?service=git-upload-pack").use { it.code }, owner)
        }
        assertFalse(File(tmp, "escaped").exists())
        assertEquals(emptyList(), root.list().orEmpty().toList())
        assertEquals(200, request("/$npub/app.git/info/refs?service=git-upload-pack").use { it.code })
    }

    private companion object {
        const val NOTHING = "0000000000000000000000000000000000000000"
        const val COMMIT = "1111111111111111111111111111111111111111"
    }
}
