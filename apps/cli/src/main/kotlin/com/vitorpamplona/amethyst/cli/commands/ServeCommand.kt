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
import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.geode.RelayInfo
import com.vitorpamplona.geode.config.RuntimeConfig
import com.vitorpamplona.geode.config.RuntimeConfigData
import com.vitorpamplona.geode.grasp.GraspGitHost
import com.vitorpamplona.quartz.buzz.relay.BuzzMembershipPolicy
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.VerifyPolicy
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation.RelayInformationLimitation
import kotlinx.coroutines.awaitCancellation
import java.io.File

/**
 * `amy serve [--host H] [--port N] [--path P] [--db FILE] [--admin NPUBS]` —
 * run a Nostr relay (nak's `serve`). Embeds **geode** (the standalone Ktor
 * relay built on quartz's relay-server code), so amy serves the exact same
 * relay implementation, including NIP-86 admin and NIP-77 Negentropy.
 *
 * In-memory by default (ephemeral, like nak serve); pass `--db FILE` for a
 * persistent SQLite store. The account's own pubkey is always an admin so
 * `amy admin ws://host:port …` works against it out of the box; `--admin`
 * adds more (comma-separated npub/hex). Blocks until interrupted.
 */
object ServeCommand {
    val USAGE: String =
        """
        |amy serve — run a Nostr relay (embeds geode, incl. NIP-86 admin + NIP-77 Negentropy)
        |
        |  serve [--host H] [--port N] [--path P]      in-memory by default (ephemeral); --db FILE
        |        [--db FILE] [--admin NPUBS]            for a persistent SQLite store. The account's
        |        [--buzz [--members NPUBS]]             pubkey is always an admin; --admin adds more
        |        [--git-root DIR]                       also a dev GRASP server: git smart HTTP for
        |        [--max-message-length N]               announced repositories on the relay's port
        |                                               (comma-separated npub/hex). Blocks until
        |                                               interrupted. Defaults: 127.0.0.1:7447/
        |
        |  --max-message-length advertises N as NIP-11 limitation.max_message_length, so a test
        |  can show a client a relay that takes only small events.
        |
        |  --buzz turns this into a private Buzz workspace relay (NIP-42 required; only members
        |  and NIP-OA-attested agents may read/write). Members = admins + --members.
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        val args = Args(rest)
        val host = args.flag("host") ?: "127.0.0.1"
        val port = args.intFlag("port", 7447)
        val path = args.flag("path") ?: "/"
        val dbFile = args.flag("db")
        // A dev GRASP server: git smart HTTP for announced repositories, on the relay's port.
        val gitRoot = args.flag("git-root")
        val maxMessageLength =
            args.flag("max-message-length")?.let {
                it.toIntOrNull()?.takeIf { n -> n > 0 } ?: return Output.error("bad_args", "--max-message-length takes a positive number of bytes")
            }

        fun csv(name: String) =
            args
                .flag(name)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        val extraAdmins = csv("admin")
        val buzz = args.bool("buzz")
        val extraMembers = csv("members")
        args.rejectUnknown()

        // Resolve admin + member pubkeys (self + --admin [+ --members]) up front, then drop the
        // Context — the embedded relay owns its own store and needs no account.
        val (adminPubkeys, memberPubkeys) =
            Context.open(dataDir).use { ctx ->
                val admins =
                    buildSet {
                        add(ctx.identity.pubKeyHex)
                        extraAdmins.forEach { add(ctx.requireUserHex(it)) }
                    }
                val members =
                    buildSet {
                        addAll(admins)
                        extraMembers.forEach { add(ctx.requireUserHex(it)) }
                    }
                admins to members
            }

        // 0.0.0.0 isn't routable in a NIP-42 challenge; advertise loopback.
        val advertisedHost = if (host == "0.0.0.0") "127.0.0.1" else host
        val url = "ws://$advertisedHost:$port$path".normalizeRelayUrl()

        // --buzz locks the relay to members + NIP-OA-attested agents; otherwise a vanilla relay.
        // Either way VerifyPolicy goes first: nothing else checks EVENT or AUTH signatures
        // (FullAuthPolicy and BuzzMembershipPolicy leave the AUTH signature to it), so without
        // it the relay stores forged events and takes a forged AUTH.
        val policyBuilder: () -> IRelayPolicy =
            if (buzz) {
                { VerifyPolicy + BuzzMembershipPolicy(url, memberPubkeys) }
            } else {
                { VerifyPolicy }
            }

        // The NIP-11 doc: geode's default, plus the advertised message cap when one is asked for.
        val defaultInfo = RelayInfo.default(url).document
        val info =
            if (maxMessageLength == null) {
                defaultInfo
            } else {
                defaultInfo.copy(limitation = (defaultInfo.limitation ?: RelayInformationLimitation()).copy(max_message_length = maxMessageLength))
            }
        val runtimeConfig = RuntimeConfig(file = null, seed = RuntimeConfigData(info = info))

        // In-memory is RelayEngine's default; only build a SQLite store for --db.
        val relay =
            if (dbFile != null) {
                RelayEngine(url, store = EventStore(dbName = dbFile, relay = url), runtimeConfig = runtimeConfig, policyBuilder = policyBuilder, adminPubkeys = adminPubkeys)
            } else {
                RelayEngine(url, runtimeConfig = runtimeConfig, policyBuilder = policyBuilder, adminPubkeys = adminPubkeys)
            }
        val extensions =
            gitRoot
                ?.let { dir ->
                    val root = File(dir).absoluteFile
                    if (!root.mkdirs() && !root.isDirectory) return Output.error("bad_args", "cannot create --git-root $root")
                    // The git routes sit at the server's root, whatever --path the relay takes.
                    val base = "http://$advertisedHost:$port"
                    listOf(GraspGitHost(root, relay.store, publicBase = { base }))
                }.orEmpty()
        val server = KtorRelay(relay, host = host, port = port, path = path, extensions = extensions).start()

        Runtime.getRuntime().addShutdownHook(
            Thread {
                val _ = runCatching { server.stop() }
                val _ = runCatching { relay.close() }
            },
        )

        Output.emit(
            mapOf(
                "listening" to server.url,
                "host" to host,
                "port" to port,
                "path" to path,
                "persistent" to (dbFile != null),
                "git_root" to gitRoot?.let { File(it).absolutePath },
                "max_message_length" to maxMessageLength,
                "admin_pubkeys" to adminPubkeys.toList(),
                "buzz" to buzz,
                "members" to if (buzz) memberPubkeys.toList() else null,
            ),
        )
        System.err.println("[serve] relay up at ${server.url}${if (buzz) " (Buzz workspace, ${memberPubkeys.size} members)" else ""} — Ctrl-C to stop")

        // Block until the process is interrupted; the shutdown hook tears down.
        awaitCancellation()
    }
}
