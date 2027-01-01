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
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip34Git.git.OkHttpGitTransport
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import java.io.File
import java.net.Proxy
import java.net.UnknownHostException
import java.nio.file.Files
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A Nostr repository on a real GRASP server (geode's) with real git, its maintainer and a contributor, for the agents' tools. */
abstract class GraspRepositoryTest {
    /** Short names here and in [identifier]: with the npub and an event id, a ref's path nears the 260 characters Windows allows. */
    protected val tmp = Files.createTempDirectory("g").toFile()
    private val gitRoot = File(tmp, "g").apply { mkdirs() }
    protected val engine = RelayEngine(url = "ws://127.0.0.1:7771/".normalizeRelayUrl())
    protected var base = ""
    private val server: KtorRelay = KtorRelay(engine, extensions = listOf(GraspGitHost(gitRoot, engine.store, publicBase = { base }))).start()
    protected val relay = server.url.normalizeRelayUrl()

    /**
     * Reaches the server above, whose address needs no lookup, and nothing else: an account with no
     * relay list falls back to public relays, which must never get what a test signs. No proxy
     * either: a JVM-wide one (`https.proxyHost`) is reached by its address, with no lookup, and
     * would reach those relays for the test.
     */
    private val http =
        OkHttpClient
            .Builder()
            .proxy(Proxy.NO_PROXY)
            .dns { throw UnknownHostException("$it: no network in this test") }
            .build()
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val client = DialsAtOnce(NostrClient(BasicOkHttpWebSocket.Builder { _ -> http }, scope))

    /**
     * Every relay a request names is dialed now. The public relays an account falls back to fail
     * their lookup, and the pool then parks them on a backoff; parked, a relay is not dialed again,
     * so it reports nothing and each later fetch sat out its whole idle window (5 s) for them.
     * Dialed again, each fails at once, as on its first dial.
     */
    private class DialsAtOnce(
        private val delegate: INostrClient,
    ) : INostrClient by delegate {
        override fun subscribe(
            subId: String,
            filters: Map<NormalizedRelayUrl, List<Filter>>,
            listener: SubscriptionListener?,
        ) {
            filters.keys.forEach { delegate.resetBackoff(it) }
            delegate.subscribe(subId, filters, listener)
        }

        override fun publish(
            event: Event,
            relayList: Set<NormalizedRelayUrl>,
        ) {
            relayList.forEach { delegate.resetBackoff(it) }
            delegate.publish(event, relayList)
        }

        override fun publishRaw(
            event: Event,
            eventJson: String,
            relayList: Set<NormalizedRelayUrl>,
        ) {
            relayList.forEach { delegate.resetBackoff(it) }
            delegate.publishRaw(event, eventJson, relayList)
        }
    }

    protected val maintainer = NostrSignerInternal(KeyPair())
    protected val contributor = NostrSignerInternal(KeyPair())

    /** Its own in each test: the cache is the process's. */
    protected val identifier = "app-${UUID.randomUUID().toString().take(8)}"
    protected val npub = NPub.create(maintainer.pubKey)
    protected val bare = File(gitRoot, "$npub/$identifier.git")
    protected val work = File(tmp, "work")
    protected lateinit var cloneUrl: String
    protected lateinit var mainTip: String
    protected lateinit var proposal: Event

    protected var signedIn = maintainer
    private val accounts = HashMap<String, NostrMerger.Session>()
    protected val cards = mutableListOf<ApprovalCard>()
    protected var whileAsking: suspend () -> Boolean = { true }

    protected fun sessionOf(signer: NostrSignerInternal) =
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

    protected fun git(
        dir: File,
        vararg args: String,
    ): String {
        val result = GitWorkspace.run(dir, listOf("git", "-c", "user.email=t@t", "-c", "user.name=T", "-c", "commit.gpgsign=false") + args)
        assertEquals(0, result.code, result.output)
        return result.output.trim()
    }

    protected fun commit(
        file: String,
        text: String,
    ): String {
        File(work, file).writeText(text)
        git(work, "add", ".")
        git(work, "commit", "--quiet", "-m", "change $file")
        return git(work, "rev-parse", "HEAD")
    }

    protected suspend fun publish(
        signer: NostrSignerInternal,
        kind: Int,
        content: String,
        vararg tags: Array<String>,
        at: Long = TimeUtils.now() - 100,
    ): Event {
        val event = signer.sign<Event>(EventTemplate(at, kind, arrayOf(*tags), content))
        val results = client.publishAndCollectResults(event, setOf(relay))
        assertTrue(results.values.any { it.accepted }, "the relay refused kind $kind: ${results.values.joinToString { it.message }}")
        return event
    }

    /** A repository announced on the GRASP server, its state signed, and a contributor's pull request to it. */
    protected suspend fun openProposal() {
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

    protected fun serverMain() = git(bare, "rev-parse", "main")

    protected suspend fun states() = engine.store.query<GitRepositoryStateEvent>(Filter(kinds = listOf(GitRepositoryStateEvent.KIND), tags = mapOf("d" to listOf(identifier))))

    protected fun proposalRef() = "nostr:" + NEvent.create(proposal.id, proposal.pubKey, proposal.kind, relay)

    @AfterTest
    fun tearDown() {
        client.close()
        scope.cancel()
        server.stop()
        engine.close()
        tmp.deleteRecursively()
    }
}
