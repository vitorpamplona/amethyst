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
import com.vitorpamplona.amethyst.cli.FlagAlias
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotKeyPackageUpkeep

/**
 * `amy marmot reset [--yes]` — wipe all local Marmot state.
 *
 * Mirrors the Android "Reset Marmot State" danger-zone action. Deletes
 * every MLS group, every retained epoch secret, every persisted
 * KeyPackage bundle, every active relay subscription, and the run-state
 * since-cursors that track catch-up progress.
 *
 * Does NOT publish any SelfRemove/leave commits — the reset path is
 * specifically for recovering from corrupted or unrecoverable local
 * state where graceful teardown may be impossible.
 *
 * Requires `--yes` to execute, because the command is destructive and
 * cannot be undone. Without `--yes` the command prints the set of
 * groups that would be wiped and exits with code 2.
 */
object MarmotResetCommand {
    private val YES = mapOf("y" to FlagAlias("yes"))

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, aliases = YES)
        val confirmed = args.bool("yes")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val groupIds =
                ctx.marmot
                    .activeGroupIds()
                    .toList()
                    .sorted()

            if (!confirmed) {
                Output.emit(
                    mapOf(
                        "dry_run" to true,
                        "would_wipe_groups" to groupIds,
                        "detail" to "pass --yes to actually reset",
                    ),
                )
                return 2
            }

            ctx.marmot.resetAllState()
            ctx.state.giftWrapSince = null
            ctx.state.groupSince.clear()

            Output.emit(
                mapOf(
                    "reset" to true,
                    "wiped_groups" to groupIds,
                ),
            )
            return 0
        }
    }

    /**
     * `amy marmot group reset GID [--yes]`: drop this device's copy of one group it fell out of
     * sync with and make sure a KeyPackage is out for the admin's re-invite, the app's "Reset
     * this chat" ([MarmotKeyPackageUpkeep.resetOutOfSyncGroup], as
     * `AccountMarmotActions.resetOutOfSyncMarmotGroup`). Publishes nothing to the group. Without
     * `--yes` it prints what it would do and exits 2.
     */
    suspend fun resetGroup(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, aliases = YES)
        val confirmed = args.bool("yes")
        val (input) = args.firstPositionals(1, "group reset <group_id> [--yes]")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(input)
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            val outOfSync = ctx.marmot.isOutOfSync(gid)
            if (!confirmed) {
                Output.emit(
                    mapOf(
                        "dry_run" to true,
                        "group_id" to gid,
                        "out_of_sync" to outOfSync,
                        "detail" to "pass --yes to drop this device's copy of the group and wait for a re-invite",
                    ),
                )
                return 2
            }
            val publisher = CliKeyPackagePublisher(ctx)
            try {
                MarmotKeyPackageUpkeep.resetOutOfSyncGroup(
                    manager = ctx.marmot,
                    nostrGroupId = gid,
                    relays = { ctx.keyPackagePublishRelays() },
                    publisher = publisher,
                    afterReset = { ctx.state.groupSince.remove(gid) },
                )
            } catch (e: CliKeyPackagePublisher.Refused) {
                return e.exitCode
            }
            Output.emit(
                mapOf(
                    "reset" to true,
                    "group_id" to gid,
                    "was_out_of_sync" to outOfSync,
                    "awaiting_reinvite" to true,
                    "key_packages_published" to publisher.published.map { it.first.id },
                    // Not published: the device group has not taken their announcement yet.
                    "key_packages_held" to publisher.held.map { it.id },
                ),
            )
            return 0
        }
    }
}
