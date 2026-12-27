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

import com.vitorpamplona.amethyst.cli.AmyNamecoin
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.DEFAULT_ELECTRUMX_SERVERS
import com.vitorpamplona.amethyst.commons.model.nip05DnsIdentifiers.namecoin.NamecoinSettings
import com.vitorpamplona.amethyst.commons.model.preferences.NamecoinSettingsStore
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumXClient
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxServer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinBackend
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinCoreRpcConfig
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinResolveOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import java.io.File

/**
 * `amy namecoin …` — resolve `.bit` / `d/` / `id/` identifiers to a
 * Nostr pubkey via the Namecoin blockchain.
 *
 * No account and no relays. Talks directly to one or more ElectrumX
 * servers over TLS (or to your own Namecoin Core, see `settings`) to fetch the latest
 * `name_show` value for the requested name and extracts the `nostr`
 * field per the NIP-05-Namecoin parser (priority: exact local-part →
 * `_` wildcard → first valid entry; `nostr:` prefix tolerated;
 * accepts the simple-string, single-identity-object, and
 * extended-NIP-05-like `names` map forms).
 *
 * Verbs:
 *   resolve IDENTIFIER     resolve to a Nostr pubkey (+ relays)
 *   servers                list the default ElectrumX server set
 *   settings               the apps' Namecoin settings screen: on or off, your servers, the backend
 *   test                   connect to each server, as the apps' settings do, and time it
 *
 * IDENTIFIER accepts the same forms the Amethyst Android/Desktop apps
 * accept:
 *   d/example              raw `d/` Namecoin name (root `_` local-part)
 *   id/alice               raw `id/` Namecoin name (always `_`)
 *   example.bit            domain form (canonicalised to `d/example`)
 *   alice@example.bit      NIP-05-style local-part in a `.bit` domain
 *
 * Flags (resolve):
 *   --server HOST:PORT[:tcp][,…]  override the ElectrumX server list (one or
 *                          more `host:port[:tcp]` entries, same form the apps
 *                          accept; TLS by default, `:tcp` for plaintext;
 *                          default: the saved settings, else the hard-coded mainnet set the apps ship with)
 *   --timeout SECS         overall lookup timeout (default 40)
 *
 * Exit codes follow amy convention:
 *   0   success (Output.emit was called)
 *   1   Output.error was called (bad_args, network, name not found, …)
 *   2   usage error raised before the verb runs (e.g. a missing positional,
 *       thrown by Args and mapped to 2 by Main)
 *
 * The JSON shape on success (resolve):
 *   {
 *     "identifier":    "alice@example.bit",
 *     "namecoin_name": "d/example",
 *     "local_part":    "alice",
 *     "pubkey":        "<64 hex>",
 *     "relays":        ["wss://relay.damus.io/", …]
 *   }
 *
 * The JSON shape on success (servers):
 *   {
 *     "count": 7,
 *     "servers": [
 *       { "host": "electrumx.testls.space", "port": 50002, "tls": true },
 *       …
 *     ]
 *   }
 */
object NamecoinCommand {
    private val DEFAULT_TIMEOUT_SECS = 40L

    val USAGE: String =
        """
        |Namecoin (no account needed, talks to ElectrumX over TLS):
        |  namecoin resolve IDENT       resolve a Namecoin identifier (.bit, d/, id/, alice@x.bit)
        |    [--server URL[,URL]]         to a Nostr pubkey + relays via the Namecoin blockchain
        |    [--timeout SECS]             (--server: host:port[:tcp] entries; default timeout 40s)
        |  namecoin servers             print the default ElectrumX server list
        |  namecoin test                connect to each server and say how it answered
        |    [--server URL[,URL]] [--name d/NAME]   (exit 1 when none did)
        |  namecoin settings            what lookups use: `resolve`, and any USER given as name@domain.bit
        |  namecoin settings set enabled on|off
        |  namecoin settings set backend electrumx|core
        |  namecoin settings set servers HOST:PORT[:tcp][,…]|default   your own ElectrumX servers
        |  namecoin settings set core URL [--user U] [--password-file PATH]   your Namecoin Core's RPC
        |  namecoin settings set fallback-custom|fallback-default on|off      where to ask when that fails
        |  namecoin settings reset
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        route(
            name = "namecoin",
            tail = rest,
            usage = "namecoin <resolve|servers|test|settings> …",
            help = USAGE,
            routes =
                mapOf(
                    "resolve" to { tail -> resolve(dataDir, tail) },
                    "servers" to { tail -> servers(tail) },
                    "test" to { tail -> test(dataDir, tail) },
                    "settings" to { tail -> settings(dataDir, tail) },
                ),
        )

    private suspend fun <T> withNamecoin(
        dataDir: DataDir,
        block: suspend (AmyNamecoin) -> T,
    ): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        return try {
            block(AmyNamecoin(dataDir, LocalOnly.httpClientBuilder().build(), scope))
        } finally {
            scope.cancel()
        }
    }

    private suspend fun settings(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val verb = args.positionalOrNull(0) ?: "show"
        val edit: (suspend (NamecoinSettingsStore) -> Unit)? =
            when (verb) {
                "show" -> null
                "reset" -> change { store -> store.reset() }
                "set" -> settingsChange(args, args.positional(1, "setting"), args.positional(2, "value"))
                else -> throw IllegalArgumentException("namecoin settings [show|set SETTING VALUE|reset]")
            }
        args.rejectUnknown()
        args.rejectExtraPositionals(if (verb == "set") 3 else 1)
        return withNamecoin(dataDir) { namecoin ->
            namecoin.settings.loaded()
            edit?.invoke(namecoin.settings)
            // Read back, so what is printed is what was kept.
            val saved = namecoin.settings.loaded()
            Output.emit(
                mapOf(
                    "enabled" to saved.enabled,
                    "backend" to if (saved.backend == NamecoinBackend.NAMECOIN_CORE_RPC) "core" else "electrumx",
                    "servers" to saved.customServers,
                    "core_url" to saved.namecoinCoreRpc.url.ifEmpty { null },
                    "core_user" to saved.namecoinCoreRpc.username.ifEmpty { null },
                    "core_password_set" to saved.namecoinCoreRpc.password.isNotEmpty(),
                    "fallback_custom" to saved.fallbackToCustomElectrumx,
                    "fallback_default" to saved.fallbackToDefaultElectrumx,
                ),
            )
            0
        }
    }

    private fun change(block: suspend (NamecoinSettingsStore) -> Unit) = block

    private fun settingsChange(
        args: Args,
        setting: String,
        value: String,
    ): suspend (NamecoinSettingsStore) -> Unit {
        fun onOff() =
            when (value) {
                "on" -> true
                "off" -> false
                else -> throw IllegalArgumentException("$setting takes on or off")
            }
        return when (setting) {
            "enabled" -> {
                val on = onOff()
                change { store -> store.setEnabled(on) }
            }

            "backend" -> {
                val backend =
                    when (value) {
                        "electrumx" -> NamecoinBackend.ELECTRUMX
                        "core" -> NamecoinBackend.NAMECOIN_CORE_RPC
                        else -> throw IllegalArgumentException("backend takes electrumx or core")
                    }
                change { store ->
                    if (backend == NamecoinBackend.NAMECOIN_CORE_RPC && !store.current.hasUsableCoreRpc) throw CliFailure("no_core", "set its address first: namecoin settings set core URL")
                    store.setBackend(backend)
                }
            }

            "servers" -> {
                val servers = if (value == "default") emptyList() else value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                servers.firstOrNull { NamecoinSettings.parseServerString(it) == null }?.let { throw IllegalArgumentException("not a HOST:PORT[:tcp] server: $it") }
                change { store ->
                    store.current.customServers
                        .filter { it !in servers }
                        .forEach { store.removeServer(it) }
                    servers.forEach { store.addServer(it) }
                }
            }

            "core" -> {
                val user = args.flag("user").orEmpty()
                val password =
                    args.flag("password-file")?.let { path ->
                        val file = File(path)
                        require(file.isFile) { "no file at $path" }
                        file.readText().trim()
                    }
                val config = NamecoinCoreRpcConfig(url = value, username = user, password = password.orEmpty())
                require(config.isUsable) { "core takes an http:// or https:// address" }
                change { store -> store.setCoreRpcConfig(config) }
            }

            "fallback-custom" -> {
                val on = onOff()
                change { store -> store.setFallbackToCustomElectrumx(on) }
            }

            "fallback-default" -> {
                val on = onOff()
                change { store -> store.setFallbackToDefaultElectrumx(on) }
            }

            else -> {
                throw IllegalArgumentException("settings are enabled, backend, servers, core, fallback-custom and fallback-default")
            }
        }
    }

    private suspend fun test(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val serverFlag = args.flag("server")
        val asked = parseServerFlag(serverFlag)
        val name = args.flag("name")?.trim()
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        require(asked == null || asked.isNotEmpty()) { "--server: no valid host:port entries in '$serverFlag'" }
        require(name == null || name.startsWith("d/") || name.startsWith("id/")) { "--name takes a d/ or id/ name" }

        val servers = asked ?: withNamecoin(dataDir) { it.settings.loaded().toElectrumxServers() } ?: DEFAULT_ELECTRUMX_SERVERS
        val client = ElectrumXClient(socketFactory = { LocalOnly.socketFactory() })
        val results = coroutineScope { servers.map { async { client.testServer(it, name) } }.awaitAll() }
        val working = results.count { it.success }
        val fields =
            mapOf(
                "working" to working,
                "count" to results.size,
                "servers" to
                    results.map {
                        mapOf(
                            "host" to it.server.host,
                            "port" to it.server.port,
                            "tls" to it.server.useSsl,
                            "ok" to it.success,
                            "response_ms" to it.responseTimeMs,
                            "tls_version" to it.tlsVersion,
                            "cert_sha256" to it.certFingerprint,
                            "error" to it.error,
                        )
                    },
            )
        if (working == 0) return Output.error("servers_unreachable", "none of the ${results.size} servers answered", extra = fields)
        Output.emit(fields)
        return 0
    }

    private suspend fun resolve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val identifier = args.positional(0, "identifier").trim()
        if (identifier.isEmpty()) {
            return Output.error("bad_args", "namecoin resolve <identifier>")
        }
        if (!NamecoinNameResolver.isNamecoinIdentifier(identifier)) {
            return Output.error(
                "bad_args",
                "not a Namecoin identifier (expected .bit, d/, or id/): $identifier",
            )
        }

        val serverFlag = args.flag("server")
        val servers = parseServerFlag(serverFlag)
        if (servers != null && servers.isEmpty()) {
            return Output.error("bad_args", "--server: no valid host:port entries in '$serverFlag'")
        }

        val timeoutFlag = args.flag("timeout")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val timeoutSecs =
            if (timeoutFlag != null) {
                timeoutFlag.toLongOrNull()
                    ?: return Output.error("bad_args", "--timeout must be an integer (was '$timeoutFlag')")
            } else {
                DEFAULT_TIMEOUT_SECS
            }
        if (timeoutSecs <= 0) {
            return Output.error("bad_args", "--timeout must be positive (was $timeoutSecs)")
        }
        val timeoutMs = timeoutSecs * 1000

        val outcome =
            if (servers != null) {
                NamecoinNameResolver(electrumxClient = ElectrumXClient(socketFactory = { LocalOnly.socketFactory() }), lookupTimeoutMs = timeoutMs, serverListProvider = { servers }).resolveDetailed(identifier)
            } else {
                withNamecoin(dataDir) { it.resolver(timeoutMs).resolveDetailed(identifier) }
            }

        return when (outcome) {
            is NamecoinResolveOutcome.Success -> {
                val r = outcome.result
                Output.emit(
                    mapOf(
                        "identifier" to identifier,
                        "namecoin_name" to r.namecoinName,
                        "local_part" to r.localPart,
                        "pubkey" to r.pubkey,
                        "relays" to r.relays,
                    ),
                )
                0
            }

            is NamecoinResolveOutcome.NameNotFound -> {
                Output.error("not_found", "Namecoin name does not exist: ${outcome.name}")
            }

            is NamecoinResolveOutcome.NoNostrField -> {
                Output.error(
                    "no_nostr_field",
                    "Namecoin name has no Nostr field: ${outcome.name}",
                )
            }

            is NamecoinResolveOutcome.MalformedRecord -> {
                Output.error(
                    "malformed_record",
                    outcome.error,
                    extra = mapOf("namecoin_name" to outcome.name),
                )
            }

            is NamecoinResolveOutcome.ServersUnreachable -> {
                Output.error("servers_unreachable", outcome.message)
            }

            is NamecoinResolveOutcome.InvalidIdentifier -> {
                Output.error("invalid_identifier", outcome.identifier)
            }

            is NamecoinResolveOutcome.ImportFailed -> {
                Output.error(
                    "import_failed",
                    "import of ${outcome.target} failed: ${describe(outcome.cause)}",
                    extra = mapOf("namecoin_name" to outcome.name, "target" to outcome.target),
                )
            }

            is NamecoinResolveOutcome.DelegationFailed -> {
                Output.error(
                    "delegation_failed",
                    "delegation to ${outcome.target} failed: ${describe(outcome.cause)}",
                    extra = mapOf("namecoin_name" to outcome.name, "target" to outcome.target),
                )
            }

            is NamecoinResolveOutcome.CyclicReference -> {
                Output.error(
                    "cyclic_reference",
                    "references loop: ${outcome.path.joinToString(" -> ")}",
                    extra = mapOf("namecoin_name" to outcome.name),
                )
            }

            is NamecoinResolveOutcome.LookupBudgetExhausted -> {
                Output.error(
                    "lookup_budget_exhausted",
                    "references need more than ${outcome.limit} lookups",
                    extra = mapOf("namecoin_name" to outcome.name),
                )
            }

            is NamecoinResolveOutcome.DepthLimitExceeded -> {
                Output.error(
                    "depth_limit_exceeded",
                    "references nest deeper than ${outcome.limit}",
                    extra = mapOf("namecoin_name" to outcome.name),
                )
            }

            NamecoinResolveOutcome.Timeout -> {
                Output.error("timeout", "lookup timed out after ${timeoutSecs}s")
            }
        }
    }

    /** One line for the failure behind a failed import or delegation, nested ones included. */
    private fun describe(outcome: NamecoinResolveOutcome): String =
        when (outcome) {
            is NamecoinResolveOutcome.Success -> "resolved"
            is NamecoinResolveOutcome.NameNotFound -> "${outcome.name} does not exist"
            is NamecoinResolveOutcome.NoNostrField -> "${outcome.name} has no Nostr field"
            is NamecoinResolveOutcome.MalformedRecord -> "${outcome.name} is malformed: ${outcome.error}"
            is NamecoinResolveOutcome.ImportFailed -> "import of ${outcome.target} failed: ${describe(outcome.cause)}"
            is NamecoinResolveOutcome.DelegationFailed -> "delegation to ${outcome.target} failed: ${describe(outcome.cause)}"
            is NamecoinResolveOutcome.CyclicReference -> "references loop: ${outcome.path.joinToString(" -> ")}"
            is NamecoinResolveOutcome.LookupBudgetExhausted -> "more than ${outcome.limit} lookups"
            is NamecoinResolveOutcome.DepthLimitExceeded -> "nested deeper than ${outcome.limit}"
            is NamecoinResolveOutcome.ServersUnreachable -> "servers unreachable: ${outcome.message}"
            is NamecoinResolveOutcome.InvalidIdentifier -> "invalid identifier ${outcome.identifier}"
            NamecoinResolveOutcome.Timeout -> "timed out"
        }

    private fun servers(rest: Array<String>): Int {
        // No positional/flags today — but reject unknown ones so future
        // additions don't silently break.
        val args = Args(rest)
        args.rejectUnknown()
        if (args.positionalOrNull(0) != null) {
            return Output.error("bad_args", "namecoin servers takes no arguments")
        }
        Output.emit(
            mapOf(
                "count" to DEFAULT_ELECTRUMX_SERVERS.size,
                "servers" to
                    DEFAULT_ELECTRUMX_SERVERS.map { srv ->
                        mapOf(
                            "host" to srv.host,
                            "port" to srv.port,
                            "tls" to srv.useSsl,
                        )
                    },
            ),
        )
        return 0
    }

    /**
     * Parse the `--server HOST:PORT[:tcp][,…]` flag — one or more comma-separated
     * entries in the same `host:port[:tcp]` form the Android/Desktop Namecoin
     * Settings accept (TLS by default; a trailing `:tcp` selects plaintext).
     *
     * Each entry is parsed by the shared [NamecoinSettings.parseServerString], so
     * the CLI inherits the apps' exact syntax **and** their trust model — notably
     * `usePinnedTrustStore = true`, which is required for the self-signed certs the
     * Namecoin ElectrumX servers use (a hand-rolled parser that left it `false`
     * would fail the TLS handshake against those servers).
     *
     * Returns null when the flag is absent (caller falls back to the default server
     * list). Returns an empty list when the flag is present but produced zero valid
     * entries — the caller treats that as a hard `bad_args` rather than silently
     * using defaults, so a fat-fingered `--server foo:bar` is impossible to overlook.
     */
    private fun parseServerFlag(raw: String?): List<ElectrumxServer>? {
        if (raw == null) return null
        return raw
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { NamecoinSettings.parseServerString(it) }
    }
}
