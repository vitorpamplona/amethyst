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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.SignerRunLock
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46ConnectedApp
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrOpDecision
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy bunker apps|forget|trust|allow|deny|reset|rotate|uri`: the clients paired with the account's
 * bunker and what each may do, the app's Connected Apps screens for NIP-46. Everything is kept in the
 * account's permission ledger; `amy bunker` serves by it (see [SignerGateConsent] for which runs).
 */
object BunkerAppCommands {
    val USAGE_LINES: String =
        """
        |  bunker apps                      the paired clients: trust, overrides, relays, last use
        |  bunker forget CLIENT             unpair one. It can pair again with the secret it saved,
        |                                    and only an --interactive bunker asks first:
        |                                    `bunker renew-secret` keeps it out
        |  bunker trust CLIENT LEVEL        full|reasonable|paranoid; what `bunker --trust` runs by
        |  bunker allow CLIENT OP[,OP…] [--for SECS]   OP: sign_event:1, encrypt, decrypt, decrypt:USER.
        |  bunker deny CLIENT OP[,OP…]      An allow counts under --trust; a deny in every run
        |  bunker reset CLIENT [OP[,OP…]]   drop the overrides, back to the trust level
        |  bunker uri [--relay URL[,URL…]]  print the bunker:// address without serving
        |  bunker renew-secret --yes        new pairing secret, same address: paired clients stay,
        |                                    copies of the old link nobody used yet stop working
        |  bunker rotate --yes              new address and secret: every client loses the old one
        |                                    CLIENT: npub, hex, or a hex prefix from `bunker apps`
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        route(
            "bunker",
            rest,
            "bunker <apps|forget|trust|allow|deny|reset|uri|renew-secret|rotate|connect> (or flags alone, to serve)",
            help = BunkerCommand.USAGE,
            routes =
                mapOf(
                    "connect" to { _ -> error("handled by BunkerCommand") },
                    "apps" to { r -> apps(dataDir, r) },
                    "forget" to { r -> forget(dataDir, r) },
                    "trust" to { r -> trust(dataDir, r) },
                    "allow" to { r -> allow(dataDir, r) },
                    "deny" to { r -> deny(dataDir, r) },
                    "reset" to { r -> reset(dataDir, r) },
                    "uri" to { r -> uri(dataDir, r) },
                    "renew-secret" to { r -> renewSecret(dataDir, r) },
                    "rotate" to { r -> rotate(dataDir, r) },
                ),
        )

    private suspend fun apps(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return withState(dataDir) { state, _ ->
            val apps = pairedApps(state).map { describe(state, it) }
            Output.emit(mapOf("count" to apps.size, "apps" to apps))
            0
        }
    }

    private suspend fun forget(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val client = args.positional(0, "client")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return edit(dataDir) { state, _ ->
            val app = resolve(state, client)
            state.forgetClient(app.clientPubKey)
            Output.emit(
                mapOf(
                    "forgotten" to app.clientPubKey,
                    "npub" to NPub.create(app.clientPubKey),
                    "name" to app.info?.name,
                    // The secret may have been given to other apps too, so it stays.
                    "can_pair_again" to true,
                    "note" to "it can pair again with the pairing secret it has, and only an --interactive bunker asks first; `amy bunker renew-secret --yes` keeps it out, and paired clients stay",
                ),
            )
            0
        }
    }

    private suspend fun trust(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val client = args.positional(0, "client")
        val level = SignerGate.trustLevel(args.positional(1, "level (${SignerGate.TRUST_LEVELS})"))
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return edit(dataDir) { state, _ ->
            val app = resolve(state, client)
            state.ledger.setPolicy(app.coordinate, level)
            emitApp(state, app)
        }
    }

    private suspend fun allow(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, valueFlags = setOf("for"))
        val seconds = args.flag("for")?.let { it.toLongOrNull()?.takeIf { s -> s > 0 } ?: throw IllegalArgumentException("--for expects a number of seconds, got '$it'") }
        return decide(dataDir, args, NostrOpDecision.ALLOW, seconds)
    }

    private suspend fun deny(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = decide(dataDir, Args(rest), NostrOpDecision.DENY, null)

    private suspend fun decide(
        dataDir: DataDir,
        args: Args,
        decision: NostrOpDecision,
        seconds: Long?,
    ): Int {
        val client = args.positional(0, "client")
        val ops = parseOps(args.positional(1, "op (such as sign_event:1)"))
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return edit(dataDir) { state, _ ->
            val app = resolve(state, client)
            for (op in ops) {
                // An expiry left by an earlier timed allow would end this one too.
                state.ledger.revokeOpDecision(app.coordinate, op)
                if (seconds != null) {
                    state.ledger.setTimedOpDecision(app.coordinate, op, decision, TimeUtils.now() + seconds)
                } else {
                    state.ledger.setOpDecision(app.coordinate, op, decision)
                }
            }
            emitApp(state, app)
        }
    }

    private suspend fun reset(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val client = args.positional(0, "client")
        val ops = args.positionalOrNull(1)?.let { parseOps(it) }
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return edit(dataDir) { state, _ ->
            val app = resolve(state, client)
            val dropped =
                ops ?: state.ledger.store
                    .allOpDecisions(app.coordinate)
                    .keys
                    .mapNotNull { NostrSignerOp.fromKey(it) }
            dropped.forEach { state.ledger.revokeOpDecision(app.coordinate, it) }
            emitApp(state, app)
        }
    }

    private suspend fun uri(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val _ = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return withState(dataDir) { state, ctx ->
            state.listenOn(BunkerCommand.bunkerRelays(ctx, args))
            emitUri(state)
        }
    }

    private suspend fun renewSecret(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val _ = RawEventSupport.relayFlag(args)
        val yes = args.bool("yes")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (!yes) return Output.error("needs_confirmation", "copies of the current address that no client has used yet stop working (paired clients stay); pass --yes")
        return edit(dataDir) { state, ctx ->
            state.listenOn(BunkerCommand.bunkerRelays(ctx, args))
            val _ = state.regenerateSecret()
            emitUri(state)
        }
    }

    private suspend fun rotate(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val _ = RawEventSupport.relayFlag(args)
        val yes = args.bool("yes")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (!yes) return Output.error("needs_confirmation", "every paired client loses the old address and must be given the new one; pass --yes")
        return edit(dataDir) { state, ctx ->
            state.listenOn(BunkerCommand.bunkerRelays(ctx, args))
            val _ = state.rotateAddress()
            emitUri(state)
        }
    }

    private fun emitUri(state: Nip46SignerState): Int {
        Output.emit(mapOf("bunker_uri" to state.bunkerUri(), "pubkey" to state.signer.pubKey))
        return 0
    }

    private suspend fun emitApp(
        state: Nip46SignerState,
        app: Nip46ConnectedApp,
    ): Int {
        Output.emit(describe(state, pairedApps(state).first { it.coordinate == app.coordinate }))
        return 0
    }

    private suspend fun describe(
        state: Nip46SignerState,
        app: Nip46ConnectedApp,
    ): Map<String, Any?> {
        val now = TimeUtils.now()
        val store = state.ledger.store
        val overrides =
            store.allOpDecisions(app.coordinate).mapNotNull { (key, decision) ->
                val op = NostrSignerOp.fromKey(key) ?: return@mapNotNull null
                val expiresAt = store.loadOpExpiry(app.coordinate, op)
                if (expiresAt != null && expiresAt < now) return@mapNotNull null
                mapOf("op" to opName(op), "decision" to decision.name.lowercase(), "expires_at" to expiresAt)
            }
        return mapOf(
            "client" to app.clientPubKey,
            "npub" to NPub.create(app.clientPubKey),
            "name" to app.info?.name,
            "url" to app.info?.url,
            "trust" to SignerGate.levelName(app.policy),
            "overrides" to overrides,
            "relays" to app.info?.relays.orEmpty(),
            "last_used" to app.lastUsedSeconds,
        )
    }

    private suspend fun pairedApps(state: Nip46SignerState) = Nip46ConnectedApp.allOf(state.signer.pubKey, state.ledger.store, state.clientStore)

    /** The paired client [input] names: its key, or a prefix of the hex that fits only one. */
    private suspend fun resolve(
        state: Nip46SignerState,
        input: String,
    ): Nip46ConnectedApp {
        val apps = pairedApps(state)
        val prefix = input.trim().removeSuffix("…").lowercase()
        // A short hex decodes too, as itself: only a whole key is one.
        val key = decodePublicKeyAsHexOrNull(input.trim())?.takeIf { it.length == 64 }
        val found = if (key != null) apps.filter { it.clientPubKey == key } else apps.filter { prefix.length >= MIN_PREFIX && it.clientPubKey.startsWith(prefix) }
        return when (found.size) {
            1 -> found.first()
            0 -> throw CliFailure("not_found", "no paired client '$input'; see `amy bunker apps`")
            else -> throw CliFailure("ambiguous", "'$input' fits ${found.size} paired clients; give more of the key")
        }
    }

    /** `sign_event:1,encrypt,decrypt:npub1…` as ops; anything else is refused. */
    internal fun parseOps(raw: String): List<NostrSignerOp> =
        raw.split(',').map { token ->
            val name = token.trim()
            if (name.startsWith("decrypt:")) {
                val user = decodePublicKeyAsHexOrNull(name.removePrefix("decrypt:"))?.takeIf { it.length == 64 } ?: throw IllegalArgumentException("decrypt:USER expects an npub or hex key, got '$name'")
                NostrSignerOp.DecryptFrom(user)
            } else {
                Nip46PermissionAuthorizer.parsePerms(name).singleOrNull()
                    ?: throw IllegalArgumentException("unknown operation '$name' (sign_event:KIND, encrypt, decrypt, decrypt:USER)")
            }
        }

    private fun opName(op: NostrSignerOp): String = if (op is NostrSignerOp.SignKind) "sign_event:${op.kind}" else op.key

    private suspend fun withState(
        dataDir: DataDir,
        body: suspend (Nip46SignerState, Context) -> Int,
    ): Int =
        Context.open(dataDir).use { ctx ->
            if (!ctx.identity.hasPrivateKey) return Output.error("read_only", "a bunker needs a local private key, which this account doesn't have")
            ctx.prepare()
            body(ctx.account().nip46Signer, ctx)
        }

    /** [withState] for a change, refused while the bunker runs. */
    private suspend fun edit(
        dataDir: DataDir,
        body: suspend (Nip46SignerState, Context) -> Int,
    ): Int =
        if (dataDir.identityExists()) {
            SignerRunLock.editing(dataDir.bunkerLockFile, "amy bunker").use { withState(dataDir, body) }
        } else {
            withState(dataDir, body)
        }

    private const val MIN_PREFIX = 6
}
