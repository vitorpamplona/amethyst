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
import com.vitorpamplona.amethyst.cli.EventsFile
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.ServeLog
import com.vitorpamplona.amethyst.cli.ServeOptions
import com.vitorpamplona.amethyst.cli.ServedRelay
import com.vitorpamplona.amethyst.cli.UserArgs
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * `amy serve`: run a Nostr relay. Embeds **geode** (the standalone Ktor relay built on quartz's
 * relay-server code), so amy serves the exact same relay implementation, including NIP-86 admin and
 * NIP-77 Negentropy.
 *
 * In memory by default; `--db FILE` keeps a SQLite store. It needs no account and never makes one:
 * the account in use is an admin when there is one, `--admin` adds more, and with neither the relay
 * runs without an admin. [ServeOptions] holds the flags and [ServedRelay] the running relay.
 */
object ServeCommand {
    val USAGE: String =
        """
        |amy serve: run a Nostr relay (embeds geode, incl. NIP-86 admin + NIP-77 Negentropy)
        |
        |  serve [--host H] [--port N] [--path P]      default ws://127.0.0.1:7447/; --port 0 picks a
        |        [--url URL]...                         free one. --url adds an address clients reach it
        |                                               at (a proxy, a .onion): sign-ins name the address
        |        [--db FILE]                            keep events in a SQLite file; default: in memory
        |                                               (macOS on Intel: a folder of files; temporary)
        |        [--state-file FILE]                    keep what admins change (bans, allow lists, name,
        |                                               roles, invite codes) across restarts. With --db it
        |                                               is FILE.state.json unless you name another
        |        [--admin USERS]                        who may run `amy admin` on it, besides the account
        |                                               in use. Works without an account: then only these
        |        [--auth | --no-auth]                   every client is asked to sign in (NIP-42) and may
        |                                               ignore it (--optional-auth and --eager-auth say
        |                                               the same); --auth
        |                                               serves only those that do, --no-auth never asks
        |        [--events FILE|-] [--no-verify]        load NDJSON events (.gz too, - is stdin) before the
        |                                               port opens; --no-verify takes unsigned ones from
        |                                               the file, never from clients
        |        [--grasp | --git-root DIR]             also a GRASP-01 git server on the same port, in a
        |                                               temporary directory or in DIR
        |        [--any-repo]                           take repositories that do not list this server
        |        [--log]                                write each request to stderr, and a status line
        |                                               when it changes. It shows what was asked, not
        |                                               the answer; a sign-in shows only its pubkey
        |        [--max-message-length N]               advertise N in NIP-11, so a test can show a
        |                                               client a relay that takes only small events
        |        [--info FILE]                          serve this NIP-11 document (JSON)
        |        [--no-search]                          keep no NIP-50 index
        |        [--membership]                         NIP-43: only members write, and admins manage roles
        |                                               and invite codes (`admin create-claim`,
        |                                               `relay-member join`). The relay's own key is kept
        |                                               beside the state file; without one it changes on
        |                                               every start
        |        [--buzz [--members USERS]]             a private Buzz workspace: only members (admins
        |                                               and --members) and NIP-OA-attested agents
        |
        |  USERS: comma-separated npub, nprofile, hex, NIP-05 or alias. Runs until interrupted.
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(rest, booleanFlags = ServeOptions.SWITCHES)
        val options = ServeOptions.read(args)
        val namedAdmins = args.listFlag("admin")
        val namedMembers = args.listFlag("members")
        if (namedMembers.isNotEmpty() && !options.buzz) throw BadArgs("--members goes with --buzz")
        args.rejectUnknown()

        val own = ownPubKey(dataDir)
        if (options.buzz && own == null && namedAdmins.isEmpty() && namedMembers.isEmpty()) {
            throw BadArgs("--buzz lets only members in, and there are none: give --admin or --members, or use an account")
        }
        val named = UserArgs.resolve(namedAdmins + namedMembers) { Context.openOrAnonymous(dataDir) }
        val admins = listOfNotNull(own).toSet() + named.take(namedAdmins.size)
        val members = admins + named.drop(namedAdmins.size)

        val log = if (options.log) ServeLog(json = Output.mode != Output.Mode.TEXT) else null
        val relay =
            try {
                ServedRelay.start(options, admins, members, log?.let { it::request }, log?.let { it::git })
            } catch (e: ServedRelay.ImportFailed) {
                return Output.error("store_error", e.message)
            }
        Runtime.getRuntime().addShutdownHook(Thread { relay.close() })

        Output.emit(startResult(options, relay, admins, members))
        val note =
            when {
                options.buzz -> " (Buzz workspace, ${members.size} members)"
                admins.isEmpty() -> " (no admin: name one with --admin)"
                else -> ""
            }
        System.err.println("[serve] relay up at ${relay.server.url}$note — Ctrl-C to stop")

        coroutineScope {
            relay.git?.let { launch { it.keepSweeping() } }
            log?.startIn(this) {
                mapOf(
                    "events" to relay.engine.store.count(Filter()),
                    "connections" to relay.server.activeSessionCount,
                    "git_repositories" to relay.git?.repositoryCount(),
                )
            }
            // Block until the process is interrupted; the shutdown hook tears down.
            awaitCancellation()
        }
    }

    /**
     * The pubkey of the account in use, read without its key: serving signs nothing, so it must not
     * ask for a passphrase. Null without an account, whose stand-in key must never become an admin.
     */
    private fun ownPubKey(dataDir: DataDir): HexKey? = if (dataDir.hasAccount) dataDir.loadIdentityFileOrNull()?.pubKeyHex else null

    private fun startResult(
        options: ServeOptions,
        relay: ServedRelay,
        admins: Set<HexKey>,
        members: Set<HexKey>,
    ): Map<String, Any?> =
        linkedMapOf(
            "listening" to relay.server.url,
            "host" to options.host,
            "port" to relay.port,
            "path" to options.path,
            "urls" to relay.addresses.all.map { it.url },
            "persistent" to (options.db != null),
            "state_file" to options.stateFile,
            "membership" to options.membership,
            "self" to relay.engine.relaySigner?.pubKey,
            "search" to options.search,
            "auth" to options.auth.label,
            "git_root" to relay.gitRoot?.path,
            "max_message_length" to options.maxMessageLength,
            "events" to relay.imported?.let(EventsFile::asResult),
            "admin_pubkeys" to admins.toList(),
            "buzz" to options.buzz,
            "members" to if (options.buzz) members.toList() else null,
        )
}
