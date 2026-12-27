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

import com.vitorpamplona.amethyst.cli.ArgNames
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.awaitInterruptedVerb
import com.vitorpamplona.amethyst.cli.closingOnInterrupt
import com.vitorpamplona.amethyst.cli.printable
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46RunGate
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip46Signer.DerivedTransportKey
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponse
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectEvent
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import com.vitorpamplona.quartz.nip46RemoteSigner.server.BunkerRequestProcessor
import com.vitorpamplona.quartz.nip46RemoteSigner.server.Nip46ConnectDecision
import com.vitorpamplona.quartz.nip46RemoteSigner.server.Nip46RequestAuthorizer
import com.vitorpamplona.quartz.nip46RemoteSigner.server.NostrConnectSignerService
import com.vitorpamplona.quartz.nip5fSocketSigner.UnixSocketListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * `amy bunker [RELAY…] [--relay URL[,URL…]] [--with-inbox] [--secret S] [--perms P] [--interactive] [--timeout SECS]`
 *
 * Run a NIP-46 remote signer (a "bunker") for the active LOCAL account
 * (nak's `bunker`), the app's own: the account's
 * [Nip46SignerState][com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState]
 * with its transport key (so the address does not name the account), its
 * pairing secret and its Connected Apps ledger, on the relays given or, with
 * none, on its inbox relays (`--with-inbox` for both). Prints a `bunker://…` connection string, then serves kind:24133
 * requests until the timeout or an interrupt. [SignerGateConsent] answers the
 * consent dialogs the app would show.
 *
 * `--dev-transport-self` runs the old interop driver instead: the account key
 * is the transport key, pairing lives in memory for the run, and nothing is
 * saved (quartz's [BunkerRequestProcessor] + [NostrConnectSignerService]).
 *
 * Pair it with `amy login bunker://…` in another amy: that account then signs
 * remotely through this bunker. Long-running — stops at `--timeout` SECS or on
 * interrupt.
 *
 * By default every request is approved (the CLI bunker hosts the operator's own
 * key — the pairing secret is the gate). Two opt-in gates narrow that:
 *  - `--perms sign_event:1,nip44_encrypt,…` restricts the signer to the listed
 *    ops (anything else is rejected). Fully scriptable/headless.
 *  - `--interactive` prompts `y/N` on the terminal for any op the policy doesn't
 *    already allow, so the operator approves/rejects each one live. Requires a
 *    TTY; composes with `--perms` (perms auto-allow, prompt for the rest).
 *
 * Thin assembly only: the request dispatch, the encrypted wrapper and the
 * subscribe/serve loop all live in quartz (`BunkerRequestProcessor`,
 * `NostrConnectSignerService`, `NostrConnectEvent`); the permission parsing +
 * request→op mapping are reused from commons (`Nip46PermissionAuthorizer`).
 */
object BunkerCommand {
    private const val DEV_TRANSPORT_SELF = "dev-transport-self"

    /** How long the bunker waits for its listener before printing the address anyway. */
    private const val LISTENER_READY_TIMEOUT_MS = 10_000L

    /**
     * A bunker authorizer: validate the connect [secret], then let [gate] decide each op of the
     * clients that presented it. [offeredBy] is the app whose `nostrconnect://` offer is being
     * answered: the ack pairs it, and it may never send a `connect` of its own.
     */
    private class CliAuthorizer(
        val secret: String,
        val gate: SignerGate,
        offeredBy: HexKey? = null,
    ) : Nip46RequestAuthorizer {
        /**
         * Clients that presented the right secret in this process's lifetime. The CLI bunker keeps no
         * state on disk, so pairing is in-memory: a client must `connect` once per `amy bunker` run
         * before it can read the hosted identity or have anything signed, gated or not.
         */
        private val paired = ConcurrentHashMap.newKeySet<HexKey>().apply { offeredBy?.let(::add) }

        override suspend fun isPaired(clientPubKey: HexKey): Boolean = clientPubKey in paired

        override suspend fun onConnect(
            clientPubKey: HexKey,
            request: BunkerRequestConnect,
        ): Nip46ConnectDecision =
            if (request.secret == secret) {
                paired.add(clientPubKey)
                Nip46ConnectDecision.Accept(BunkerRequestProcessor.ACK)
            } else {
                Nip46ConnectDecision.Reject("invalid secret")
            }

        override suspend fun authorize(
            clientPubKey: HexKey,
            request: BunkerRequest,
        ): Boolean = isPaired(clientPubKey) && gate.allows("${clientPubKey.take(8)}…", request)
    }

    val USAGE: String =
        """
        |Remote signing (NIP-46):
        |  bunker [RELAY…] [--relay URL[,URL…]] [--with-inbox]
        |                               run a remote signer for this (local-key) account; prints a
        |    [--secret S] [--timeout SECS]  bunker:// uri and signs requests until interrupt/timeout.
        |    [--perms P] [--interactive]    --perms sign_event:1,nip44_encrypt,… restricts which ops
        |                                    are allowed (rest rejected); --interactive prompts y/N on
        |                                    the terminal for anything not pre-allowed (needs a TTY).
        |                                    Default (neither): approve everything.
        |                                    Listens on the relays named, or on your inbox relays when
        |                                    none is (--with-inbox: both), under the account's own
        |                                    bunker transport key and secret (kept). Apps paired with
        |                                    a nostrconnect:// uri are still answered on their relays.
        |    [--one-time]                   a new secret for each app: the address changes as soon as
        |                                    one paired with it (printed again), and the kept secret
        |                                    pairs nobody in this run
        |    [-k, --authorized-keys PUBKEY[,…]]     client keys allowed without a secret, this run only
        |    [-s, --authorized-secrets SECRET]…     more secrets to accept, this run only, reusable
        |    [--qrcode]                     also draw the address as a QR code on stderr
        |    [--log-requests]               also report each request in full (JSON lines after the
        |                                    first object under --json). It holds private text
        |                                    With a one-off key (amy --sec-file KEY bunker RELAY…)
        |                                    nothing is kept: the address is the same in every run, and
        |                                    the command to start again (-k per app) is printed
        |  bunker connect NOSTRCONNECT-URI             act as signer for a client's nostrconnect://
        |    [--perms P] [--interactive] [--timeout SECS]  offer (acks + services; same gating flags)
        |                                    With a bunker of the account already running, that one
        |                                    answers the app and this returns at once.
        |  bunker clients                  apps paired with the account's bunker
        |  bunker forget PUBKEY[,…]|--all  unpair them
        |  bunker rotate [--address]       new secret, or new key and secret: the address handed out
        |                                    before pairs nobody any more
        |  bunker uri                      the running bunker's address
        |  --dev-transport-self             either form: the account key is the transport key and
        |                                    nothing is kept (an interop driver; the old amy bunker)
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val tail = rest.drop(1).toTypedArray()
        return when (rest.firstOrNull()) {
            "connect" -> connect(dataDir, tail)
            "clients" -> clients(dataDir, tail)
            "forget" -> forget(dataDir, tail)
            "rotate" -> rotate(dataDir, tail)
            "uri" -> uri(dataDir, tail)
            else -> advertise(dataDir, rest)
        }
    }

    /** `amy bunker …` — advertise a bunker:// uri and service requests. */
    private suspend fun advertise(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, aliases = ArgNames.BUNKER_ALIASES)
        val timeoutMs = args.timeoutMsOrNull()
        SignerGate.check(args, "bunker")?.let { return it }
        val devSelf = args.bool(DEV_TRANSPORT_SELF)
        val options = BunkerRunOptions.from(args)
        val withInbox = args.bool("with-inbox")
        val named = RawEventSupport.targetRelays(args)
        args.rejectUnknown("secret", "perms")
        if (withInbox && devSelf) throw BadArgs("--with-inbox does not go with --$DEV_TRANSPORT_SELF, which has no inbox relays")
        if (args.flag("secret")?.isBlank() == true) throw BadArgs("--secret needs a value: an empty secret would let anyone in")
        if (devSelf) options.given?.let { throw BadArgs("$it does not go with --$DEV_TRANSPORT_SELF") }
        checkHostable(dataDir)?.let { return it }
        val keepsNothing = dataDir.oneOff != null
        if (keepsNothing && (named.isEmpty() || withInbox)) throw BadArgs("name the relays to listen on: a one-off key has no inbox relays (amy --sec KEY bunker wss://…)")

        if (devSelf) return hosting(dataDir) { ctx -> advertiseSelf(ctx, args, named, timeoutMs) }
        return holdingAccount(dataDir, { alreadyRunning() }) { control ->
            hosting(dataDir) { ctx -> advertiseAccount(ctx, args, named, withInbox, options, timeoutMs, control) }
        }
    }

    private fun alreadyRunning() = Output.error("already_running", "a bunker of this account is already running; pair an app with it through its address (`amy bunker uri`) or `amy bunker connect URI`")

    /** Runs [body] on an account that holds its key, and closes it on an interrupt too. */
    private suspend fun hosting(
        dataDir: DataDir,
        body: suspend (Context) -> Int,
    ): Int =
        closingOnInterrupt {
            Context.open(dataDir).use { ctx ->
                if (!ctx.identity.hasPrivateKey) {
                    return@closingOnInterrupt Output.error("read_only", "bunker host needs a local private key (this account is read-only)")
                }
                ctx.prepare()
                body(ctx)
            }
        }

    /**
     * Runs [held] with the account's control socket bound, so no other amy serves or edits the same
     * bunker meanwhile, or [running] when another one has it. A one-off key's bunker has nothing to edit
     * and nobody who could ask it: it opens no socket.
     */
    private suspend fun holdingAccount(
        dataDir: DataDir,
        running: suspend () -> Int,
        held: suspend (UnixSocketListener?) -> Int,
    ): Int {
        if (dataDir.oneOff != null) return held(null)
        // Not an account yet: opening it says so, and binding would leave an empty folder of that name.
        if (!dataDir.identityExists()) return Context.open(dataDir).use { Output.error("runtime", "no account") }
        val control = BunkerSocket.claim(dataDir) ?: return running()
        // Given up any earlier, the account could be opened by the next amy while this run still saves it. A
        // run that is stuck is waited for only so long, and then the socket file goes all the same.
        val cleanup =
            Thread {
                awaitInterruptedVerb()
                control.close()
            }
        Runtime.getRuntime().addShutdownHook(cleanup)
        return try {
            held(control)
        } finally {
            control.close()
            val _ = runCatching { Runtime.getRuntime().removeShutdownHook(cleanup) }
        }
    }

    /** Does [method] in the running bunker, or here when none runs. */
    private suspend fun act(
        dataDir: DataDir,
        method: String,
        params: List<String> = emptyList(),
    ): BunkerSocket.Reply? {
        var reply: BunkerSocket.Reply? = null
        val _ =
            holdingAccount(
                dataDir,
                running = {
                    reply = BunkerSocket.ask(dataDir, method, params)
                    0
                },
                held = {
                    Context.open(dataDir).use { ctx ->
                        reply = BunkerActions(ctx, ctx.account().nip46Signer, serving = false).handle(method, params)
                    }
                    0
                },
            )
        return reply
    }

    /** `amy bunker clients` */
    private suspend fun clients(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).rejectUnknown()
        return checkHostable(dataDir) ?: act(dataDir, BunkerActions.CLIENTS)!!.print()
    }

    /** `amy bunker forget PUBKEY[,PUBKEY…]… | --all` */
    private suspend fun forget(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val all = args.bool("all")
        val keys =
            if (all) {
                emptyList()
            } else {
                args.positional
                    .flatMap { it.split(',') }
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }
        args.rejectUnknown()
        if (!all && keys.isEmpty()) throw BadArgs("forget needs a client's pubkey (see `amy bunker clients`) or --all")
        val clients = keys.map(BunkerRunOptions::clientKey)
        checkHostable(dataDir)?.let { return it }
        val reply = act(dataDir, if (all) BunkerActions.FORGET_ALL else BunkerActions.FORGET, clients)!!
        val code = reply.print()
        if (code == 0) System.err.println("[bunker] whoever still has the bunker's address can pair again; `amy bunker rotate` changes its secret")
        return code
    }

    /** `amy bunker rotate [--address]` */
    private suspend fun rotate(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val address = args.bool("address")
        args.rejectUnknown()
        checkHostable(dataDir)?.let { return it }
        return act(dataDir, if (address) BunkerActions.ROTATE_ADDRESS else BunkerActions.ROTATE_SECRET)!!.print()
    }

    /** `amy bunker uri`: the running bunker's address. */
    private suspend fun uri(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).rejectUnknown()
        checkHostable(dataDir)?.let { return it }
        return holdingAccount(
            dataDir,
            running = { BunkerSocket.ask(dataDir, BunkerActions.URI).print() },
            held = { Output.error("not_running", "no bunker of this account is running: start one with `amy bunker`") },
        )
    }

    /** The app's bunker: the account's [Nip46SignerState], its transport key, secret and ledger. */
    private suspend fun advertiseAccount(
        ctx: Context,
        args: Args,
        named: Set<NormalizedRelayUrl>,
        withInbox: Boolean,
        options: BunkerRunOptions,
        timeoutMs: Long?,
        control: UnixSocketListener?,
    ): Int {
        val account = ctx.account()
        val state = account.nip46Signer
        if (named.isEmpty() || withInbox) state.listenAlsoOn(named) else state.listenOnlyOn(named)
        val relays = state.homeRelays()
        if (relays.isEmpty()) return Output.error("no_relays", "no inbox relays to listen on; pass --relay or run `amy relay inbox add`")

        val gate = SignerGate.fromArgs(args, "bunker")
        ctx.nip46Consent.gate = gate
        // Set before the listener starts, and never cleared: see Nip46SignerState.runGate.
        if (gate.gated) state.runGate = Nip46RunGate { client, request -> gate.allows("${client.take(8)}…", request) }
        val reach = BunkerRelays(ctx.client, relays)
        val actions = BunkerActions(ctx, state, serving = true)
        val restart = restartOf(ctx, relays, args, options.oneTime, options.clients)
        val log = BunkerLog(state, options.logRequests) { restart?.paired(it) }
        try {
            // The relay may ask for a login as soon as it is dialed, and the bunker's own key answers it.
            useDerivedKey(ctx, account)
            state.ensureKeys()
            if (!reach.await()) return reach.unreachable().print()
            args.flag("secret")?.let { account.settings.changeNip46BunkerSecret(it) }
            // Kept before anyone is told them: the address must outlive an interrupt right after it is printed.
            actions.saveKeys()?.let { return Output.error("runtime", it) }
            options.applyTo(state)
            state.requestListener = log
            log.start()
            state.startForRun()
            // Clients answer the address at once and kind 24133 is ephemeral: print it once the listener is on.
            withTimeoutOrNull(LISTENER_READY_TIMEOUT_MS) { state.subscribedOn.first { it.isNotEmpty() } }
                ?: System.err.println("[bunker] the listener is not on any relay yet; requests sent now may be lost")

            val address = actions.address()
            Output.emit(address + reach.json() + if (restart == null) emptyMap() else mapOf("restart" to restart.command()))
            if (options.qrCode) TerminalQr.print(address["bunker_uri"].toString())
            System.err.println("[bunker] listening for ${ctx.identity.pubKeyHex.take(8)}… on ${relays.size} relay(s); paste the bunker:// uri into `amy login`")
            restart?.let { System.err.println("[bunker] nothing of this run is kept: the address stays the same, but its secret and pairings end with it. To start it again: ${it.command()}") }
            gate.logPolicy(SignerGate.permsOf(args))
            serveAccount(state, actions, control, timeoutMs, log) {
                launch { state.bunkerUriFlow.dropWhile { it == address["bunker_uri"] }.collect { announce(actions, options) } }
            }
            return 0
        } finally {
            state.stopAnswering()
            state.requestListener = null
            reach.close()
        }
    }

    /** A one-off key's bunker answers from a key made of the hosted one, so its address is the same in every run. */
    private fun useDerivedKey(
        ctx: Context,
        account: Account,
    ) {
        val hosted = ctx.dataDir.oneOff?.privKeyHex ?: return
        account.settings.changeNip46TransportKey(DerivedTransportKey.of(hosted.hexToByteArray()))
    }

    /** For a bunker that keeps nothing, how to start it again; null for an account's. */
    private fun restartOf(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        args: Args,
        oneTime: Boolean = false,
        clients: Set<HexKey> = emptySet(),
    ): BunkerRestart? = if (ctx.dataDir.oneOff == null) null else BunkerRestart(relays, SignerGate.permsOf(args), args.bool("interactive"), oneTime, clients)

    /** `--dev-transport-self`: the account key as the transport key, pairing in memory for the run. */
    private suspend fun advertiseSelf(
        ctx: Context,
        args: Args,
        named: Set<NormalizedRelayUrl>,
        timeoutMs: Long?,
    ): Int {
        val relays = named.ifEmpty { ctx.outboxRelays() }
        if (relays.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")
        val secret = args.flag("secret") ?: KeyPair().privKey!!.toHexKey().take(32)
        val self = ctx.identity.pubKeyHex

        val reach = BunkerRelays(ctx.client, relays)
        reach.use {
            if (!reach.await()) return reach.unreachable().print()
            // Percent-encoded per the spec/nak convention (relay=wss%3A%2F%2F…).
            val uri = NostrConnectURI.buildBunker(self, relays, secret)
            Output.emit(
                mapOf(
                    "bunker_uri" to uri,
                    "pubkey" to self,
                    "relays" to relays.map { it.url },
                    "secret" to secret,
                ) + reach.json(),
            )
            System.err.println("[bunker] listening as ${self.take(8)}… on ${relays.size} relay(s); paste the bunker:// uri into `amy login`")

            val authorizer = buildAuthorizer(args, secret)
            logPolicy(args)
            serve(ctx, relays, authorizer, timeoutMs)
            return 0
        }
    }

    /**
     * `amy bunker connect <nostrconnect://…>` — the client-initiated
     * (NostrConnect) flow: parse a client's offer, send the connect ACK that
     * echoes the offer's secret back (so the client learns our signer pubkey),
     * then service that client's requests on the offer's relays.
     */
    private suspend fun connect(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMsOrNull()
        SignerGate.check(args, "bunker")?.let { return it }
        val devSelf = args.bool(DEV_TRANSPORT_SELF)
        val uri = args.positional(0, "nostrconnect-uri")
        val ownPolicy = args.given("perms") || args.given("interactive")
        args.rejectUnknown("perms")
        val offer = NostrConnect.parseOffer(uri) ?: return Output.error("bad_args", "not a valid nostrconnect:// uri")
        if (offer.relays.isEmpty()) return Output.error("bad_args", "nostrconnect uri carries no relay")
        checkHostable(dataDir)?.let { return it }

        if (devSelf) return hosting(dataDir) { ctx -> connectSelf(ctx, args, offer, timeoutMs) }
        return holdingAccount(dataDir, { handOver(dataDir, uri, ownPolicy, timeoutMs) }) { control ->
            hosting(dataDir) { ctx -> connectAccount(ctx, args, uri, offer, timeoutMs, control) }
        }
    }

    /** Lets the bunker already running for this account answer the offer, under its own policy, and returns. */
    private suspend fun handOver(
        dataDir: DataDir,
        uri: String,
        ownPolicy: Boolean,
        timeoutMs: Long?,
    ): Int {
        if (ownPolicy) {
            return Output.error("already_running", "a bunker of this account is already running and its own --perms and --interactive decide what this app may do; leave them out, or stop it first")
        }
        if (timeoutMs != null) System.err.println("[bunker] --timeout does not apply: the bunker already running serves this app")
        return BunkerSocket.ask(dataDir, BunkerActions.CONNECT, listOf(uri)).print(mapOf("handed_to_running" to true))
    }

    /** The app's pairing: [Nip46SignerState.connectViaNostrConnect], which acks from the transport key. */
    private suspend fun connectAccount(
        ctx: Context,
        args: Args,
        uri: String,
        offer: NostrConnect.Offer,
        timeoutMs: Long?,
        control: UnixSocketListener?,
    ): Int {
        val account = ctx.account()
        val state = account.nip46Signer
        useDerivedKey(ctx, account)
        val restart = restartOf(ctx, offer.relays, args)
        val gate = SignerGate.fromArgs(args, "bunker")
        ctx.nip46Consent.gate = gate
        // Set before the listener starts, and never cleared: see Nip46SignerState.runGate.
        if (gate.gated) state.runGate = Nip46RunGate { client, request -> gate.allows("${client.take(8)}…", request) }
        val actions = BunkerActions(ctx, state, serving = true)
        val log = BunkerLog(state, full = false) { restart?.paired(it) }
        val reach = BunkerRelays(ctx.client, offer.relays)
        try {
            actions.saveKeys()?.let { return Output.error("runtime", it) }
            state.requestListener = log
            log.start()
            state.startForRun()
            val code = actions.connect(uri, offer, reach).print()
            if (code != 0) return code
            System.err.println("[bunker] acked nostrconnect from ${offer.clientPubkey.take(8)}…; now servicing requests")
            offer.perms?.let { System.err.println("[bunker] client requested perms: $it") }
            restart?.paired(offer.clientPubkey)
            gate.logPolicy(SignerGate.permsOf(args))
            serveAccount(state, actions, control, timeoutMs, log)
            return 0
        } finally {
            state.stopAnswering()
            state.requestListener = null
            reach.close()
        }
    }

    /** The address changed: an app used the one-time secret, or `amy bunker rotate` was run. */
    private fun announce(
        actions: BunkerActions,
        options: BunkerRunOptions,
    ) {
        val address = actions.address()
        System.err.println("[bunker] the address changed: ${address["bunker_uri"]}")
        // One object is the contract of a plain run; --one-time asks for one per address.
        if (options.oneTime && Output.mode != Output.Mode.TEXT) Output.emit(mapOf("type" to "address") + address)
        if (options.qrCode) TerminalQr.print(address["bunker_uri"].toString())
    }

    /** Serves until the timeout, or forever without one, and answers other amy runs on [control] meanwhile. */
    private suspend fun serveAccount(
        state: Nip46SignerState,
        actions: BunkerActions,
        control: UnixSocketListener?,
        timeoutMs: Long?,
        log: BunkerLog,
        beside: CoroutineScope.() -> Unit = {},
    ) = coroutineScope {
        beside()
        launch { log.run() }
        if (control != null) launch { BunkerSocket.serve(control, actions::handle) }
        try {
            serveUntil(timeoutMs)
        } finally {
            state.requestListener = null
            log.drain()
        }
        coroutineContext.cancelChildren()
    }

    /** `--dev-transport-self`: ack from the account key and serve on the offer's relays, nothing kept. */
    private suspend fun connectSelf(
        ctx: Context,
        args: Args,
        offer: NostrConnect.Offer,
        timeoutMs: Long?,
    ): Int {
        val reach = BunkerRelays(ctx.client, offer.relays)
        reach.use {
            if (!reach.await()) return reach.unreachable().print()
            // Send the connect ACK (result == secret) to the client.
            val ack = BunkerResponse(newSubId(), offer.secret, null)
            val reply = NostrConnectEvent.create(ack, offer.clientPubkey, ctx.baseSigner)
            ctx.client.publish(reply, offer.relays)
            Output.emit(
                mapOf(
                    "connected_to" to offer.clientPubkey,
                    "pubkey" to ctx.identity.pubKeyHex,
                    "relays" to offer.relays.map { it.url },
                    "requested_perms" to offer.perms,
                ) + reach.json(),
            )
            System.err.println("[bunker] acked nostrconnect from ${offer.clientPubkey.take(8)}…; now servicing requests")
            // Surface what the client asked for; whether it's honored depends on this bunker's own
            // --perms/--interactive gate (below), not on the client's self-declared `perms`.
            offer.perms?.let { System.err.println("[bunker] client requested perms: $it") }

            val authorizer = buildAuthorizer(args, offer.secret, offeredBy = offer.clientPubkey)
            logPolicy(args)
            serve(ctx, offer.relays, authorizer, timeoutMs)
            return 0
        }
    }

    /** Waits for the timeout, or forever (until interrupted) without one. */
    private suspend fun serveUntil(timeoutMs: Long?) {
        if (timeoutMs != null) withTimeoutOrNull(timeoutMs) { awaitCancellation() } else awaitCancellation()
    }

    /** A bunker holds its key: neither a remote signer's account nor a browser extension's can be one. */
    private fun checkHostable(dataDir: DataDir): Int? =
        when {
            dataDir.loadIdentityFileOrNull()?.bunker != null -> Output.error("bad_account", "this account signs through a remote bunker — host a bunker from a local-key account")
            dataDir.oneOff?.browser != null -> Output.error("bad_account", "a browser extension keeps its key: host a bunker from the key itself")
            else -> null
        }

    /** Builds the request gate from `--perms` / `--interactive` (both absent → approve everything). */
    private fun buildAuthorizer(
        args: Args,
        secret: String,
        offeredBy: HexKey? = null,
    ): CliAuthorizer = CliAuthorizer(secret, SignerGate.fromArgs(args, "bunker"), offeredBy)

    /** Tell the operator which gate is active, so an unexpectedly-restrictive run is obvious. */
    private fun logPolicy(args: Args) = SignerGate.fromArgs(args, "bunker").logPolicy(SignerGate.permsOf(args))

    /** Subscribe for kind:24133 requests addressed to us and service them until timeout/interrupt. */
    private suspend fun serve(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        authorizer: CliAuthorizer,
        timeoutMs: Long?,
    ) {
        val processor =
            BunkerRequestProcessor(
                // Someone else's templates: signed as received, without our client tag.
                signer = ctx.baseSigner,
                relays = { relays },
                authorizer = authorizer,
            )
        val service =
            NostrConnectSignerService(
                client = ctx.client,
                // The CLI bunker deliberately advertises the operator's own key as the transport key
                // (a simple dev/interop tool); the app uses a separate transport key for privacy.
                transportSigner = ctx.baseSigner,
                processor = processor,
                relays = relays,
                onServiced = { request, client, error ->
                    val outcome = if (error != null) "error: ${printable(error)}" else "ok"
                    System.err.println("[bunker] ${printable(request.method)} from ${client.take(8)}… → $outcome")
                },
            )

        if (timeoutMs != null) withTimeoutOrNull(timeoutMs) { service.run() } else service.run()
    }
}
