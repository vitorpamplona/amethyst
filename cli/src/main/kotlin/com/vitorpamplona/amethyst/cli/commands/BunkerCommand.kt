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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.SignerRunLock
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ActivityEntry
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * `amy bunker [--relay URL[,URL…]] [--secret S] [--perms P] [--interactive] [--trust LEVEL] [--timeout SECS]`
 *
 * Run a NIP-46 remote signer (a "bunker") for the active LOCAL account
 * (nak's `bunker`), the app's own: the account's
 * [Nip46SignerState][com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState]
 * with its transport key (so the address does not name the account), its
 * pairing secret, its Connected Apps ledger and its inbox relays (plus
 * `--relay`). Prints a `bunker://…` connection string, then serves kind:24133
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
 * By default every request of a paired client is approved (the CLI bunker hosts the operator's own
 * key — the pairing secret is the gate). Opt-in gates narrow that, for clients of earlier runs too:
 *  - `--perms sign_event:1,nip44_encrypt,…` restricts the signer to the listed
 *    ops (anything else is rejected). Fully scriptable/headless.
 *  - `--interactive` prompts `y/N` on the terminal for any op the policy doesn't
 *    already allow, so the operator approves/rejects each one live. Requires a
 *    TTY; composes with `--perms` (perms auto-allow, prompt for the rest).
 *  - `--trust full|reasonable|paranoid` runs by what is stored for each client ([BunkerAppCommands]
 *    edits it), as the app does, and gives new clients that level.
 *
 * Thin assembly only: the request dispatch, the encrypted wrapper and the
 * subscribe/serve loop all live in quartz (`BunkerRequestProcessor`,
 * `NostrConnectSignerService`, `NostrConnectEvent`); the permission parsing +
 * request→op mapping are reused from commons (`Nip46PermissionAuthorizer`).
 */
object BunkerCommand {
    private const val DEV_TRANSPORT_SELF = "dev-transport-self"

    private const val NO_TRUST_IN_DEV = "--trust needs the account's stored clients, which --dev-transport-self doesn't use"

    /** How long the bunker waits for its listener before printing the address anyway. */
    private const val LISTENER_READY_TIMEOUT_MS = 10_000L

    /**
     * A bunker authorizer: validate the connect [secret], then let [gate] decide each op of the
     * clients that paired. [known] ones already did: the client whose `nostrconnect://` offer this
     * run answers proves itself by that offer and need not `connect`.
     */
    private class CliAuthorizer(
        val secret: String,
        val gate: SignerGate,
        known: Set<HexKey> = emptySet(),
    ) : Nip46RequestAuthorizer {
        /**
         * Clients that presented the right secret in this process's lifetime. The CLI bunker keeps no
         * state on disk, so pairing is in-memory: a client must `connect` once per `amy bunker` run
         * before it can read the hosted identity or have anything signed.
         */
        private val paired = ConcurrentHashMap.newKeySet<HexKey>().apply { addAll(known) }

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
        |  bunker [--relay URL[,URL…]]  run a remote signer for this (local-key) account; prints a
        |    [--secret S] [--timeout SECS]  bunker:// uri and signs requests until interrupt/timeout.
        |    [--perms P] [--interactive]    --perms sign_event:1,nip44_encrypt,… restricts which ops
        |                                    are allowed (rest rejected); --interactive prompts y/N on
        |                                    the terminal for anything not pre-allowed (needs a TTY).
        |                                    Default (neither): approve everything a paired client
        |                                    asks but `bunker deny`.
        |    [--trust LEVEL]                 run by each client's stored trust and overrides (below),
        |                                    new clients getting LEVEL (full|reasonable|paranoid);
        |                                    what they don't allow is rejected, or prompted for
        |                                    with --interactive
        |                                    Listens on your inbox relays plus --relay, under the
        |                                    account's own bunker transport key and secret (kept).
        |  bunker connect NOSTRCONNECT-URI             act as signer for a client's nostrconnect://
        |    [--perms P] [--interactive] [--timeout SECS]  offer (acks + services; same gating flags)
        |    [--trust LEVEL]
        |${BunkerAppCommands.USAGE_LINES}
        |  --dev-transport-self             either form: the account key is the transport key and
        |                                    nothing is kept (an interop driver; the old amy bunker)
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        val verb = rest.firstOrNull()
        // Flags alone run the signer. Any other word must be a verb: a typo must not open a signer.
        if (verb == null || verb.startsWith("--")) return advertise(dataDir, rest)
        if (verb == "connect") return connect(dataDir, rest.drop(1).toTypedArray())
        return BunkerAppCommands.dispatch(dataDir, rest)
    }

    /** `amy bunker …` — advertise a bunker:// uri and service requests. */
    private suspend fun advertise(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, valueFlags = SignerGate.VALUE_FLAGS)
        val timeoutMs = args.timeoutMsOrNull()
        SignerGate.interactiveTtyError(args)?.let { return it }
        val devSelf = args.bool(DEV_TRANSPORT_SELF)
        args.rejectUnknown("relay", "secret", "perms", "trust")
        args.rejectExtraPositionals(0)
        val gate = SignerGate.fromArgs(args, "bunker")
        if (devSelf && gate.trust != null) return Output.error("bad_args", NO_TRUST_IN_DEV)
        val accountError = checkHostable(dataDir)
        if (accountError != null) return accountError

        return hosting(dataDir, devSelf) { ctx ->
            if (devSelf) advertiseSelf(ctx, args, gate, timeoutMs) else advertiseAccount(ctx, args, gate, timeoutMs)
        }
    }

    /**
     * Runs [body] with the account open. The account's own bunker holds [SignerRunLock] around all of
     * it, from before the account is read until its settings are saved: read first, the address, secret
     * and clients could be the ones a `bunker rotate` or `forget` is replacing, and this run would
     * serve them and write them back. [devSelf] keeps nothing, so it locks nothing.
     */
    private suspend fun hosting(
        dataDir: DataDir,
        devSelf: Boolean,
        body: suspend (Context) -> Int,
    ): Int {
        val lock = if (devSelf || !dataDir.identityExists()) null else SignerRunLock.serving(dataDir.bunkerLockFile)
        return lock.use {
            Context.open(dataDir).use { ctx ->
                if (!ctx.identity.hasPrivateKey) {
                    return Output.error("read_only", "bunker host needs a local private key (this account is read-only)")
                }
                ctx.prepare()
                body(ctx)
            }
        }
    }

    /** The app's bunker: the account's [Nip46SignerState], its transport key, secret and ledger. */
    private suspend fun advertiseAccount(
        ctx: Context,
        args: Args,
        gate: SignerGate,
        timeoutMs: Long?,
    ): Int {
        val account = ctx.account()
        val state = account.nip46Signer
        val relays = bunkerRelays(ctx, args)
        if (relays.isEmpty()) return Output.error("no_relays", "no inbox relays to listen on; pass --relay or run `amy relay inbox add`")

        ctx.nip46Consent.gate = gate
        try {
            args.flag("secret")?.let { account.settings.changeNip46BunkerSecret(it) }
            state.listenOn(relays)
            state.setEnabled(true)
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
                ),
            )
            System.err.println("[bunker] listening for ${ctx.identity.pubKeyHex.take(8)}… on ${relays.size} relay(s); paste the bunker:// uri into `amy login`")
            gate.logPolicy(SignerGate.permsOf(args))
            serveUntil(state, timeoutMs)
            return 0
        } finally {
            // amy is a bunker only while this verb runs: the next run that loads the account must not answer clients.
            state.setEnabled(false)
            ctx.nip46Consent.gate = null
        }
    }

    /** Where the bunker listens and its address points: the account's inbox relays plus `--relay`. */
    suspend fun bunkerRelays(
        ctx: Context,
        args: Args,
    ): Set<NormalizedRelayUrl> =
        ctx.withoutStockRelays(
            ctx
                .account()
                .nip65RelayList.inboxFlow.value,
        ) + RawEventSupport.relayFlag(args)

    /** `--dev-transport-self`: the account key as the transport key, pairing in memory for the run. */
    private suspend fun advertiseSelf(
        ctx: Context,
        args: Args,
        gate: SignerGate,
        timeoutMs: Long?,
    ): Int {
        val relays = RawEventSupport.relayFlag(args).ifEmpty { ctx.outboxRelays() }
        if (relays.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")
        val secret = args.flag("secret") ?: KeyPair().privKey!!.toHexKey().take(32)
        val self = ctx.identity.pubKeyHex

        // Percent-encoded per the spec/nak convention (relay=wss%3A%2F%2F…).
        val uri = NostrConnectURI.buildBunker(self, relays, secret)
        Output.emit(
            mapOf(
                "bunker_uri" to uri,
                "pubkey" to self,
                "relays" to relays.map { it.url },
                "secret" to secret,
            ),
        )
        System.err.println("[bunker] listening as ${self.take(8)}… on ${relays.size} relay(s); paste the bunker:// uri into `amy login`")

        val authorizer = CliAuthorizer(secret, gate)
        gate.logPolicy(SignerGate.permsOf(args))
        serve(ctx, relays, authorizer, timeoutMs)
        return 0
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
        val args = Args(rest, valueFlags = SignerGate.VALUE_FLAGS)
        val timeoutMs = args.timeoutMsOrNull()
        SignerGate.interactiveTtyError(args)?.let { return it }
        val devSelf = args.bool(DEV_TRANSPORT_SELF)
        args.rejectUnknown("perms", "trust")
        args.rejectExtraPositionals(1)
        val gate = SignerGate.fromArgs(args, "bunker")
        if (devSelf && gate.trust != null) return Output.error("bad_args", NO_TRUST_IN_DEV)
        val uri = args.positional(0, "nostrconnect-uri")
        val offer = NostrConnect.parseOffer(uri) ?: return Output.error("bad_args", "not a valid nostrconnect:// uri")
        val accountError = checkHostable(dataDir)
        if (accountError != null) return accountError

        if (offer.relays.isEmpty()) return Output.error("bad_args", "nostrconnect uri carries no relay")
        return hosting(dataDir, devSelf) { ctx ->
            if (devSelf) connectSelf(ctx, args, gate, offer, timeoutMs) else connectAccount(ctx, args, gate, uri, offer, timeoutMs)
        }
    }

    /** The app's pairing: [Nip46SignerState.connectViaNostrConnect], which acks from the transport key. */
    private suspend fun connectAccount(
        ctx: Context,
        args: Args,
        gate: SignerGate,
        uri: String,
        offer: NostrConnect.Offer,
        timeoutMs: Long?,
    ): Int {
        val state = ctx.account().nip46Signer
        ctx.nip46Consent.gate = gate
        try {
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
                ),
            )
            System.err.println("[bunker] acked nostrconnect from ${offer.clientPubkey.take(8)}…; now servicing requests")
            offer.perms?.let { System.err.println("[bunker] client requested perms: $it") }
            gate.logPolicy(SignerGate.permsOf(args))
            serveUntil(state, timeoutMs)
            return 0
        } finally {
            state.setEnabled(false)
            ctx.nip46Consent.gate = null
        }
    }

    /** `--dev-transport-self`: ack from the account key and serve on the offer's relays, nothing kept. */
    private suspend fun connectSelf(
        ctx: Context,
        args: Args,
        gate: SignerGate,
        offer: NostrConnect.Offer,
        timeoutMs: Long?,
    ): Int {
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
            ),
        )
        System.err.println("[bunker] acked nostrconnect from ${offer.clientPubkey.take(8)}…; now servicing requests")
        // Surface what the client asked for; whether it's honored depends on this bunker's own
        // --perms/--interactive gate (below), not on the client's self-declared `perms`.
        offer.perms?.let { System.err.println("[bunker] client requested perms: $it") }

        val authorizer = CliAuthorizer(offer.secret, gate, known = setOf(offer.clientPubkey))
        gate.logPolicy(SignerGate.permsOf(args))
        serve(ctx, offer.relays, authorizer, timeoutMs)
        return 0
    }

    /** Logs each request [state] serves until the timeout, or forever (until interrupted) without one. */
    private suspend fun serveUntil(
        state: Nip46SignerState,
        timeoutMs: Long?,
    ) {
        val log: suspend () -> Unit = {
            // Snapshots, newest first: what stands before the last one printed is new.
            var last: Nip46ActivityEntry? = null
            state.activityLog.entries.collect { entries ->
                entries.takeWhile { it !== last }.asReversed().forEach {
                    System.err.println("[bunker] ${it.method}${it.kind?.let { k -> " (kind:$k)" } ?: ""} from ${it.clientPubKey.take(8)}… → ${it.error?.let { e -> "error: $e" } ?: "ok"}")
                }
                last = entries.firstOrNull() ?: last
            }
        }
        if (timeoutMs != null) withTimeoutOrNull(timeoutMs) { log() } else log()
    }

    /** A remote-signer (bunker) account cannot itself host a bunker. */
    private fun checkHostable(dataDir: DataDir): Int? =
        if (dataDir.loadIdentityFileOrNull()?.bunker != null) {
            Output.error("bad_account", "this account signs through a remote bunker — host a bunker from a local-key account")
        } else {
            null
        }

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
