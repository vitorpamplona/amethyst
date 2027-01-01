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
package com.vitorpamplona.geode

import com.vitorpamplona.geode.personal.withPath
import com.vitorpamplona.geode.server.ClientAddresses
import com.vitorpamplona.geode.server.FanoutThreads
import com.vitorpamplona.geode.server.HttpCommandSettings
import com.vitorpamplona.geode.server.Nip11HttpRoute
import com.vitorpamplona.geode.server.Nip86HttpRoute
import com.vitorpamplona.geode.server.NipFEHttpRoute
import com.vitorpamplona.geode.server.OnionLocation
import com.vitorpamplona.geode.server.RelayHttpExtension
import com.vitorpamplona.geode.server.WebSocketSessionPump
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.NoticeMessage
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.toHttp
import com.vitorpamplona.quartz.nip01Core.relay.server.RelaySession
import com.vitorpamplona.quartz.nip86RelayManagement.server.Nip86HttpHandler
import com.vitorpamplona.quartz.nipFERelayOverHttp.HttpRelayHandler
import io.ktor.server.application.install
import io.ktor.server.application.serverConfig
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.options
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Hosts a [RelayEngine] over a real `ws://` endpoint backed by Ktor + CIO.
 *
 * Use this when something other than the in-process
 * [com.vitorpamplona.quartz.nip01Core.relay.server.inprocess.InProcessWebSocket]
 * needs to talk to the relay — Android instrumented tests, the `cli`
 * tooling, external clients, or a standalone "run a Nostr relay"
 * process.
 *
 * For unit-test wiring inside a single JVM, prefer [InProcessRelays] + the
 * in-process socket — same protocol, no socket overhead.
 *
 * Lifecycle:
 * ```
 * val server = KtorRelay(RelayEngine(url = ...)).start()
 * println("listening on ${server.url}")
 * // ... do stuff ...
 * server.stop()
 * ```
 */
class KtorRelay(
    val relay: RelayEngine,
    val host: String = "127.0.0.1",
    /** Pass 0 to let the OS pick a free port. Read [url] after [start] to learn it. */
    val port: Int = 0,
    val path: String = "/",
    /**
     * Ktor CIO acceptor-thread count. `null` keeps Ktor's default.
     * Lift on machines with many cores when targeting 10k+
     * concurrent connections — see `[network]` config docs.
     */
    val connectionGroupSize: Int? = null,
    /** Ktor CIO worker-thread count. `null` keeps Ktor's default. */
    val workerGroupSize: Int? = null,
    /** Ktor CIO call-handling thread count. `null` keeps Ktor's default. */
    val callGroupSize: Int? = null,
    /**
     * NIP-FE: relay commands POSTed to the relay's URL, beside NIP-86. On by default; null turns them
     * off, every POST going to NIP-86 again (and the operator should then drop `FE` from NIP-11).
     */
    val httpCommands: HttpCommandSettings? = HttpCommandSettings(),
    /**
     * Who a websocket or NIP-FE request counts against for per-client limits (rate limits,
     * NIP-FE admission): the peer, or the client a trusted reverse proxy reports. Kept even
     * when [httpCommands] is off, since websockets need it too.
     */
    val clientAddresses: ClientAddresses =
        ClientAddresses(
            httpCommands?.trustedProxies ?: emptySet(),
            httpCommands?.clientAddressHeader ?: HttpCommandSettings().clientAddressHeader,
        ),
    /**
     * Largest WebSocket frame the relay accepts; a bigger one closes the socket with 1009. Ktor
     * allocates a frame's buffer as soon as its header names the length, so without a cap a single
     * header claiming 2 GB costs that much memory before any payload arrives.
     */
    val maxFrameSize: Long = DEFAULT_MAX_FRAME_SIZE,
    /** How long a client may take nothing it is sent before it is disconnected; see [WebSocketSessionPump]. */
    val slowClientDeadline: Duration = WebSocketSessionPump.SLOW_CLIENT_DEADLINE_MS.milliseconds,
    /** More routes on the relay's port, beside its own (a dev GRASP git host: [com.vitorpamplona.geode.grasp.GraspGitHost]). */
    val extensions: List<RelayHttpExtension> = emptyList(),
    /**
     * More relays on the same port, each at its own path with its own engine, store and policies
     * (a personal server's `/dm` and `/private` beside its `/`). Each answers NIP-11, NIP-86,
     * NIP-FE and websockets at its path exactly as [relay] does at [path].
     */
    val mounts: List<RelayMount> = emptyList(),
    /**
     * Other URLs this relay answers at ([ServedAddresses]). A NIP-86 or NIP-FE token may be signed
     * for any of them, or for the engine's own.
     */
    val alternateUrls: List<NormalizedRelayUrl> = emptyList(),
    /** NIP-11 keys added to the served document that its model has no field for (GRASP-01's `repo_acceptance_criteria`). */
    val nip11Extras: Map<String, JsonElement> = emptyMap(),
) {
    /** A relay served at [path] on this port; see [mounts]. */
    class RelayMount(
        val path: String,
        val relay: RelayEngine,
    )

    init {
        val paths = listOf(path) + mounts.map { it.path }
        require(paths.toSet().size == paths.size) { "two relays share a path: $paths" }
    }

    companion object {
        /** Room for a large contact list or long-form article; far below what could exhaust the heap. */
        const val DEFAULT_MAX_FRAME_SIZE: Long = 1024 * 1024
    }

    /**
     * The HTTP and websocket routes of one engine at one path.
     *
     * NIP-86: the engine's [RelayEngine.nip86Server] behind the NIP-98 HTTP flow
     * ([Nip86HttpHandler]). NIP-86 has admin requests target the same URI as the websocket, read as
     * http(s), so the NIP-98 binding URLs are the engine's `url`, its aliases (the owner's domain)
     * and [alternateUrls] at its path, each in both spellings ([ServedAddresses.httpSpellings]).
     * They come from the operator's configuration and the owner's domain, never from the request.
     * Always wired: with an empty admin allow-list every call fails the check with 403.
     *
     * NIP-FE: each request runs on its own session of the same engine, so the websocket's policies
     * and limits apply. A NIP-98 token must name the engine's url read as http(s), one of its
     * aliases (the owner's domain), or a configured alternate URL (a .onion) at the engine's path.
     */
    private inner class MountRoutes(
        val path: String,
        val relay: RelayEngine,
    ) {
        private val root = path == this@KtorRelay.path

        /** The server's other addresses name its root (a .onion, an IP): a mount's are at its path. */
        private val alternates = if (root) alternateUrls else alternateUrls.map { it.withPath(path) }

        /** Read on each request: the owner's domain can change while it runs. */
        private fun addresses() = listOf(relay.url) + relay.aliases() + alternates

        val nip86Route =
            Nip86HttpRoute(
                handler = Nip86HttpHandler(server = relay.nip86Server, publicUrls = { ServedAddresses.httpSpellings(addresses()) }),
                offered = relay.nip86Offered,
            )

        val nip11Route = Nip11HttpRoute(liveJson = ::nip11Json)

        /** The engine's NIP-11 doc, plus [nip11Extras] on the relay at [KtorRelay.path]. */
        private fun nip11Json(): String {
            val document = relay.info.json
            if (!root || nip11Extras.isEmpty()) return document
            return JsonObject(Json.parseToJsonElement(document).jsonObject + nip11Extras).toString()
        }

        val nipFERoute =
            httpCommands?.let { settings ->
                val configured = if (root) settings.alternateUrls else settings.alternateUrls.map { it.withPath(path) }
                NipFEHttpRoute(
                    handler = HttpRelayHandler(relay.server, origins = { (addresses() + configured).map { it.toHttp() } }, deadline = settings.deadline),
                    settings = settings,
                    clients = clientAddresses,
                )
            }
    }

    private val allRoutes = listOf(MountRoutes(path, relay)) + mounts.map { MountRoutes(it.path, it.relay) }

    /** Where [OnionLocation] sends browsers: the first .onion among the configured addresses, if any. */
    private val onionRoot = OnionLocation.rootOf(alternateUrls + httpCommands?.alternateUrls.orEmpty())

    private var engine: CIOApplicationEngine? = null
    private var resolvedPort: Int = -1
    private var fanoutThreads: FanoutThreads? = null

    /**
     * Set when [stop] begins. Once true, the WebSocket handler refuses
     * new upgrades — Ktor's `engine.stop` will eventually do this too,
     * but Ktor's grace window means new connections can land between
     * `notifyShutdown` and the actual port-close, missing the NOTICE
     * we just sent to existing clients.
     */
    @Volatile
    private var shuttingDown: Boolean = false

    /**
     * Active client sessions, registered when their WebSocket handler
     * runs and removed on disconnect. Exposed (read-only) so [stop] can
     * NOTICE every connected client during graceful drain, and so tests
     * can assert lifecycle bookkeeping.
     */
    private val activeSessions: MutableSet<RelaySession> = ConcurrentHashMap.newKeySet()

    /** Number of WebSocket sessions currently connected to the server. */
    val activeSessionCount: Int get() = activeSessions.size

    /** `ws://host:port/path` — only valid after [start]. */
    val url: String
        get() {
            check(resolvedPort != -1) { "Server not started" }
            return "ws://${ServedAddresses.urlHost(host)}:$resolvedPort$path"
        }

    /**
     * Binds the Ktor engine. Returns once the engine reports ready, so
     * [url] is safe to read on the very next line.
     */
    fun start(): KtorRelay {
        // Snapshot the constructor-supplied overrides into locals so
        // the `configure` lambda below can assign to its receiver
        // without the names colliding with outer properties.
        val connGrp = connectionGroupSize
        val workGrp = workerGroupSize
        val callGrp = callGroupSize
        val bindHost = ServedAddresses.bareHost(host)
        val bindPort = port
        val threads = FanoutThreads()
        fanoutThreads = threads
        val server =
            embeddedServer(
                factory = CIO,
                rootConfig =
                    serverConfig {
                        module {
                            onionRoot?.let { install(OnionLocation.plugin(it)) }
                            install(WebSockets) {
                                maxFrameSize = this@KtorRelay.maxFrameSize
                                channels {
                                    incoming = bounded(WebSocketSessionPump.MAX_KTOR_FRAMES)
                                    outgoing = bounded(WebSocketSessionPump.MAX_KTOR_FRAMES)
                                }
                            }
                            routing {
                                allRoutes.forEach { mount -> mount.install(this, threads) }
                                extensions.forEach { it.install(this) }
                            }
                        }
                    },
                configure = {
                    connector {
                        host = bindHost
                        port = bindPort
                    }
                    // Keep Ktor defaults unless the operator overrode
                    // them — Ktor's per-CPU sizing is sensible for
                    // most deployments, and over-threading hurts L1/L2
                    // locality at low connection counts.
                    connGrp?.let { connectionGroupSize = it }
                    workGrp?.let { workerGroupSize = it }
                    callGrp?.let { callGroupSize = it }
                },
            )
        server.start(wait = false)
        engine = server.engine
        // Ktor 3.x made resolvedConnectors() suspend. We block here so
        // start() returns synchronously with [url] readable on the next line.
        resolvedPort =
            runBlocking {
                server.engine
                    .resolvedConnectors()
                    .first()
                    .port
            }
        return this
    }

    /**
     * Graceful shutdown. Safe to call multiple times.
     *
     * 1. Sends a NOTICE("closing: …") to every currently-connected
     *    client so well-behaved clients know to reconnect later.
     * 2. Stops the Ktor engine: rejects new connections immediately,
     *    then waits up to [gracePeriodMillis] for active WebSocket
     *    handlers to finish whatever they're processing (so an in-flight
     *    `EVENT` lands its `OK` reply before the socket dies). After
     *    the grace window, in-progress handlers are cancelled and the
     *    engine waits up to [timeoutMillis] - [gracePeriodMillis] for
     *    that cancellation to complete.
     *
     * Defaults to 5 s grace / 10 s total — generous enough that a
     * SQLite write + reply round-trip can land for typical event
     * sizes. Override either with a tighter budget if your operator
     * knows their workload.
     */
    fun stop(
        gracePeriodMillis: Long = 5_000,
        timeoutMillis: Long = 10_000,
    ) {
        val e = engine ?: return
        // Order: (1) refuse new connections so they don't slip in and
        // miss the NOTICE; (2) NOTICE every existing session so
        // well-behaved clients reconnect later; (3) hand off to Ktor
        // for the grace + timeout dance.
        shuttingDown = true
        notifyShutdown()
        e.stop(gracePeriodMillis, timeoutMillis)
        fanoutThreads?.close()
        fanoutThreads = null
        engine = null
        resolvedPort = -1
    }

    /**
     * Best-effort NOTICE to every active client. Failures are
     * swallowed — a flaky socket on its way out is exactly the case
     * where a NOTICE will fail anyway, and the client's read of the
     * close frame is the authoritative shutdown signal.
     */
    private fun notifyShutdown() {
        val notice = NoticeMessage("closing: relay is shutting down — please reconnect later")
        activeSessions.forEach { session ->
            val _ = runCatching { session.send(notice) }
        }
    }

    /**
     * NIP-11 on GET, NIP-86 or NIP-FE on POST (told apart by Content-Type: NIP-86 is
     * application/nostr+json+rpc with a NIP-98 Authorization header, anything else is one NIP-FE
     * frame), and the websocket. GET is mounted before the websocket so a plain HTTP GET gets the
     * info doc and only an upgrade becomes a socket.
     */
    private fun MountRoutes.install(
        routing: Routing,
        threads: FanoutThreads,
    ) {
        val mount = this
        routing.get(path) { mount.nip11Route.handle(call) }
        routing.post(path) {
            val commands = mount.nipFERoute
            if (commands != null && commands.isCommand(call)) commands.handle(call) else mount.nip86Route.handle(call)
        }
        nipFERoute?.let { route -> routing.options(path) { route.preflight(call) } }
        routing.webSocket(path) {
            if (shuttingDown) {
                // Just return — Ktor closes the WS for us.
                return@webSocket
            }
            WebSocketSessionPump(this, threads.next(), slowClientDeadline.inWholeMilliseconds).pump(
                server = mount.relay.server,
                registerSession = activeSessions::add,
                unregisterSession = activeSessions::remove,
                clientAddress = clientAddresses.of(call),
            )
        }
    }
}
