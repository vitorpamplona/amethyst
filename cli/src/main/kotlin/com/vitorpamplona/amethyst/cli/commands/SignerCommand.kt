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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.LocalSignerClients
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.SignerRunLock
import com.vitorpamplona.amethyst.cli.printable
import com.vitorpamplona.amethyst.commons.localSigner.LocalSignerHost
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5f
import com.vitorpamplona.quartz.nip5fSocketSigner.UnixSocketListener
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fCaller
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginDecision
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginRequest
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fOperation
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerHost
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerServer
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSocketInUseException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.SocketException
import java.nio.file.Path

/**
 * `amy signer [--socket PATH] [--perms P] [--interactive] [--timeout SECS]`
 *
 * Runs a NIP-5F local signer for the active local-key account: programs on this computer log in
 * over the Unix socket (`~/.local/share/nostr/signer.sock`, or `$NOSTR_SIGNER_SOCKET`) and sign
 * with the account's key. Gated like `amy bunker`: by default every login and op is approved;
 * `--perms` limits the ops, `--interactive` asks on the terminal. Logged-in clients are kept in
 * `local-signer.json`, so they stay logged in across runs.
 *
 * Thin assembly only: the wire, the sessions and the socket are Quartz's
 * (`Nip5fSignerServer`, `UnixSocketListener`); the op mapping is commons' (`LocalSignerHost`).
 */
object SignerCommand {
    val USAGE: String =
        """
        |Local signer (NIP-5F):
        |  signer [--socket PATH]          sign for programs on this computer over a Unix socket
        |    [--perms P] [--interactive]    (default: ~/.local/share/nostr/signer.sock); --perms
        |    [--timeout SECS]               and --interactive as for bunker. Runs until
        |                                    interrupt/timeout.
        |  signer clients                  the programs that logged in and are remembered
        |  signer logout CLIENT            forget one: its id, a prefix of it, or its name
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        // Flags alone run the signer. Any other word must be a verb: a typo must not open a signer.
        rest.firstOrNull()?.takeIf { !it.startsWith("--") }?.let {
            return route(
                "signer",
                rest,
                "signer <clients|logout> (or flags alone, to serve)",
                help = USAGE,
                routes =
                    mapOf(
                        "clients" to { r -> clients(dataDir, r) },
                        "logout" to { r -> logout(dataDir, r) },
                    ),
            )
        }
        val args = Args(rest)
        val timeoutMs = args.timeoutMsOrNull()
        SignerGate.check(args, "signer")?.let { return it }
        val socket = args.flag("socket")?.let { Path.of(it) } ?: defaultSocket()
        if (args.given("trust")) throw BadArgs("--trust goes with `amy bunker`, which keeps a trust level per client: use --perms or --interactive here")
        args.rejectUnknown()
        val gate = SignerGate.fromArgs(args, "signer")
        if (dataDir.loadIdentityFileOrNull()?.bunker != null) {
            return Output.error("bad_account", "this account signs through a remote bunker; run the signer from a local-key account")
        }

        Context.open(dataDir).use { ctx ->
            if (!ctx.identity.hasPrivateKey) {
                return Output.error("read_only", "the signer needs a local private key (this account is read-only)")
            }
            val listener =
                try {
                    UnixSocketListener.bind(socket)
                } catch (e: Nip5fSocketInUseException) {
                    return Output.error("socket_in_use", "another signer is running at $socket")
                } catch (e: SocketException) {
                    // Unix socket paths are capped near 100 bytes (sun_path); a deep $HOME can pass it.
                    if (e.message?.contains("too long") == true) return Output.error("bad_args", "socket path too long: $socket (use --socket)")
                    throw e
                }
            // An interrupt skips `finally`: close here too, so the socket file goes with the process.
            val cleanup = Thread { listener.close() }
            Runtime.getRuntime().addShutdownHook(cleanup)

            val lock = SignerRunLock.serving(dataDir.localSignerLockFile)
            val server = Nip5fSignerServer(listener, CliSignerHost(dataDir, ctx.baseSigner, gate))
            Output.emit(mapOf("socket" to socket.toString(), "pubkey" to ctx.signer.pubKey))
            System.err.println("[signer] signing as ${ctx.signer.pubKey.take(8)}… at $socket")
            gate.logPolicy(SignerGate.permsOf(args))

            try {
                coroutineScope {
                    server.start(this)
                    if (timeoutMs != null) withTimeoutOrNull(timeoutMs) { awaitCancellation() } else awaitCancellation()
                    server.stop()
                }
            } finally {
                server.stop()
                lock.close()
                val _ = runCatching { Runtime.getRuntime().removeShutdownHook(cleanup) }
            }
            return 0
        }
    }

    private suspend fun clients(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).rejectUnknown()
        val known = LocalSignerClients.load(dataDir)
        Output.emit(mapOf("count" to known.size, "clients" to known.map { (id, name) -> mapOf("client_id" to id, "name" to printable(name).ifEmpty { null }) }))
        return 0
    }

    private suspend fun logout(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val client = args.positional(0, "client")
        args.rejectUnknown()
        // An unset variable would name whoever gave no name.
        if (client.isBlank()) throw BadArgs("logout needs a client (see `amy signer clients`)")
        SignerRunLock.editing(dataDir.localSignerLockFile, "amy signer").use {
            val known = LocalSignerClients.load(dataDir)
            val found = known.entries.filter { (id, name) -> id == client || name == client || (client.length >= MIN_ID_PREFIX && id.startsWith(client)) }
            val one = found.singleOrNull() ?: return if (found.isEmpty()) Output.error("not_found", "no logged-in client '$client'; see `amy signer clients`") else Output.error("ambiguous", "'$client' fits ${found.size} clients; give the id")
            val (id, name) = one.toPair()
            known.remove(id)
            LocalSignerClients.save(dataDir, known)
            Output.emit(mapOf("logged_out" to id, "name" to printable(name).ifEmpty { null }))
            return 0
        }
    }

    private const val MIN_ID_PREFIX = 6

    /**
     * NIP-5F's socket under `$HOME` (amy's home, so `HOME=… amy` isolates it too), where clients look for
     * it: `--data-dir` doesn't move it.
     */
    private fun defaultSocket(): Path = Path.of(Nip5f.socketPath(DataDir.homeRoot().parentFile.path, System::getenv))

    /** One account, the operator's: logins are approved by [gate] and remembered in `local-signer.json`. */
    private class CliSignerHost(
        private val dataDir: DataDir,
        private val signer: NostrSigner,
        private val gate: SignerGate,
    ) : Nip5fSignerHost {
        override val name = "amy"

        private val lock = Mutex()
        private val clients = LocalSignerClients.load(dataDir)

        private fun label(client: Nip5fCaller) = printable(client.hello.client).ifEmpty { null } ?: "client ${client.id.take(8)}…"

        override suspend fun isKnownClient(clientId: String) = lock.withLock { clientId in clients }

        override suspend fun login(request: Nip5fLoginRequest): Nip5fLoginDecision {
            val who = label(request.client)
            if (!gate.confirm("$who wants to log in as ${signer.pubKey.take(8)}…")) return Nip5fLoginDecision.Declined()
            lock.withLock {
                clients[request.client.id] =
                    request.client.hello.client
                        .orEmpty()
                LocalSignerClients.save(dataDir, clients)
            }
            System.err.println("[signer] $who logged in")
            return Nip5fLoginDecision.Approved(signer.pubKey)
        }

        override suspend fun isLoggedIn(
            clientId: String,
            pubKey: HexKey,
        ) = pubKey == signer.pubKey && isKnownClient(clientId)

        override suspend fun logout(
            clientId: String,
            pubKey: HexKey,
        ) {
            if (pubKey != signer.pubKey) return
            lock.withLock {
                if (clients.remove(clientId) != null) LocalSignerClients.save(dataDir, clients)
            }
            System.err.println("[signer] client ${clientId.take(8)}… logged out")
        }

        override suspend fun authorize(
            client: Nip5fCaller,
            pubKey: HexKey,
            operation: Nip5fOperation,
        ): Boolean {
            val allowed = gate.allows(label(client), LocalSignerHost.requestOf(operation))
            System.err.println("[signer] ${operation.method} from ${label(client)} → ${if (allowed) "ok" else "denied"}")
            return allowed
        }

        override suspend fun signerFor(pubKey: HexKey) = signer.takeIf { pubKey == it.pubKey }
    }
}
