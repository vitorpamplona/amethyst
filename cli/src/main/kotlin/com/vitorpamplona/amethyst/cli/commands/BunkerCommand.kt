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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46RunGate
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState
import com.vitorpamplona.quartz.nip01Core.core.HexKey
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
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
     * A bunker authorizer: validate the connect [secret], then let [gate] decide each op.
     */
    private class CliAuthorizer(
        val secret: String,
        val gate: SignerGate,
    ) : Nip46RequestAuthorizer {
        /**
         * Clients that presented the right secret in this process's lifetime. The CLI bunker keeps no
         * state on disk, so pairing is in-memory: a client must `connect` once per `amy bunker` run
         * before it can read the hosted identity.
         */
        private val paired = ConcurrentHashMap.newKeySet<HexKey>()

        /**
         * Ungated (the headless default hosting the operator's own key) everything is open, matching
         * [authorize]. Gated, the identity reads require a `connect` first.
         */
        override suspend fun isPaired(clientPubKey: HexKey): Boolean = !gate.gated || clientPubKey in paired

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
        ): Boolean = gate.allows("${clientPubKey.take(8)}…", request)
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
        |  bunker connect NOSTRCONNECT-URI             act as signer for a client's nostrconnect://
        |    [--perms P] [--interactive] [--timeout SECS]  offer (acks + services; same gating flags)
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
        return if (rest.firstOrNull() == "connect") {
            connect(dataDir, rest.drop(1).toTypedArray())
        } else {
            advertise(dataDir, rest)
        }
    }

    /** `amy bunker …` — advertise a bunker:// uri and service requests. */
    private suspend fun advertise(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMsOrNull()
        SignerGate.interactiveTtyError(args)?.let { return it }
        val devSelf = args.bool(DEV_TRANSPORT_SELF)
        val withInbox = args.bool("with-inbox")
        val named = RawEventSupport.targetRelays(args)
        args.rejectUnknown("secret", "perms")
        if (withInbox && devSelf) throw BadArgs("--with-inbox does not go with --$DEV_TRANSPORT_SELF, which has no inbox relays")
        val accountError = checkHostable(dataDir)
        if (accountError != null) return accountError

        return closingOnInterrupt { Context.open(dataDir).use { ctx ->
            if (!ctx.identity.hasPrivateKey) {
                return@closingOnInterrupt Output.error("read_only", "bunker host needs a local private key (this account is read-only)")
            }
            ctx.prepare()
            if (devSelf) advertiseSelf(ctx, args, named, timeoutMs) else advertiseAccount(ctx, args, named, withInbox, timeoutMs)
        } }
    }

    /** The app's bunker: the account's [Nip46SignerState], its transport key, secret and ledger. */
    private suspend fun advertiseAccount(
        ctx: Context,
        args: Args,
        named: Set<NormalizedRelayUrl>,
        withInbox: Boolean,
        timeoutMs: Long?,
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
        try {
            reach.await()?.let { return it }
            args.flag("secret")?.let { account.settings.changeNip46BunkerSecret(it) }
            // Kept before anyone is told them: the address must outlive an interrupt right after it is printed.
            saveKeys(ctx, state)?.let { return it }
            state.startForRun()
            // Clients answer the address at once and kind 24133 is ephemeral: print it once the listener is on.
            withTimeoutOrNull(LISTENER_READY_TIMEOUT_MS) { state.subscribedOn.first { it.isNotEmpty() } }
                ?: System.err.println("[bunker] the listener is not on any relay yet; requests sent now may be lost")

            val uri = state.bunkerUri()
            val parsed = NostrConnectURI.parseBunker(uri)
            Output.emit(
                mapOf(
                    "bunker_uri" to uri,
                    "pubkey" to ctx.identity.pubKeyHex,
                    "transport_pubkey" to parsed?.remoteSignerPubKey,
                    "relays" to relays.map { it.url },
                    "secret" to parsed?.secret,
                ) + reach.json(),
            )
            System.err.println("[bunker] listening for ${ctx.identity.pubKeyHex.take(8)}… on ${relays.size} relay(s); paste the bunker:// uri into `amy login`")
            gate.logPolicy(SignerGate.permsOf(args))
            serveUntil(timeoutMs)
            return 0
        } finally {
            state.stopAnswering()
            reach.close()
        }
    }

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
            reach.await()?.let { return it }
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
        SignerGate.interactiveTtyError(args)?.let { return it }
        val devSelf = args.bool(DEV_TRANSPORT_SELF)
        val uri = args.positional(0, "nostrconnect-uri")
        args.rejectUnknown("perms")
        val offer = NostrConnect.parseOffer(uri) ?: return Output.error("bad_args", "not a valid nostrconnect:// uri")
        if (offer.relays.isEmpty()) return Output.error("bad_args", "nostrconnect uri carries no relay")
        val accountError = checkHostable(dataDir)
        if (accountError != null) return accountError

        return closingOnInterrupt { Context.open(dataDir).use { ctx ->
            if (!ctx.identity.hasPrivateKey) {
                return@closingOnInterrupt Output.error("read_only", "bunker host needs a local private key (this account is read-only)")
            }
            ctx.prepare()
            if (devSelf) connectSelf(ctx, args, offer, timeoutMs) else connectAccount(ctx, args, uri, offer, timeoutMs)
        } }
    }

    /** The app's pairing: [Nip46SignerState.connectViaNostrConnect], which acks from the transport key. */
    private suspend fun connectAccount(
        ctx: Context,
        args: Args,
        uri: String,
        offer: NostrConnect.Offer,
        timeoutMs: Long?,
    ): Int {
        val state = ctx.account().nip46Signer
        val gate = SignerGate.fromArgs(args, "bunker")
        ctx.nip46Consent.gate = gate
        // Set before the listener starts, and never cleared: see Nip46SignerState.runGate.
        if (gate.gated) state.runGate = Nip46RunGate { client, request -> gate.allows("${client.take(8)}…", request) }
        val reach = BunkerRelays(ctx.client, offer.relays)
        try {
            // Before the pairing is kept: an app that can't be answered is not paired.
            reach.await()?.let { return it }
            saveKeys(ctx, state)?.let { return it }
            state.startForRun()
            when (val result = state.connectViaNostrConnect(uri)) {
                is Nip46SignerState.ConnectResult.Connected -> {}

                Nip46SignerState.ConnectResult.Declined -> {
                    return Output.error("declined", "the connection was declined")
                }

                Nip46SignerState.ConnectResult.InvalidUri -> {
                    return Output.error("bad_args", "not a valid nostrconnect:// uri")
                }

                Nip46SignerState.ConnectResult.NoRelays -> {
                    return Output.error("bad_args", "nostrconnect uri carries no relay")
                }

                Nip46SignerState.ConnectResult.NotWriteable -> {
                    return Output.error("read_only", "this account cannot sign")
                }

                is Nip46SignerState.ConnectResult.Failed -> {
                    return Output.error("signer_error", "the pairing failed: ${result.reason}")
                }
            }
            Output.emit(
                mapOf(
                    "connected_to" to offer.clientPubkey,
                    "pubkey" to ctx.identity.pubKeyHex,
                    "relays" to offer.relays.map { it.url },
                    "requested_perms" to offer.perms,
                ) + reach.json(),
            )
            System.err.println("[bunker] acked nostrconnect from ${offer.clientPubkey.take(8)}…; now servicing requests")
            offer.perms?.let { System.err.println("[bunker] client requested perms: $it") }
            gate.logPolicy(SignerGate.permsOf(args))
            serveUntil(timeoutMs)
            return 0
        } finally {
            state.stopAnswering()
            reach.close()
        }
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
            reach.await()?.let { return it }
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

        val authorizer = buildAuthorizer(args, offer.secret)
        logPolicy(args)
        serve(ctx, offer.relays, authorizer, timeoutMs)
        return 0
        }
    }

    /**
     * Saves the account's bunker secret and transport key, minted if it has none. An error code when
     * they can't be kept: the address would be good for this run only, and its owner would not know.
     */
    private suspend fun saveKeys(
        ctx: Context,
        state: Nip46SignerState,
    ): Int? {
        state.ensureKeys()
        return try {
            ctx.graph.platform.saveAccountSettings(state.settings)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Output.error("runtime", "could not save the bunker's secret and transport key: ${e.message}")
        }
    }

    /** Waits for the timeout, or forever (until interrupted) without one. */
    private suspend fun serveUntil(timeoutMs: Long?) {
        if (timeoutMs != null) withTimeoutOrNull(timeoutMs) { awaitCancellation() } else awaitCancellation()
    }

    /** A remote-signer (bunker) account cannot itself host a bunker. */
    private fun checkHostable(dataDir: DataDir): Int? =
        if (dataDir.loadIdentityFileOrNull()?.bunker != null) {
            Output.error("bad_account", "this account signs through a remote bunker — host a bunker from a local-key account")
        } else {
            null
        }

    /** Builds the request gate from `--perms` / `--interactive` (both absent → approve everything). */
    private fun buildAuthorizer(
        args: Args,
        secret: String,
    ): CliAuthorizer = CliAuthorizer(secret, SignerGate.fromArgs(args, "bunker"))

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
                    val outcome = if (error != null) "error: $error" else "ok"
                    System.err.println("[bunker] ${request.method} from ${client.take(8)}… → $outcome")
                },
            )

        if (timeoutMs != null) withTimeoutOrNull(timeoutMs) { service.run() } else service.run()
    }
}
