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
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy bunker clients|forget|trust|allow|deny|reset|uri|rotate`: the apps paired with the account's
 * bunker and what each may do, the app's Connected Apps screens for NIP-46, and its address. Everything
 * is kept in the account's permission ledger; `amy bunker` serves by it (see [SignerGateConsent] for
 * which runs). A running bunker does it itself ([BunkerActions]), so it holds from its next request.
 */
object BunkerAppCommands {
    val USAGE_LINES: String =
        """
        |  bunker clients                   the paired apps: trust, overrides, relays, last use
        |                                    (also `bunker apps`)
        |  bunker forget CLIENT[,…]|--all   unpair them, their overrides included. One can pair again
        |                                    with the address it saved, and only an --interactive
        |                                    bunker asks first: `bunker rotate` keeps it out
        |  bunker trust CLIENT LEVEL        full|reasonable|paranoid; what `bunker --trust` runs by
        |  bunker allow CLIENT OP[,OP…] [--for SECS]   OP: sign_event:1, encrypt, decrypt, decrypt:USER.
        |  bunker deny CLIENT OP[,OP…]      An allow counts under --trust; a deny in every run
        |  bunker reset CLIENT [OP[,OP…]]   drop the overrides, back to the trust level
        |                                    CLIENT: npub, hex, or the start of the hex
        |  bunker rotate [--address] [--relay URL[,URL…]]
        |                                   new secret (also `bunker renew-secret`), or new key and
        |                                    secret: the address handed out before pairs nobody any
        |                                    more. Paired apps stay after a new secret; after a new
        |                                    key they need the new address
        |  bunker uri                       the running bunker's address
        |  bunker uri --offline [--relay URL[,URL…]]   the address it would have, when none runs
        """.trimMargin()

    /** The handler of [name], or null when it is no verb of these. */
    fun verb(
        dataDir: DataDir,
        name: String?,
    ): (suspend (Array<String>) -> Int)? = verbs(dataDir)[name]

    private fun verbs(dataDir: DataDir): Map<String?, suspend (Array<String>) -> Int> =
        mapOf(
            "clients" to { r -> clients(dataDir, r) },
            "apps" to { r -> clients(dataDir, r) },
            "forget" to { r -> forget(dataDir, r) },
            "trust" to { r -> trust(dataDir, r) },
            "allow" to { r -> allow(dataDir, r) },
            "deny" to { r -> deny(dataDir, r) },
            "reset" to { r -> reset(dataDir, r) },
            "rotate" to { r -> rotate(dataDir, r) },
            "renew-secret" to { r -> renewSecret(dataDir, r) },
            "uri" to { r -> uri(dataDir, r) },
        )

    /** Does [method] in the running bunker, or here when none runs; [relays] are then those a printed address names. */
    private suspend fun act(
        dataDir: DataDir,
        method: String,
        params: List<String> = emptyList(),
        relays: Set<NormalizedRelayUrl>? = null,
    ): Int {
        BunkerCommand.checkHostable(dataDir)?.let { return it }
        return BunkerCommand.holdingAccount(
            dataDir,
            running = { if (relays.isNullOrEmpty()) BunkerSocket.ask(dataDir, method, params).print() else namesItsOwnRelays() },
            held = {
                Context.open(dataDir).use { ctx ->
                    if (!ctx.identity.hasPrivateKey) {
                        Output.error("read_only", "a bunker needs a local private key, which this account doesn't have")
                    } else {
                        if (relays != null) BunkerCommand.listenOn(ctx, relays, withInbox = false)
                        BunkerActions(ctx, ctx.account().nip46Signer, serving = false).handle(method, params).print()
                    }
                }
            },
        )
    }

    private fun namesItsOwnRelays() = Output.error("already_running", "a bunker of this account is running, and its address names the relays it serves: leave --relay out")

    private suspend fun clients(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).rejectUnknown()
        return act(dataDir, BunkerActions.CLIENTS)
    }

    private suspend fun forget(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val all = args.bool("all")
        val named =
            if (all) {
                emptyList()
            } else {
                args.positional
                    .flatMap { it.split(',') }
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }
        args.rejectUnknown()
        if (!all && named.isEmpty()) throw BadArgs("forget needs a client's pubkey (see `amy bunker clients`) or --all")
        val clients = named.map(BunkerRunOptions::pairedClient)
        val code = act(dataDir, if (all) BunkerActions.FORGET_ALL else BunkerActions.FORGET, clients)
        // The secret may have been given to other apps too, so it stays.
        if (code == 0) System.err.println("[bunker] whoever still has the bunker's address can pair again; `amy bunker rotate` changes its secret, and paired apps stay")
        return code
    }

    private suspend fun trust(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val client = clientArg(args)
        val level = SignerGate.trustLevel(args.positional(1, "level (${SignerGate.TRUST_LEVELS})"))
        args.rejectUnknown()
        return act(dataDir, BunkerActions.TRUST, listOf(client, SignerGate.levelName(level)))
    }

    private suspend fun allow(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val seconds = args.longFlagOrNull("for", min = 1)
        return decide(dataDir, args, BunkerActions.ALLOW, seconds)
    }

    private suspend fun deny(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        return decide(dataDir, args, BunkerActions.DENY, null)
    }

    private suspend fun decide(
        dataDir: DataDir,
        args: Args,
        decision: String,
        seconds: Long?,
    ): Int {
        val client = clientArg(args)
        val ops = parseOps(args.positional(1, "op (such as sign_event:1)"))
        args.rejectUnknown()
        val until = seconds?.let { (TimeUtils.now() + it).toString() }.orEmpty()
        return act(dataDir, BunkerActions.DECIDE, listOf(client, decision, until) + ops.map { it.key })
    }

    private suspend fun reset(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val client = clientArg(args)
        val ops = args.positionalOrNull(1)?.let(::parseOps).orEmpty()
        args.rejectUnknown()
        return act(dataDir, BunkerActions.RESET, listOf(client) + ops.map { it.key })
    }

    private suspend fun rotate(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val address = args.bool("address")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return act(dataDir, if (address) BunkerActions.ROTATE_ADDRESS else BunkerActions.ROTATE_SECRET, relays = relays)
    }

    private suspend fun renewSecret(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return act(dataDir, BunkerActions.ROTATE_SECRET, relays = relays)
    }

    private suspend fun uri(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val offline = args.bool("offline")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        if (relays.isNotEmpty() && !offline) throw BadArgs("--relay goes with --offline: a running bunker's address names the relays it serves")
        if (offline && dataDir.isOneOff) throw BadArgs("a one-off key's bunker has no address until it runs")
        if (offline) return act(dataDir, BunkerActions.URI_OFFLINE, relays = relays)
        BunkerCommand.checkHostable(dataDir)?.let { return it }
        return BunkerCommand.holdingAccount(
            dataDir,
            running = { BunkerSocket.ask(dataDir, BunkerActions.URI).print() },
            held = { Output.error("not_running", "no bunker of this account is running: start one with `amy bunker`, or add --offline for the address it would have") },
        )
    }

    private fun clientArg(args: Args) = BunkerRunOptions.pairedClient(args.positional(0, "client").trim())

    /** `sign_event:1,encrypt,decrypt:npub1…` as ops; anything else is refused. */
    internal fun parseOps(raw: String): List<NostrSignerOp> =
        raw.split(',').map { token ->
            val name = token.trim()
            if (name.startsWith("decrypt:")) {
                val user = decodePublicKeyAsHexOrNull(name.removePrefix("decrypt:"))?.takeIf { it.length == 64 } ?: throw BadArgs("decrypt:USER expects an npub or hex key")
                NostrSignerOp.DecryptFrom(user)
            } else {
                Nip46PermissionAuthorizer.parsePerms(name).singleOrNull()
                    ?: throw BadArgs("unknown operation '$name' (sign_event:KIND, encrypt, decrypt, decrypt:USER)")
            }
        }
}
