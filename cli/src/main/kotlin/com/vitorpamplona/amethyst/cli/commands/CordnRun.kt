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
import com.vitorpamplona.amethyst.cli.CordnArgException
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.cordn.client.CoordinatorConfig
import com.vitorpamplona.cordn.client.CordnGroupException
import com.vitorpamplona.cordn.client.CordnHandedOffException
import com.vitorpamplona.cordn.client.CordnSession
import com.vitorpamplona.cordn.groups.CordnGroupPolicy
import com.vitorpamplona.cordn.spec00Coordinator.CoordinatorException
import com.vitorpamplona.quartz.contextvm.transport.CvmTransportException

/**
 * The plumbing every `amy cordn` verb that touches a coordinator shares.
 *
 * Two things live here rather than in each command. The first is opening and
 * closing a session around a block, because a CLI run that forgets to close
 * leaves a relay subscription behind. The second is turning the ways a cordn
 * call fails into the CLI's error codes, which matters more than it looks: `bad_args` means the
 * caller can fix it; `coordinator` means the other end refused, did not answer or could not be
 * reached; `handed_off` means this home exported its groups and stood down; `not_admin` means the
 * group names admins and this account is not one; and a refused group change carries its own
 * reason (`no_key_package`, `behind`, `commit_lost`, `commit_unconfirmed`, …), of which
 * `commit_lost` is the one to simply run again. A script that cannot tell those apart has to
 * treat every failure as fatal.
 */
internal object CordnRun {
    /**
     * Opens a session on the coordinator [args] names, runs [block], closes.
     *
     * The session is restored from disk first, so a `gid` from a previous run
     * is already known and a cursor already positioned. That is the whole
     * continuity story for a process-per-command client: `spec/02.md` §7 calls
     * a cursor a delivery primitive, and here it is also the only thing
     * carried between invocations.
     */
    suspend fun withSession(
        dataDir: DataDir,
        args: Args,
        coordinator: suspend (Context) -> CoordinatorConfig = { it.cordn.resolve(args) },
        block: suspend (Context, CordnSessionScope) -> Int,
    ): Int =
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            try {
                val config = coordinator(ctx)
                val session = ctx.cordn.session(config)
                try {
                    block(ctx, CordnSessionScope(config, session))
                } finally {
                    ctx.cordn.close()
                }
            } catch (e: Exception) {
                val (code, message) = failure(e) ?: throw e
                Output.error(code, message)
            }
        }

    /**
     * Runs a read on one coordinator, or with `--all-coordinators` on every remembered one.
     *
     * One coordinator prints [read]'s object as it is. All of them print `by_coordinator`, one
     * object each, where a coordinator that failed has an `error` and a `message` instead of the
     * read's fields: one that is down does not hide what the others have. Exits 1 only when
     * none answered.
     */
    suspend fun read(
        dataDir: DataDir,
        args: Args,
        read: suspend (CordnSessionScope) -> Map<String, Any?>,
    ): Int {
        if (!args.bool("all-coordinators")) {
            args.rejectUnknown("coordinator", "relay")
            args.rejectExtraPositionals(0)
            return withSession(dataDir, args) { _, scope ->
                Output.emit(read(scope))
                0
            }
        }
        // Read by nobody here, so naming one as well fails as an unknown flag would.
        args.rejectUnknown()
        args.rejectExtraPositionals(0)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            try {
                val configs = ctx.cordn.coordinators()
                if (configs.isEmpty()) return@use Output.error("bad_args", "no coordinator known yet: amy cordn coordinator add --coordinator PK --relay URL")
                val rows =
                    configs.map { config ->
                        try {
                            read(CordnSessionScope(config, ctx.cordn.session(config)))
                        } catch (e: CordnHandedOffException) {
                            throw e
                        } catch (e: Exception) {
                            val (code, message) = failure(e) ?: throw e
                            mapOf("coordinator" to config.pubKey, "error" to code, "message" to message)
                        }
                    }
                Output.emit(mapOf("by_coordinator" to rows))
                if (rows.all { "error" in it }) 1 else 0
            } catch (e: CordnHandedOffException) {
                val (code, message) = failure(e)!!
                Output.error(code, message)
            } finally {
                ctx.cordn.close()
            }
        }
    }

    /** The error code and message for [e], or null when it is not a way a cordn call fails. */
    fun failure(e: Throwable): Pair<String, String>? =
        when (e) {
            is CordnArgException -> "bad_args" to (e.message ?: "bad coordinator selection")
            is CordnHandedOffException -> "handed_off" to "${e.message}. If the other device never imported it, take this home back with: amy cordn migrate resume"
            is CordnGroupException -> (if (e.reason == CordnGroupException.Reason.OTHER) "group_error" else e.reason.name.lowercase()) to (e.message ?: "the group refused it")
            is CoordinatorException, is CvmTransportException -> "coordinator" to (e.message ?: "the coordinator did not answer")
            else -> null
        }

    /**
     * Fails with `not_admin` when [gid] names admins and this account is not one.
     *
     * The library refuses the Commit as well, but only once it was built, and for an invitation
     * that is after taking one of the person's single-use KeyPackages.
     */
    fun requireAdmin(
        scope: CordnSessionScope,
        gid: String,
    ) {
        val group = scope.manager.group(gid) ?: return
        if (!CordnGroupPolicy.isLocalAdmin(group.view())) throw CliFailure("not_admin", "only an admin of $gid can add or remove people or change the group")
    }

    /** Config plus session, so a command does not have to carry both. */
    class CordnSessionScope(
        val config: CoordinatorConfig,
        val session: CordnSession,
    ) {
        val manager get() = session.manager
        val keyPackages get() = session.keyPackages
    }

    /**
     * The `gid` a command was given, or the only one we are in.
     *
     * Same rule as `--coordinator`: convenient when there is one, refuses to
     * guess when there are several. A `gid` is unique only within a
     * coordinator (`spec/00.md` §4), so a wrong guess is not a near miss.
     */
    fun gid(
        args: Args,
        scope: CordnSessionScope,
    ): String {
        val requested = args.flag("gid")
        val known = scope.manager.gids.value
        if (requested != null) {
            if (requested in known) return requested
            throw CliFailure(
                "not_found",
                scope.manager.unrestorable.value[requested]
                    ?.let { "group $requested is stored but does not open: $it" } ?: "no group $requested here",
            )
        }
        return when (known.size) {
            0 -> throw CordnArgException("not in any group on this coordinator yet")
            1 -> known.single()
            else -> throw CordnArgException("several groups here, name one with --gid: ${known.sorted().joinToString(", ")}")
        }
    }
}
