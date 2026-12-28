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

import com.vitorpamplona.amethyst.cli.commands.BunkerSocket
import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.EmptyPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.FullAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals

/** `amy bunker` as a process with an account of its own, relays on this machine, and a NIP-46 app to talk to it. */
class BunkerRig : AutoCloseable {
    val home = Files.createTempDirectory("amy-bunker").toFile()
    private val relays = mutableMapOf<String, KtorRelay>()
    private val processes = mutableListOf<AmyProcess>()
    private val apps = mutableListOf<NostrSignerRemote>()
    val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val http = OkHttpClient()
    val client = NostrClient(BasicOkHttpWebSocket.Builder { _ -> http }, scope)

    fun relay(): String = relay { EmptyPolicy }

    fun stopRelay(url: String) = relays.remove(url)!!.stop()

    /** An empty relay where [stopRelay] took one down. */
    fun startRelayAgain(url: String) = assertEquals(url, relay(url.trimEnd('/').substringAfterLast(':').toInt()) { EmptyPolicy })

    /** A relay that requires a login. [loggedIn] collects who did, and [forItsOwnKeyOnly] refuses a REQ for another key's messages. */
    fun relayWithLogin(
        loggedIn: MutableSet<HexKey>,
        forItsOwnKeyOnly: Boolean = true,
    ): String =
        relay { url ->
            object : FullAuthPolicy(url) {
                override suspend fun authorize(event: RelayAuthEvent) {
                    loggedIn += event.pubKey
                }

                override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> {
                    val asked = cmd.filters.flatMap { it.tags?.get("p").orEmpty() }
                    return when {
                        !isAuthenticated() -> super.accept(cmd)
                        forItsOwnKeyOnly && asked.any { it !in authenticatedUsers } -> PolicyResult.Rejected("restricted: these are not your messages")
                        else -> PolicyResult.Accepted(cmd)
                    }
                }
            }
        }

    private fun relay(
        port: Int = 0,
        policy: (NormalizedRelayUrl) -> IRelayPolicy,
    ): String {
        // The port, and so the address a login must name, is known only once it runs.
        lateinit var url: NormalizedRelayUrl
        val relay = KtorRelay(RelayEngine(url = "ws://127.0.0.1:7785/".normalizeRelayUrl(), policyBuilder = { policy(url) }), host = "127.0.0.1", port = port).start()
        url = relay.url.normalizeRelayUrl()
        relays[url.url] = relay
        return url.url
    }

    /** Starts `amy --json --account [account] [argv]`; with no account, [argv] or [env] says who signs. */
    fun start(
        vararg argv: String,
        account: String? = "alice",
        env: Map<String, String> = emptyMap(),
        keptIn: String = "plaintext",
    ) = AmyProcess(home, "--json", "--secret-backend", keptIn, *(if (account == null) emptyArray() else arrayOf("--account", account)), *argv, env = env).also { processes += it }

    /**
     * Where [account]'s bunker keeps its control socket: beside the account, or in a temp folder when that
     * path is too long to bind, as a deep temp folder on macOS makes it. [AmyProcess] clears `XDG_RUNTIME_DIR`.
     */
    fun socket(account: String = "alice"): Path {
        val root = File(home.absolutePath, ".amy/$account")
        return BunkerSocket.pathFor(DataDir(root, root.resolve("events"), account, SecretStore.from("plaintext", null)), env = { null })
    }

    /** Runs a verb that ends by itself, successfully, and returns its JSON. */
    fun run(
        vararg argv: String,
        account: String? = "alice",
        env: Map<String, String> = emptyMap(),
    ): JsonNode {
        val process = start(*argv, account = account, env = env)
        assertEquals(0, process.exit(), process.log())
        return JsonNode.parse(process.stdout.last())
    }

    /** An app holding [address], under its own fresh key unless [key] gives one. */
    fun app(
        address: String,
        key: KeyPair = KeyPair(),
    ) = NostrSignerRemote.fromBunkerUri(address, NostrSignerInternal(key), client).also {
        it.openSubscription()
        apps += it
    }

    suspend fun sign(
        app: NostrSignerRemote,
        kind: Int = 1,
    ): Event = withTimeout(20_000) { app.sign(TimeUtils.now(), kind, emptyArray(), "hello") }

    override fun close() {
        processes.forEach { it.close() }
        apps.forEach { it.closeSubscription() }
        scope.cancel()
        relays.values.forEach { it.stop() }
        home.deleteRecursively()
    }
}
