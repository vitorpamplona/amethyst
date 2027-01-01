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
import com.vitorpamplona.marmot.client.MarmotInvitation

/**
 * The chats other accounts invited this account to, as the apps ask about them: `group invites`,
 * `group accept`, `group decline`. Each calls the app's commons action
 * (`AccountMarmotActions.acceptMarmotInvitation` / `declineMarmotInvitation`), so a linked device
 * hears the decision as it does from the app.
 */
object GroupInvitationCommands {
    /** `group invites [--all]`: the pending invitations; `--all` adds the answered ones. */
    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val all = args.bool("all")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ctx.syncIncoming()
            val manager = ctx.marmot
            manager.restoreInvitations()
            val rows =
                manager.invitations.value.values
                    .filter { all || it.isPending }
                    .sortedByDescending { it.receivedAt }
                    .map { row(it) }
            Output.emit(mapOf("invitations" to rows))
            return 0
        }
    }

    /** `group accept GID`: stops the chat asking, here and on the account's linked devices. */
    suspend fun accept(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(1, "group accept <gid>")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(given[0])
            val invitation = ctx.marmot.invitation(gid) ?: return Output.error("not_invited", "no invitation to group $gid")
            if (!invitation.isPending) return Output.error("not_pending", "the invitation to group $gid was already accepted")
            ctx.account().marmot.acceptMarmotInvitation(gid)
            val devices = ctx.marmotDevices
            Output.emit(
                row(ctx.marmot.invitation(gid) ?: invitation) +
                    mapOf("shared_with_devices" to (devices != null && devices.state.value.linked)),
            )
            return 0
        }
    }

    /** `group decline GID`: leaves the chat; with linked devices, the account's other copies leave too. */
    suspend fun decline(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(1, "group decline <gid>")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(given[0])
            val invitation = ctx.marmot.invitation(gid) ?: return Output.error("not_invited", "no invitation to group $gid")
            if (!invitation.isPending) return Output.error("not_pending", "the invitation to group $gid was already accepted: use group leave")
            // Declining is leaving, which signs a SelfRemove: a read-only login would change nothing.
            if (!ctx.signer.isWriteable()) return Output.error("read_only", "this account can't sign (npub-only login): it cannot decline")
            val targets = ctx.marmotGroupRelays(gid).ifEmpty { ctx.outboxRelays() }
            ctx.account().marmot.declineMarmotInvitation(gid, targets) { event, relays -> ctx.publish(event, relays) }
            Output.emit(mapOf("group_id" to gid, "state" to "declined", "member" to ctx.marmot.isMember(gid)))
            return 0
        }
    }

    private fun row(inv: MarmotInvitation): Map<String, Any?> =
        mapOf(
            "group_id" to inv.nostrGroupId,
            "inviter" to inv.inviter,
            "state" to inv.state.name.lowercase(),
            "accepted_on_other_device" to inv.acceptedOnOtherDevice,
            "received_at" to inv.receivedAt,
            "welcome_id" to inv.welcomeId,
        )
}
