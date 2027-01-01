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

import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSetting

object GroupCommands {
    val USAGE: String =
        """
        |amy marmot group — MLS group management
        |
        |  marmot group create [--name NAME]          create a group (self-only until you add someone);
        |    [--description TEXT] [--image FILE]       --image commits an encrypted avatar, uploaded to
        |    [--server URL] [--media]                  --server; --media commits a media policy from your
        |    [--invite NPUB[,NPUB]]                    Blossom servers, as the app does; --invite adds people
        |    [--disappearing-secs N]                   messages expire N seconds after they are sent
        |    [--ciphersuite ID]                        an MLS suite AMY_MARMOT_CIPHERSUITES turns on
        |    [--legacy]                                a MIP-era group only 0xF2EE-capable leaves can join
        |  marmot group list [--known|--requests]     list joined groups with unread counts and settings;
        |    [--unread]                                --requests are chats none of whose admins you follow
        |  marmot group read GID|--all                mark read, here and on your linked devices
        |  marmot group pin|mute|archive GID [on|off] this chat's settings (also marmot devices …)
        |  marmot group show GID                      print full group details
        |  marmot group members GID                   print members
        |  marmot group admins GID                    print admins
        |  marmot group add GID NPUB [NPUB...]        fetch KPs and invite
        |  marmot group rename GID NAME               commit a rename
        |  marmot group set-description GID TEXT      commit a new description (name kept; alias: describe)
        |  marmot group promote GID NPUB              add admin
        |  marmot group demote GID NPUB               remove admin
        |  marmot group set-image GID FILE            encrypt + commit a group avatar
        |    [--server URL] [--mime TYPE]              (--server uploads the ciphertext to Blossom); a
        |                                              photo's EXIF is always stripped
        |  marmot group clear-image GID               remove the group avatar
        |  marmot group download-image GID --server URL --out FILE
        |                                             fetch + decrypt the group avatar
        |  marmot group set-avatar-url GID URL        commit a plain https avatar link
        |    [--dim WxH] [--thumbhash TEXT]            (optional opaque render hints)
        |  marmot group clear-avatar-url GID          remove the https avatar link
        |  marmot group set-retention GID SECS        set disappearing messages (0 disables)
        |  marmot group pq-status GID                 required identity proofs, members' post-quantum keys
        |  marmot group require-pq GID                require the post-quantum proof 0x8011 (admin);
        |    [--drop-v2] [--force]                     --drop-v2 also stops requiring 0x8009, --force
        |                                              goes ahead though push v1 is in use
        |  marmot group upgrade GID [--wait SECS]     move a classical chat to post-quantum 0x0020 (admin, ReInit):
        |                                              one step, repeated with a sync until a successor or --wait
        |  marmot group upgrade-status GID            the upgrade's phase, missing offers, successor, predecessor
        |  marmot group remove GID NPUB               remove member
        |  marmot group leave GID                     self-remove
        |  marmot group invites [--all]               invitations waiting for an answer (--all: answered too)
        |  marmot group accept GID                    accept an invitation, here and on linked devices
        |  marmot group decline GID                   decline (leave); linked devices leave too
        |  marmot group disband GID --yes             end the group for everyone (irreversible)
        |  marmot group reset GID --yes               drop this device's out-of-sync copy, keep a
        |                                              KeyPackage out and wait for a re-invite
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "group",
            tail,
            "group <create|list|show|…>",
            mapOf(
                "create" to { rest -> GroupCreateCommand.run(dataDir, rest) },
                "list" to { rest -> GroupReadCommands.list(dataDir, rest) },
                "read" to { rest -> GroupReadCommands.read(dataDir, rest) },
                "pin" to { rest -> MarmotDevicesCommands.chatSetting(dataDir, MarmotChatSetting.PIN, rest, "group pin") },
                "mute" to { rest -> MarmotDevicesCommands.chatSetting(dataDir, MarmotChatSetting.MUTE, rest, "group mute") },
                "archive" to { rest -> MarmotDevicesCommands.chatSetting(dataDir, MarmotChatSetting.ARCHIVE, rest, "group archive") },
                "show" to { rest -> GroupReadCommands.show(dataDir, rest) },
                "members" to { rest -> GroupReadCommands.members(dataDir, rest) },
                "admins" to { rest -> GroupReadCommands.admins(dataDir, rest) },
                "add" to { rest -> GroupAddMemberCommand.run(dataDir, rest) },
                "rename" to { rest -> GroupMetadataCommands.rename(dataDir, rest) },
                "pq-status" to { rest -> MarmotPqCommands.groupStatus(dataDir, rest) },
                "upgrade" to { rest -> GroupUpgradeCommands.upgrade(dataDir, rest) },
                "upgrade-status" to { rest -> GroupUpgradeCommands.status(dataDir, rest) },
                "require-pq" to { rest -> MarmotPqCommands.requirePq(dataDir, rest) },
                "set-description" to { rest -> GroupMetadataCommands.setDescription(dataDir, rest) },
                "describe" to { rest -> GroupMetadataCommands.setDescription(dataDir, rest) },
                "promote" to { rest -> GroupMetadataCommands.promote(dataDir, rest) },
                "demote" to { rest -> GroupMetadataCommands.demote(dataDir, rest) },
                "set-image" to { rest -> GroupMetadataCommands.setImage(dataDir, rest) },
                "clear-image" to { rest -> GroupMetadataCommands.clearImage(dataDir, rest) },
                "download-image" to { rest -> GroupMetadataCommands.downloadImage(dataDir, rest) },
                "set-avatar-url" to { rest -> GroupMetadataCommands.setAvatarUrl(dataDir, rest) },
                "clear-avatar-url" to { rest -> GroupMetadataCommands.clearAvatarUrl(dataDir, rest) },
                "set-retention" to { rest -> GroupMetadataCommands.setRetention(dataDir, rest) },
                "remove" to { rest -> GroupMembershipCommands.remove(dataDir, rest) },
                "leave" to { rest -> GroupMembershipCommands.leave(dataDir, rest) },
                "invites" to { rest -> GroupInvitationCommands.list(dataDir, rest) },
                "accept" to { rest -> GroupInvitationCommands.accept(dataDir, rest) },
                "decline" to { rest -> GroupInvitationCommands.decline(dataDir, rest) },
                "disband" to { rest -> GroupMembershipCommands.disband(dataDir, rest) },
                "reset" to { rest -> MarmotResetCommand.resetGroup(dataDir, rest) },
            ),
            help = USAGE,
        )
}
