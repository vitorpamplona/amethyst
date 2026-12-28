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
import com.vitorpamplona.amethyst.commons.nip34Git.create.NewGitRepository
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip34Git.grasp.GraspServer
import com.vitorpamplona.quartz.nip34Git.grasp.UserGraspListEvent

/**
 * `amy git grasp <list|set|add|remove>` — a user's NIP-34 GRASP (Git-over-Nostr hosting)
 * server list (kind 10317). Functions like NIP-65's relay list: it declares,
 * in preference order, where PR tip branches (`refs/nostr/<pr-id>`) get pushed
 * so maintainers know where to fetch them. `ngit` and `nak git` read this to
 * pick a push host.
 */
object GitGraspCommands {
    val USAGE: String =
        """
        |amy git grasp — NIP-34 GRASP server list (kind 10317)
        |
        |  git grasp list [USER]                        list a user's grasp servers (default self)
        |  git grasp set URL[,URL] [--relay URL[,URL]]  publish your grasp server list (preference order)
        |  git grasp add URL[,URL] | remove URL[,URL]   change the list you have
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "git grasp",
            tail,
            "git grasp <list|set|add|remove>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "set" to { rest -> set(dataDir, rest) },
                "add" to { rest -> edit(dataDir, rest, adding = true) },
                "remove" to { rest -> edit(dataDir, rest, adding = false) },
            ),
            help = USAGE,
        )

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val user = args.positionalOrNull(0)
        RawEventSupport.rejectUnknown(args)
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val author = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val filter = Filter(kinds = listOf(UserGraspListEvent.KIND), authors = listOf(author), limit = 1)
            // The list is replaced whenever its owner edits it: the stored one answers only when no relay does.
            ctx.drain(RawEventSupport.queryTargets(ctx, args).associateWith { listOf(filter) })
            val event = ctx.store.query<UserGraspListEvent>(filter).maxByOrNull { it.createdAt }
            val grasps = event?.grasps().orEmpty()
            Output.emit(mapOf("pubkey" to author, "count" to grasps.size, "grasps" to grasps))
            return 0
        }
    }

    private suspend fun set(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val grasps = servers(args)
        RawEventSupport.rejectUnknown(args)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            publish(ctx, args, grasps, emptyMap())
        }
    }

    /** Adds servers to the end of the list this account has, or takes them out; `set` replaces it whole. */
    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
        adding: Boolean,
    ): Int {
        val args = Args(rest)
        val named = servers(args)
        RawEventSupport.rejectUnknown(args)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val current = (ActionSupport.newestOwn(ctx, args, Filter(kinds = listOf(UserGraspListEvent.KIND))) as? UserGraspListEvent)?.grasps().orEmpty()
            val keys = named.map(::key).toSet()
            val held = current.map(::key).toSet()
            val updated = if (adding) current + named.filter { key(it) !in held } else current.filter { key(it) !in keys }
            if (updated.size == current.size) {
                Output.emit(mapOf("changed" to false, "grasps" to current))
                return@use 0
            }
            publish(ctx, args, updated, mapOf("changed" to true))
        }
    }

    private fun servers(args: Args): List<String> {
        val servers =
            args
                .positional(0, "grasp-server-urls")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy(::key)
        if (servers.isEmpty()) throw BadArgs("expected URL[,URL], a comma-separated list of GRASP servers")
        servers.firstOrNull { !NewGitRepository.isValidGraspServer(it) }?.let { throw BadArgs("not a GRASP server: '$it'") }
        return servers
    }

    /** What makes two spellings of a server the same one. */
    private fun key(server: String): String = GraspServer.normalize(server) ?: server

    private suspend fun publish(
        ctx: Context,
        args: Args,
        grasps: List<String>,
        fields: Map<String, Any?>,
    ): Int = GitSupport.send(ctx, UserGraspListEvent.build(grasps), RawEventSupport.publishTargets(ctx, args), fields + mapOf("grasps" to grasps))
}
