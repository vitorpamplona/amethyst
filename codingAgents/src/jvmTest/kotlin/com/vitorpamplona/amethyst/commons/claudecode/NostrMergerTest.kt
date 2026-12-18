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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.geode.grasp.GraspGitHost
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip34Git.git.OkHttpGitTransport
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** An agent's merge of a Nostr pull request, against a real GRASP server (geode's) and real git. */
class NostrMergerTest {
    private val tmp = Files.createTempDirectory("nostr-merger").toFile()
    private val gitRoot = File(tmp, "grasp").apply { mkdirs() }
    private val engine = RelayEngine(url = "ws://127.0.0.1:7771/".normalizeRelayUrl())
    private var base = ""
    private val server: KtorRelay = KtorRelay(engine, extensions = listOf(GraspGitHost(gitRoot, engine.store, publicBase = { base }))).start()
    private val relay = server.url.normalizeRelayUrl()

    private val http = OkHttpClient()
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val client = NostrClient(BasicOkHttpWebSocket.Builder { _ -> http }, scope)

    private val maintainer = NostrSignerInternal(KeyPair())
    private val contributor = NostrSignerInternal(KeyPair())

    /** Its own in each test: the cache is the process's. */
    private val identifier = "app-${UUID.randomUUID()}"
    private val npub = NPub.create(maintainer.pubKey)
    private val bare = File(gitRoot, "$npub/$identifier.git")
    private val work = File(tmp, "work")
    private lateinit var cloneUrl: String
    private lateinit var mainTip: String
    private lateinit var proposal: Event

    private var signedIn = maintainer
    private val accounts = HashMap<String, NostrMerger.Session>()
    private val cards = mutableListOf<ApprovalCard>()
    private var whileAsking: suspend () -> Boolean = { true }

    private val tool =
        MergeToolServer(
            mergers = { listOf(GitHubMerger(gh = { null }), NostrMerger { sessionOf(signedIn) }) },
            confirm = { _, _, card ->
                cards.add(card)
                whileAsking()
            },
        )

    private fun sessionOf(signer: NostrSignerInternal) =
        accounts.getOrPut(signer.pubKey) {
            NostrMerger.Session(
                Account(
                    settings = AccountSettings(signer.keyPair),
                    signer = signer,
                    geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.Loading) },
                    nwcFilterAssembler = { NWCPaymentFilterAssembler(client) },
                    cashuMintDirectoryFilterAssembler = { CashuMintDirectoryFilterAssembler(client) },
                    cashuMintTransport = OkHttpMintTransport { http },
                    otsResolverBuilder = { EmptyOtsResolverBuilder.build() },
                    cache = LocalCache,
                    client = client,
                    scope = scope,
                    appVersion = "test",
                    encryptionKeyCache = EncryptionKeyCache(),
                    saveSettings = {},
                    marmotNotifier = { MarmotGroupNotifier.None },
                    nip46Consent = Nip46ConsentPrompter.Unanswered,
                    geohashIdentityStore = InMemoryGeohashIdentityStore(),
                ),
                OkHttpGitTransport { http },
            )
        }

    private fun git(
        dir: File,
        vararg args: String,
    ): String {
        val result = GitWorkspace.run(dir, listOf("git", "-c", "user.email=t@t", "-c", "user.name=T", "-c", "commit.gpgsign=false") + args)
        assertEquals(0, result.code, result.output)
        return result.output.trim()
    }

    private fun commit(
        file: String,
        text: String,
    ): String {
        File(work, file).writeText(text)
        git(work, "add", ".")
        git(work, "commit", "--quiet", "-m", "change $file")
        return git(work, "rev-parse", "HEAD")
    }

    private suspend fun publish(
        signer: NostrSignerInternal,
        kind: Int,
        content: String,
        vararg tags: Array<String>,
        at: Long = TimeUtils.now() - 100,
    ): Event {
        val event = signer.sign<Event>(EventTemplate(at, kind, arrayOf(*tags), content))
        assertTrue(client.publishAndConfirm(event, setOf(relay)), "the relay refused kind $kind")
        return event
    }

    /** A repository announced on the GRASP server, its state signed, and a contributor's pull request to it. */
    private suspend fun openProposal() {
        base = server.url.replace("ws://", "http://").trimEnd('/')
        cloneUrl = "$base/$npub/$identifier.git"
        work.mkdirs()
        git(work, "init", "--quiet", "-b", "main")
        mainTip = commit("a.txt", "a\n")
        git(work, "checkout", "--quiet", "-b", "fix")
        val tip = commit("b.txt", "b\n")

        bare.mkdirs()
        git(bare, "init", "--quiet", "--bare", "-b", "main")
        listOf("http.receivepack", "uploadpack.allowFilter", "uploadpack.allowAnySHA1InWant").forEach { git(bare, "config", it, "true") }
        git(bare, "fetch", "--quiet", work.absolutePath, "main:main")

        publish(maintainer, 30617, "", arrayOf("d", identifier), arrayOf("name", "App"), arrayOf("clone", cloneUrl), arrayOf("relays", relay.url))
        publish(maintainer, 30618, "", arrayOf("d", identifier), arrayOf("refs/heads/main", mainTip), arrayOf("HEAD", "ref: refs/heads/main"))
        proposal =
            publish(
                contributor,
                1618,
                "Adds b",
                arrayOf("a", "30617:${maintainer.pubKey}:$identifier", relay.url),
                arrayOf("p", maintainer.pubKey),
                arrayOf("subject", "Add b"),
                arrayOf("c", tip),
                arrayOf("clone", cloneUrl),
            )
        git(bare, "fetch", "--quiet", work.absolutePath, "fix:refs/nostr/${proposal.id}")
    }

    private suspend fun merge(method: String? = null) =
        tool.call(
            MergeToolServer.MERGE,
            JsonObject(
                buildMap {
                    put("pull_request", JsonPrimitive("nostr:" + NEvent.create(proposal.id, proposal.pubKey, proposal.kind, relay)))
                    method?.let { put("method", JsonPrimitive(it)) }
                },
            ),
        )

    private fun serverMain() = git(bare, "rev-parse", "main")

    @AfterTest
    fun tearDown() {
        client.close()
        scope.cancel()
        server.stop()
        engine.close()
        tmp.deleteRecursively()
    }

    @Test
    fun theUsersYesMovesTheBranchAndMarksItMerged() =
        runBlocking {
            openProposal()
            val done = merge()
            assertFalse(done.isError, done.text)

            // A merge commit of the two, on the server, under a state the maintainer signed.
            assertEquals(listOf(mainTip, git(work, "rev-parse", "fix")), git(bare, "show", "-s", "--format=%P", "main").split(' '))
            assertEquals("b", git(bare, "show", "main:b.txt"))
            val state = engine.store.query<GitRepositoryStateEvent>(Filter(kinds = listOf(GitRepositoryStateEvent.KIND))).maxBy { it.createdAt }
            assertEquals(serverMain(), state.branches().single().commit)
            assertEquals(maintainer.pubKey, state.pubKey)
            withTimeout(10_000) {
                while (engine.store.query<GitStatusAppliedEvent>(Filter(kinds = listOf(GitStatusAppliedEvent.KIND), tags = mapOf("e" to listOf(proposal.id)))).isEmpty()) delay(50)
            }

            val lines = cards.single().lines
            assertTrue(phrase(CardKey.MERGE_INTO, verbatim("Add b"), verbatim("main"), verbatim(identifier)) in lines, "$lines")

            // Merged already: the second time the user is not even asked.
            val again = merge()
            assertTrue(again.isError)
            assertEquals(1, cards.size)
        }

    @Test
    fun withoutTheUsersYesNothingIsSigned() =
        runBlocking {
            openProposal()
            whileAsking = { false }
            assertTrue(merge().isError)
            assertEquals(1, cards.size)
            assertEquals(mainTip, serverMain())
            assertEquals(1, engine.store.query<GitRepositoryStateEvent>(Filter(kinds = listOf(GitRepositoryStateEvent.KIND))).size)
        }

    @Test
    fun aTipThatMovedWhileTheUserDecidedIsNotMerged() =
        runBlocking {
            openProposal()
            whileAsking = {
                val newer = commit("c.txt", "not what the user saw\n")
                val update =
                    publish(
                        contributor,
                        1619,
                        "",
                        arrayOf("E", proposal.id),
                        arrayOf("P", contributor.pubKey),
                        arrayOf("a", "30617:${maintainer.pubKey}:$identifier"),
                        arrayOf("c", newer),
                        arrayOf("clone", cloneUrl),
                        at = TimeUtils.now(),
                    )
                git(bare, "fetch", "--quiet", work.absolutePath, "fix:refs/nostr/${update.id}")
                true
            }
            val refused = merge()
            assertTrue(refused.isError, refused.text)
            assertContains(refused.text, "changed while")
            assertEquals(mainTip, serverMain())
        }

    @Test
    fun aMergeBySomeoneElseMeanwhileIsNotUndone() =
        runBlocking {
            openProposal()
            lateinit var theirs: String
            whileAsking = {
                git(work, "checkout", "--quiet", "main")
                theirs = commit("theirs.txt", "theirs\n")
                git(bare, "fetch", "--quiet", work.absolutePath, "main:main")
                publish(maintainer, 30618, "", arrayOf("d", identifier), arrayOf("refs/heads/main", theirs), arrayOf("HEAD", "ref: refs/heads/main"), at = TimeUtils.now())
                true
            }
            val refused = merge()
            assertTrue(refused.isError, refused.text)
            assertContains(refused.text, "changed while")
            assertEquals(theirs, serverMain())
        }

    @Test
    fun onlyAMaintainerIsAsked() =
        runBlocking {
            openProposal()
            signedIn = contributor
            val refused = merge()
            assertContains(refused.text, "not a maintainer")
            signedIn = maintainer
            assertContains(merge("squash").text, "GitHub's only")
            assertTrue(cards.isEmpty())
            assertEquals(mainTip, serverMain())
        }
}
