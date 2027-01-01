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
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupUpgrades
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay

/**
 * `amy marmot group upgrade|upgrade-status GID`: moving a classical (`0x0001`) chat to the
 * post-quantum suite (`0x0020`) with Marmot's group ReInit (`features/group-reinit.md`), the same
 * [MarmotGroupUpgrades] the app's timer runs. Members need no verb: their sync answers the
 * KeyPackage request and follows the successor's Welcome.
 */
object GroupUpgradeCommands {
    /**
     * `marmot group upgrade GID [--wait SECS]`: one step as the group's admin (ask for offers, commit
     * the ReInit once every member offered, create the successor and send its Welcomes), repeated
     * with a sync between steps until there is a successor or `--wait` runs out (exit 124, the
     * status on stderr). Without `--wait`, one step, exit 0 whether or not it made the successor.
     */
    suspend fun upgrade(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val raw = args.positional(0, "gid")
        val waitSecs = args.longFlag("wait", 0, min = 0)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(raw)
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            val deadline = TimeUtils.now() + waitSecs
            val account = ctx.account()
            var successor: String?
            while (true) {
                successor =
                    try {
                        account.marmot.stepGroupUpgrade(gid)
                    } catch (e: IllegalStateException) {
                        return Output.error("upgrade_blocked", e.message, status(MarmotGroupUpgrades.status(ctx.marmot, gid)))
                    }
                if (successor != null || TimeUtils.now() >= deadline) break
                delay(STEP_PAUSE_MS)
                ctx.syncIncoming()
            }
            val reached = status(MarmotGroupUpgrades.status(ctx.marmot, gid))
            // `--wait` ran out with no successor: the amy contract's await timeout, not a success.
            if (successor == null && waitSecs > 0) {
                return Output.error("timeout", "no successor group after $waitSecs s", reached)
            }
            Output.emit(reached)
            return 0
        }
    }

    /** `marmot group upgrade-status GID`: where an upgrade of the group stands on this device. */
    suspend fun status(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val raw = args.positional(0, "gid")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(raw)
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            Output.emit(status(MarmotGroupUpgrades.status(ctx.marmot, gid)))
            return 0
        }
    }

    private fun status(s: MarmotGroupUpgrades.Status): Map<String, Any?> =
        mapOf(
            "group_id" to s.nostrGroupId,
            "blocker" to s.blocker,
            "phase" to s.phase,
            "target_ciphersuite" to s.targetCiphersuite?.let { "0x" + it.toString(16).padStart(4, '0') },
            "offers" to s.offers,
            "missing_leaves" to s.missingLeaves,
            "reinitialized" to s.reInitialized,
            "successor_group_id" to s.successor,
            "predecessor_group_id" to s.predecessor,
            "pending_welcomes" to s.pendingWelcomes,
        )

    private const val STEP_PAUSE_MS = 2_000L
}
