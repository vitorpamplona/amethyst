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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import java.io.File

/** Whether `amy serve` asks clients to sign in (NIP-42). */
enum class ServeAuth(
    /** The `auth` value of the start JSON. */
    val label: String,
) {
    /** Challenges every client and requires nothing. */
    OPTIONAL("optional"),

    /** Challenges every client and serves only those that sign in. */
    REQUIRED("required"),

    /** Never challenges. */
    OFF("off"),
}

/** What `amy serve` was asked for, checked as far as the flags alone can say. */
class ServeOptions(
    val host: String = "127.0.0.1",
    /** 0 lets the system pick a free one. */
    val port: Int = 7447,
    val path: String = "/",
    val db: String? = null,
    /** More addresses clients reach the relay at: a proxy's domain, a .onion. */
    val urls: List<NormalizedRelayUrl> = emptyList(),
    val auth: ServeAuth = ServeAuth.OPTIONAL,
    val maxMessageLength: Int? = null,
    val buzz: Boolean = false,
    /** NDJSON to load before the port opens, `-` for stdin. */
    val events: String? = null,
    /** Whether [events] are checked. What clients send always is. */
    val verifyEvents: Boolean = true,
    val gitRoot: String? = null,
    /** A git server that forgets: its repositories live in a directory deleted at the end. */
    val temporaryGit: Boolean = false,
    /** Take announcements of repositories that do not name this server. */
    val anyRepository: Boolean = false,
    val log: Boolean = false,
    /** Whether to keep a NIP-50 index. */
    val search: Boolean = true,
    /** A NIP-11 document to serve in place of geode's own. */
    val infoFile: String? = null,
    /** NIP-43: only members write. */
    val membership: Boolean = false,
    /** Where what NIP-86 admins change is kept; beside [db], since it is part of what that keeps. */
    val stateFile: String? = db?.let { File("$it$STATE_SUFFIX").absolutePath },
) {
    val servesGit: Boolean get() = gitRoot != null || temporaryGit

    companion object {
        const val DEFAULT_PORT = 7447
        private const val MAX_PORT = 65535
        private const val STATE_SUFFIX = ".state.json"

        /** Names `Args` must take as switches here though another verb gives them a value. */
        val SWITCHES = setOf("grasp")

        fun read(args: Args): ServeOptions {
            val port = args.intFlag("port", DEFAULT_PORT, min = 0)
            if (port > MAX_PORT) throw BadArgs("--port expects a port number (0-$MAX_PORT), got $port")
            val path = args.flag("path") ?: "/"
            if (!path.startsWith("/")) throw BadArgs("--path starts with /, got '$path'")
            val buzz = args.bool("buzz")
            val required = args.bool("auth")
            val eager = args.bool("eager-auth")
            val optional = args.bool("optional-auth")
            val off = args.bool("no-auth")
            if (required && off) throw BadArgs("--auth and --no-auth are opposites")
            if (eager && off) throw BadArgs("--eager-auth and --no-auth are opposites")
            if (optional && off) throw BadArgs("--optional-auth and --no-auth are opposites")
            if (optional && required) throw BadArgs("--auth already offers the login --optional-auth does; give one of them")
            if (buzz && (required || off)) throw BadArgs("--buzz already requires members to sign in: leave out ${if (off) "--no-auth" else "--auth"}")
            if (buzz && optional) throw BadArgs("--buzz already requires members to sign in: leave out --optional-auth")
            val membership = args.bool("membership")
            if (buzz && membership) throw BadArgs("--buzz has its own members: leave out --membership")
            val infoFile = args.flag("info")
            if (infoFile != null && !File(infoFile).canRead()) throw BadArgs("cannot read --info $infoFile")
            val db = args.flag("db")
            val gitRoot = args.flag("git-root")
            val grasp = args.bool("grasp")
            if (grasp && gitRoot != null) throw BadArgs("--grasp keeps repositories in a temporary directory and --git-root in yours: give one")
            val anyRepository = args.bool("any-repo")
            if (anyRepository && gitRoot == null && !grasp) throw BadArgs("--any-repo goes with --grasp or --git-root")
            val events = args.flag("events")
            val unverified = args.bool("no-verify")
            if (unverified && events == null) throw BadArgs("--no-verify is about the events of --events, which is missing")
            return ServeOptions(
                host = args.flag("host") ?: "127.0.0.1",
                port = port,
                path = path,
                db = db,
                urls = args.listFlag("url").map(RawEventSupport::relayUrl),
                auth =
                    when {
                        off -> ServeAuth.OFF
                        required || buzz -> ServeAuth.REQUIRED
                        else -> ServeAuth.OPTIONAL
                    },
                maxMessageLength = args.intFlagOrNull("max-message-length", min = 1),
                buzz = buzz,
                events = events,
                verifyEvents = !unverified,
                gitRoot = gitRoot,
                temporaryGit = grasp,
                anyRepository = anyRepository,
                log = args.bool("log"),
                search = !args.bool("no-search"),
                infoFile = infoFile,
                membership = membership,
                stateFile = (args.flag("state-file") ?: db?.let { "$it$STATE_SUFFIX" })?.let { File(it).absolutePath },
            )
        }
    }
}
