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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.cordn.appGroupRef.CordnGroupRef
import com.vitorpamplona.cordn.client.CordnLinkInspection
import com.vitorpamplona.cordn.client.ExposureNote
import com.vitorpamplona.cordn.client.GroupExposure
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer

/**
 * `amy cordn …` — the cordn (MLS-over-an-MCP-coordinator) surface.
 *
 * Two halves. The offline half needs no coordinator: the `cordn1…` group-ref
 * codec, and the §8 metadata-exposure model. A ref is the one cordn artifact a
 * human copies by hand, and `exposure` is how a script or a person checks what
 * a coordinator would learn *before* joining anything.
 *
 * The rest drives a live coordinator, or reads what an earlier run stored: the
 * coordinators and KeyPackages in [CordnCoordinatorCommands], groups and their
 * people in [CordnGroupCommands], what is said in one in [CordnMessageCommands]
 * and [CordnPollCommands], and moving or backing it all up in
 * [CordnMigrateCommands] and [CordnBackupCommands]. They exist so the binding can be run end to end
 * against a real counterparty from a shell script, which is the only kind of
 * interop test that proves anything.
 *
 * Two shapes to know before reading the verbs:
 *
 * - **A `gid` is unique only within one coordinator** (`spec/00.md` §4), so
 *   `--coordinator` is part of a group's address and not a convenience.
 *   Omitting it works only while exactly one coordinator is remembered.
 * - **Delivery is pulled, not pushed.** A CLI invocation is a process and
 *   cannot hold a subscription, so `fetch` drains what the cursor has not seen
 *   and exits. The cursor on disk is the whole continuity mechanism between
 *   runs.
 */
object CordnCommands {
    val USAGE: String =
        """
        |cordn (MLS group chat over an MCP coordinator):
        |  offline — no coordinator needed:
        |  cordn ref encode --gid GID [--coordinator PK]  build a cordn1… group reference
        |                   [--relay URL[,URL…]]
        |  cordn ref decode REF                           read one back
        |  cordn exposure --coordinator PK                what that coordinator would learn
        |                 [--groups N] [--published]      (spec/00.md §8)
        |
        |  live — every verb below takes [--coordinator PK] [--relay URL[,URL…]],
        |  optional while exactly one coordinator is remembered. People are given as
        |  hex, npub, nprofile, name@domain or an alias. --all-coordinators asks every
        |  remembered one and prints by_coordinator:
        |  cordn coordinator discover [--relay URL[,URL…]] find announced coordinators,
        |                             [--limit N]          contacting none of them
        |  cordn coordinator add --coordinator PK --relay URL[,URL…] [--label L]
        |  cordn coordinator list                         what this account knows
        |  cordn coordinator info                         MCP initialize; every field a claim
        |  cordn coordinator relabel --coordinator PK [--label L]
        |  cordn coordinator forget --coordinator PK      local only; state is kept
        |  cordn coordinator purge --coordinator PK --yes forget it and delete its groups here
        |  cordn keypackage publish [--last-resort]       attributable (§8.4)
        |                           [--count N]
        |  cordn keypackage list                          ours on the coordinator
        |  cordn keypackage check --pubkey PK[,PK…]       who can be invited, spending nothing
        |  cordn keypackage maintain [--count N]          top the pool up to N (5), and last-resort
        |  cordn keypackage withdraw --kp-ref REF[,REF…] | --orphans | --all
        |  cordn group create --name N [--about A]        gid is ours to choose (§4)
        |                     [--gid GID] [--admin PK[,PK…]]
        |                     [--icon I] [--image URL] [--invite PK[,PK…]]
        |  cordn group list [--all-coordinators]          groups stored here, unread, newest
        |  cordn group info [--gid GID]                   metadata, members, exposure
        |                                                 share_code (?m=), confirmed proofs
        |  cordn group forget --gid GID [--goodbye T]     delete it here; stay a member
        |  cordn group edit [--gid GID] [--name N] [--about A] [--icon I] [--image URL]
        |                   [--add-admin PK[,PK…]] [--remove-admin PK[,PK…]]
        |  cordn group remove-member --pubkey PK [--gid GID] --yes
        |  cordn invite --pubkey PK[,PK…] [--gid GID] [--kp-ref REF]
        |  cordn request --gid GID | --ref cordn1…        ask to join (§8.1); a ref goes to
        |                [--kp-ref REF]                   its own coordinator
        |  cordn requests list [--all-coordinators]       who is asking
        |  cordn requests accept --pubkey PK | --all      an admin; any member when the
        |  cordn requests decline --pubkey PK | --all     group names none (§5.3)
        |  cordn welcomes [--all-coordinators]            open invitations, joining none
        |  cordn join --gid GID | --all                   accept one
        |  cordn decline --gid GID | --all                refuse and retire it
        |  cordn send --text "…" [--gid GID]              a kind-9 chat message
        |             [--reply-to ID] [--react-to ID] [--edit ID] [--delete ID]
        |             [--pin ID] [--unpin ID]
        |             [--to-author PK [--to-kind N]]     only for a message not stored here
        |             [--kind N --tags JSON]             any envelope as given
        |             [--attach FILE[,FILE…] --blossom URL]  encrypted attachments (imeta)
        |             [--keep-metadata]                  keep a photo's EXIF (stripped if not)
        |             [--alt T] [--dim WxH] [--blurhash B] [--duration-ms N]
        |             [--emoji-media NAME]               the one attachment as :NAME:'s picture
        |  cordn fetch [--all-coordinators]               drain the stream and print it
        |  cordn watch [--timeout SECS]                   hold a live subscription (15)
        |  cordn live [--gid GID] [--online] [--typing]   say online / typing for --hold MS
        |             [--hold MS]                         (then offline / stop), print who
        |                                                 else was online or typing
        |  cordn messages [--gid GID] [--limit N]         a room as it looks now, from what is
        |                 [--since CURSOR] [--unread]     stored here; --raw: every envelope
        |                 [--raw]                         as it was sent
        |  cordn read [--gid GID] [--cursor N] | --all    mark read
        |  cordn media get --id MSG --out PATH            download and decrypt an attachment
        |                  [--index N] [--gid GID]
        |  cordn poll create --question Q --options A,B[,C…] [--multiple] [--ends WHEN]
        |  cordn poll show --id POLL                      options and votes
        |  cordn vote --id POLL --option ID[,ID…]         replaces your earlier vote
        |  cordn calendar list [--gid GID]                events and who is going
        |  cordn rsvp --id EVENT --status accepted|tentative|declined
        |
        |  one file, nothing uploaded, this home keeps working:
        |  cordn backup export --out FILE --password-file FILE|- [--force]
        |  cordn backup import FILE --password-file FILE|- --yes   replaces what is here;
        |                                                 only when the original home is gone
        |
        |  moving to another device:
        |  cordn migrate export --relay URL[,URL…]        hand this home's groups over;
        |                       --server URL[,URL…]       stands it down (handed_off)
        |  cordn migrate import --code cordndev1…         adopt them, replacing what is here
        |  cordn migrate status                           whether this home was handed over
        |  cordn migrate resume                           take this home back, only if the
        |                                                 other device never imported
        |
        |Errors worth branching on: coordinator (it refused or did not answer), not_admin,
        |no_key_package, behind, commit_lost (run it again), commit_unconfirmed (fetch
        |before trying again), handed_off.
        |
        |A group ref is a locator, not an invitation: holding one lets you ASK to
        |join, it does not make you a member. Relays say where to reach the
        |coordinator and are meaningless without --coordinator.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "cordn",
            tail,
            "cordn <coordinator|keypackage|group|invite|request|requests|welcomes|join|decline|send|fetch|watch|live|messages|read|media|poll|vote|calendar|rsvp|backup|migrate|ref|exposure>",
            help = USAGE,
            routes =
                mapOf(
                    "ref" to { rest -> ref(rest) },
                    "exposure" to { rest -> exposure(rest) },
                    "coordinator" to { rest -> CordnCoordinatorCommands.coordinator(dataDir, rest) },
                    "keypackage" to { rest -> CordnCoordinatorCommands.keyPackage(dataDir, rest) },
                    "migrate" to { rest -> CordnMigrateCommands.migrate(dataDir, rest) },
                    "group" to { rest -> CordnGroupCommands.group(dataDir, rest) },
                    "invite" to { rest -> CordnGroupCommands.invite(dataDir, rest) },
                    "request" to { rest -> CordnGroupCommands.request(dataDir, rest) },
                    "requests" to { rest -> CordnGroupCommands.requests(dataDir, rest) },
                    "welcomes" to { rest -> CordnGroupCommands.welcomes(dataDir, rest) },
                    "join" to { rest -> CordnGroupCommands.join(dataDir, rest) },
                    "decline" to { rest -> CordnGroupCommands.decline(dataDir, rest) },
                    "send" to { rest -> CordnMessageCommands.send(dataDir, rest) },
                    "fetch" to { rest -> CordnMessageCommands.fetch(dataDir, rest) },
                    "watch" to { rest -> CordnMessageCommands.watch(dataDir, rest) },
                    "live" to { rest -> CordnLiveCommands.live(dataDir, rest) },
                    "messages" to { rest -> CordnMessageCommands.messages(dataDir, rest) },
                    "read" to { rest -> CordnMessageCommands.read(dataDir, rest) },
                    "media" to { rest -> CordnMessageCommands.media(dataDir, rest) },
                    "poll" to { rest -> CordnPollCommands.poll(dataDir, rest) },
                    "vote" to { rest -> CordnPollCommands.vote(dataDir, rest) },
                    "calendar" to { rest -> CordnPollCommands.calendar(dataDir, rest) },
                    "rsvp" to { rest -> CordnPollCommands.rsvp(dataDir, rest) },
                    "backup" to { rest -> CordnBackupCommands.backup(dataDir, rest) },
                ),
        )

    private suspend fun ref(tail: Array<String>): Int =
        route(
            "cordn ref",
            tail,
            "cordn ref <encode|decode>",
            help = USAGE,
            routes =
                mapOf(
                    "encode" to { rest -> encode(rest) },
                    "decode" to { rest -> decode(rest) },
                ),
        )

    private fun encode(tail: Array<String>): Int {
        val args = Args(tail)
        val gid = args.flag("gid") ?: return Output.error("bad_args", "cordn ref encode needs --gid")
        val coordinator = args.flag("coordinator")
        // The flag map collapses repeats, so several relays arrive comma-separated.
        val relays =
            args
                .valueFlag("relay")
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        args.rejectUnknown()

        val normalized =
            relays.map { url ->
                RelayUrlNormalizer.normalizeOrNull(url)
                    ?: return Output.error("bad_args", "not a relay URL: $url")
            }

        val ref =
            try {
                CordnGroupRef(gid, coordinator, normalized.map { it.url })
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_args", e.message ?: "invalid group reference")
            }

        Output.emit(
            mapOf(
                "ref" to ref.encode(),
                "gid" to ref.gid,
                "coordinator" to ref.coordinatorPubKey,
                "relays" to ref.relays,
            ),
        )
        return 0
    }

    private fun decode(tail: Array<String>): Int {
        val args = Args(tail)
        val encoded = args.positional.firstOrNull() ?: return Output.error("bad_args", "cordn ref decode needs a cordn1… reference")
        args.rejectUnknown()

        // A bare ref, a share code with `?m=`, or a Staircase link: the metadata rides along.
        val inspection = CordnLinkInspection.of(encoded)
        val valid =
            when (inspection) {
                is CordnLinkInspection.Invalid -> return Output.error("bad_ref", inspection.reason)
                is CordnLinkInspection.Valid -> inspection
            }
        val ref = valid.ref

        Output.emit(
            mapOf(
                "name" to valid.metadata?.name,
                "icon" to valid.metadata?.icon,
                "gid" to ref.gid,
                "coordinator" to ref.coordinatorPubKey,
                "relays" to ref.relays,
                // A ref carrying no coordinator is legal (spec §2) and means the
                // recipient must already know who serves this group.
                "reachable" to (ref.coordinatorPubKey != null && ref.relays.isNotEmpty()),
            ),
        )
        return 0
    }

    private fun exposure(tail: Array<String>): Int {
        val args = Args(tail)
        val coordinator = args.flag("coordinator") ?: return Output.error("bad_args", "cordn exposure needs --coordinator")
        val groups = args.flag("groups")?.toIntOrNull() ?: 1
        val published = "published" in args.booleans
        val fromLink = "from-link" in args.booleans
        args.rejectUnknown("published", "from-link")

        if (groups < 1) return Output.error("bad_args", "--groups must be at least 1")

        val exposure =
            GroupExposure(
                coordinator = coordinator,
                linkedGroupCount = groups,
                joinedFromShareLink = fromLink,
                publishedKeyPackage = published,
                // Our transport pins CEP-4 encryption to REQUIRED and fails
                // closed (§8.6), so this is a property of the client, not a
                // setting a coordinator can talk us out of.
                encryptionPinned = true,
            )

        Output.emit(
            mapOf(
                "coordinator" to coordinator,
                "content" to exposure.content.name,
                "membership" to exposure.membership.name,
                "messaging" to exposure.messaging.name,
                "linked_groups" to exposure.linkedGroupCount,
                // Every cordn coordinator today; kept as a field so the JSON shape holds.
                "differs_from_marmot" to true,
                "notes" to exposure.notes().map { it.name to describe(it) }.toMap(),
            ),
        )
        return 0
    }

    /** One line per note, for the human-readable half of the dual output. */
    private fun describe(note: ExposureNote): String =
        when (note) {
            ExposureNote.MEMBERSHIP_IS_IDENTIFIED -> {
                "admission names real npubs on both ends, so the coordinator sees who is in this group"
            }

            ExposureNote.GROUPS_LINKED_BY_SESSION -> {
                "one throwaway key posts and fetches for every group you have here, linking them to each other"
            }

            ExposureNote.SINGLE_OPERATOR_HOLDS_HISTORY -> {
                "one operator holds the complete ordered history of every group it serves"
            }

            ExposureNote.PUBLICATION_IS_A_SIGNED_RECORD -> {
                "your published KeyPackage is a signed, re-servable record that this account uses cordn"
            }

            ExposureNote.MESSAGE_SIZES_UNPADDED -> {
                "sealed payloads are not padded, so message sizes are visible"
            }

            ExposureNote.ENCRYPTION_NOT_PINNED -> {
                "BUG: this client is not pinning transport encryption; report it"
            }
        }
}
