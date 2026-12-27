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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.stores.ConcordInviteInboxStore
import com.vitorpamplona.amethyst.cli.stores.ConcordStore
import com.vitorpamplona.amethyst.cli.stores.StoredCommunity
import com.vitorpamplona.amethyst.cli.stores.StoredHeldRoot
import com.vitorpamplona.amethyst.cli.stores.StoredPrivateChannel
import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.amethyst.commons.actions.ConcordAdmins
import com.vitorpamplona.amethyst.commons.actions.ConcordListMerge
import com.vitorpamplona.amethyst.commons.actions.ConcordModeration
import com.vitorpamplona.amethyst.commons.actions.ConcordReceive
import com.vitorpamplona.amethyst.commons.model.ConcordDirectInviteDraft
import com.vitorpamplona.amethyst.commons.model.ConcordDirectInviteSendResult
import com.vitorpamplona.amethyst.commons.model.concord.ConcordDirectInviteInbox
import com.vitorpamplona.amethyst.commons.model.concord.ConcordDirectInviteView
import com.vitorpamplona.amethyst.commons.model.concord.ConcordRoleRules
import com.vitorpamplona.amethyst.commons.model.concord.DirectInviteAcceptPlan
import com.vitorpamplona.marmot.RecipientRelayFetcher
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityList
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListDocument
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEntry
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEvent
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListFragmentEvent
import com.vitorpamplona.quartz.concord.cord02Community.ConcordDissolution
import com.vitorpamplona.quartz.concord.cord02Community.ConcordListFragmentSet
import com.vitorpamplona.quartz.concord.cord02Community.ConcordListResidue
import com.vitorpamplona.quartz.concord.cord02Community.Guestbook
import com.vitorpamplona.quartz.concord.cord02Community.GuestbookEntry
import com.vitorpamplona.quartz.concord.cord02Community.HeldRoot
import com.vitorpamplona.quartz.concord.cord02Community.PrivateChannelKey
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelKeyring
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityResolver
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordLimits
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEdition
import com.vitorpamplona.quartz.concord.cord04Roles.nicknames.ConcordNicknames
import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeout
import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeouts
import com.vitorpamplona.quartz.concord.cord05Invites.CommunityInvite
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteList
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteListDocument
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteListEntry
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteListEvent
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteListTombstone
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteVend
import com.vitorpamplona.quartz.concord.cord05Invites.InviteBundleStatus
import com.vitorpamplona.quartz.concord.cord05Invites.ParsedInviteLink
import com.vitorpamplona.quartz.concord.cord06Rekey.ReceivedRefounding
import com.vitorpamplona.quartz.concord.crypto.ControlPlaneKeys
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.TimeUtils
import java.io.File

/**
 * `amy concord …` — create, join, and drive Concord Channels (encrypted,
 * serverless communities). Thin assembly over [ConcordActions] (commons) and
 * [Context]; secrets persist in `~/.amy/<account>/concord.json`.
 */
object ConcordCommands {
    val USAGE: String =
        """
        |Concord Channels (encrypted, serverless communities):
        |  concord create --name NAME [--about T]      create an encrypted Concord community
        |          [--relay wss://a,wss://b]            (--relays is accepted as an alias)
        |          [--icon PATH] [--server URL]        its picture, sealed and uploaded to that Blossom
        |                                               server (default: your kind 10063's first)
        |          [--roles-v2]                         switch it to Roles v2 (ranked Roles, CORD-04 §2)
        |  concord list                                list joined Concord communities
        |  concord import                              fetch + decrypt this account's kind:33302
        |                                               community list (carries heldRoots, CORD-06)
        |  concord publish-list [COMMUNITY…]           write this account's kind:33302 Community List
        |                                               (CORD-02 §8): every stored community (or those
        |                                               named) merged over the List on the relays, so
        |                                               another client on this key sees what amy joined
        |          [--remove C[,C]]                     drop and tombstone memberships instead
        |  concord channels COMMUNITY                  list a community's channels
        |  concord channel create COMMUNITY NAME       create a channel (MANAGE_CHANNELS); --private
        |          [--private [--role NAME]]            gives it its own key at channel epoch 0 plus a
        |                                               bit-less access Role (default: the channel name);
        |                                               grant that Role to let members read it
        |  concord channel rename COMMUNITY CHANNEL NAME
        |                                               rename a channel (MANAGE_CHANNELS); every field
        |                                               amy doesn't model rides through the edit
        |  concord channel delete COMMUNITY CHANNEL    delete a channel (terminal, CORD-03 §2)
        |  concord channel move COMMUNITY CHANNEL CATEGORY|none
        |                                               file a channel under a Category (CORD-03 §4)
        |  concord category create COMMUNITY NAME      create a Category (MANAGE_CHANNELS, CORD-03 §4);
        |          [--position KEY]                     KEY is a rank key ordering Categories
        |  concord category rename COMMUNITY CAT NAME  rename a Category (CAT = name|id|id prefix)
        |  concord category delete COMMUNITY CAT       delete a Category (its channels unfile)
        |  concord metadata COMMUNITY [--name N]       rename or re-describe the community
        |          [--description D] [--relay URL,…]    (MANAGE_METADATA); --relay replaces its relays;
        |          [--icon PATH|none]                   the pictures are sealed and uploaded as in
        |          [--banner PATH|none] [--server URL]  `create`; unknown fields ride through
        |  concord channel privatize COMMUNITY CHANNEL convert a Public channel to Private: a fresh key
        |          [--role NAME]                        at the next channel epoch + an access Role
        |  concord channel publicize COMMUNITY CHANNEL convert a Private channel back to Public; its
        |                                               private era rides the edition's `history`
        |  concord channel rekey COMMUNITY CHANNEL     rotate a Private channel's key to exactly the
        |                                               members its Roles entitle today (CORD-06)
        |  concord send COMMUNITY CHANNEL TEXT         post a message (CHANNEL = general|name|id);
        |          [--unchecked]                        refuses a Locked channel this account cannot
        |                                               write unless --unchecked (interop negatives)
        |          [--file PATH[,PATH]]                 --file posts encrypted attachments (AES-256-GCM,
        |          [--server URL] [--mime TYPE]         CORD-03 §3) through that Blossom server (default:
        |          [--keep-metadata]                    your kind 10063's first); TEXT is then optional.
        |                                               A file's metadata (GPS, device) is removed first
        |          [--title T]                          a forum post's title (`subject`, at most 256
        |                                               UTF-8 bytes, CORD-03 §3); refused while this
        |                                               account is timed out (CORD-04 §8)
        |  concord media COMMUNITY CHANNEL RUMOR_ID    fetch + decrypt a message's encrypted attachment,
        |          [--out PATH] [--index N]             checked against its ox; --out writes the file
        |  concord read COMMUNITY CHANNEL [--limit N]  read a channel as every client shows it (default
        |          [--epoch N] [--root HEX]             50): edits, deletes, moderator hides, reactions;
        |          [--history]                          --epoch/--root read a prior epoch's plane;
        |                                               --history also reads every earlier plane held
        |                                               or published in the channel's `history`
        |  concord edit COMMUNITY CHANNEL ID TEXT      edit one of your messages or thread replies
        |  concord delete COMMUNITY CHANNEL ID[,ID…]   delete your own messages or reactions (kind 5);
        |                                               a pinned one leaves the Pin List too
        |  concord react COMMUNITY CHANNEL ID [EMOJI]  react to a message (default +)
        |  concord unreact COMMUNITY CHANNEL ID [EMOJI] take your reactions back, or only that one
        |  concord typing COMMUNITY CHANNEL            one typing heartbeat (no relay stores it)
        |  concord reply COMMUNITY CHANNEL ID TEXT     reply to a message: an inline quote (kind 9
        |          [--thread [--file PATH[,PATH]]       with `q`), or a thread reply (kind 1111), which
        |          [--server URL] [--mime TYPE]         may carry attachments as `send` does
        |          [--keep-metadata]]
        |  concord hide COMMUNITY CHANNEL ID[,ID…]     hide other members' messages for everyone
        |                                               (MANAGE_MESSAGES and a higher rank, CORD-03 §3);
        |                                               --unchecked publishes one readers will refuse
        |                                               (interop negatives)
        |  concord await message COMMUNITY CHANNEL --match TEXT
        |  concord await member COMMUNITY USER         wait for a message, a join or a Direct Invite;
        |  concord await invite [--from USER]          all take --timeout SECS (default 30) and exit
        |          [--community ID]                     124 when it runs out
        |  concord invite COMMUNITY [--base URL]       mint + publish a shareable invite link (takes
        |          [--label L] [--expires-in SECS]      CREATE_INVITE)
        |  concord links COMMUNITY                     the links you minted and have not revoked
        |  concord preview URL                         what a link opens, without joining
        |  concord invite COMMUNITY --to USER          send a Direct Invite (CORD-05 §6): the bundle
        |          [--expires-in SECS] [--relay URL,…]  giftwrapped to USER (npub|hex|nprofile|nip05),
        |                                               to --relay, else their 10050 / NIP-65 read
        |                                               relays, else AMY_BOOTSTRAP_RELAYS or stock,
        |          [--channel C[,C]]                    with only the private channels their roles grant
        |                                               (--channel narrows that further)
        |  concord invites                             list Direct Invites waiting for you (never joins)
        |  concord accept WRAP-ID                      accept a Direct Invite: join (or, for a community
        |                                               you hold, adopt newly granted channel keys)
        |  concord decline WRAP-ID                     discard a Direct Invite; it never resurfaces
        |  concord block|unblock COMMUNITY             leave it if joined and never list its Direct
        |                                               Invites (local; COMMUNITY may be a 64-hex id)
        |  concord revoke COMMUNITY TOKEN|URL          retire a link you minted: publishes a vsk=9
        |                                               tombstone at its coordinate, then tombstones
        |                                               it in your invite list so it stays retired
        |  concord join URL                            redeem an invite link and save the community
        |  concord leave COMMUNITY                     post a Guestbook Leave (CORD-02 §5), forget it, and
        |                                               tombstone it in your Community List (§8)
        |  concord rekey [COMMUNITY]                   follow a Refounding we were re-keyed for:
        |                                               open our blob and adopt the new epoch; then
        |                                               follow each private channel's rotations
        |                                               (adopt the new key, or drop it when cut; a
        |                                               conversion to Private hands a first key)
        |  concord recover [COMMUNITY] [--rejoin]      re-resolve the joined-through invite link and
        |                                               report whether a Refounding left us behind;
        |                                               --rejoin re-accepts that link (a bundle never
        |                                               moves the base on its own, CORD-06 §2);
        |                                               refuses if that epoch banned us
        |  concord members COMMUNITY                   the Guestbook (CORD-02 §5): who is in, and each
        |                                               npub's latest Join, Leave or Kick; `roster` adds
        |                                               rank, roles, admin and banned. Also
        |                                               the Timeouts and nicknames shown now
        |  concord timeout COMMUNITY USER --for SECS|--lift
        |                                               CORD-04 §8 Timeout (MODERATE_MEMBERS), or lift it
        |  concord nick COMMUNITY NICK [--member USER]  CORD-04 §10 community nickname ("" clears);
        |                                               one's own is refused while timed out
        |  concord roles COMMUNITY                     list live roles + current banlist (CORD-04),
        |                                               and public: true/false + live invite links
        |                                               from the folded registries (CORD-05 §5)
        |  concord role COMMUNITY NAME POSITION PERM…  define a role (perms by name, e.g. BAN KICK);
        |  concord role COMMUNITY --id ROLE-ID         edit that role: what is not given stays. NAME
        |          [NAME POSITION [PERM…|none]]         POSITION PERM… as above (PERMs replace the set),
        |          [--name N] [--position P]            or by flag (perms comma-separated)
        |          [--add-perm P,P] [--remove-perm P,P]
        |  concord role COMMUNITY --delete ROLE-ID     delete a role. An edit that drops a bit, moves it
        |                                               down or deletes it writes each holder's Tenure
        |                                               first (CORD-04 §9)
        |  concord grant COMMUNITY USER ROLE-ID[,…]|none
        |                                               set a member's whole Role set; the private channels it
        |                                               opens are vended by Direct Invite, the ones it
        |                                               closes are rotated (CORD-03/06)
        |  concord admin add|remove COMMUNITY USER     the app's "Make admin": give or take the Admin
        |                                               role, every other role kept (owner only)
        |  concord ban COMMUNITY USER                  ban a member (BAN and a higher rank): the Banlist,
        |                                               the role strip, and a rekey of every private
        |                                               channel they could read (CORD-04 §6)
        |  concord kick COMMUNITY USER                 cooperative kick (CORD-04 §6): strip the member's
        |          [--unchecked]                        roles, then the Guestbook KICK; re-joinable;
        |                                               --unchecked skips the KICK check (interop negatives)
        |  concord pins COMMUNITY CHANNEL              the channel's verified Pin List (CORD-04 §7);
        |          [--settle]                           --settle republishes it without what its authors
        |                                               deleted and with their newest edits
        |  concord pin COMMUNITY CHANNEL RUMOR_ID      pin a message (PIN_MESSAGES); proves it with
        |                                               its original seal, capped at 25 / 32 KiB
        |  concord unpin COMMUNITY CHANNEL RUMOR_ID    unpin a message (the next edition without it)
        |  concord unban COMMUNITY USER                unban a member
        |  concord refound COMMUNITY --remove U[,U]    CORD-06 Refounding: rotate the root (and the
        |                                               control_root) so removed members lose every
        |                                               key — the hard removal a ban cannot give
        |  concord refound COMMUNITY --privatize       a Refounding that removes nobody: converts a
        |                                               Public community to Private (owed after the
        |                                               last live invite link is revoked, CORD-05 §2)
        |  concord dissolve COMMUNITY --yes            CORD-02 §9: owner-only, IRREVERSIBLE tombstone
        |                                               that seals the community read-only for everyone
        |  concord timer COMMUNITY [off|SECONDS|1d|1w|30d|90d|1y]
        |                                               CORD-08 disappearing messages: print the timer,
        |                                               or set it (MANAGE_METADATA) + post channel notices
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "concord",
            tail,
            "concord <create|list|import|publish-list|metadata|members|channels|channel|category|media|send|read|edit|delete|react|unreact|reply|hide|typing|await|invite|links|invites|accept|decline|block|unblock|revoke|preview|join|leave|recover|rekey|roles|role|grant|admin|ban|kick|unban|pins|pin|unpin|refound|dissolve|timer>",
            help = USAGE,
            routes =
                mapOf(
                    "create" to { rest -> create(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "import" to { rest -> import(dataDir, rest) },
                    "publish-list" to { rest -> publishList(dataDir, rest) },
                    "members" to { rest -> members(dataDir, rest) },
                    "metadata" to { rest -> ConcordStructureCommands.metadata(dataDir, rest) },
                    "category" to { rest -> ConcordStructureCommands.category(dataDir, rest) },
                    "channels" to { rest -> ConcordChannelCommands.channels(dataDir, rest) },
                    "channel" to { rest -> ConcordPrivateChannelCommands.channel(dataDir, rest) },
                    "send" to { rest -> ConcordChannelCommands.send(dataDir, rest) },
                    "read" to { rest -> ConcordChannelCommands.read(dataDir, rest) },
                    "media" to { rest -> ConcordChannelCommands.media(dataDir, rest) },
                    "edit" to { rest -> ConcordChatCommands.edit(dataDir, rest) },
                    "delete" to { rest -> ConcordChatCommands.delete(dataDir, rest) },
                    "react" to { rest -> ConcordChatCommands.react(dataDir, rest) },
                    "unreact" to { rest -> ConcordChatCommands.unreact(dataDir, rest) },
                    "typing" to { rest -> ConcordChatCommands.typing(dataDir, rest) },
                    "await" to { rest -> ConcordAwaitCommands.dispatch(dataDir, rest) },
                    "reply" to { rest -> ConcordChatCommands.reply(dataDir, rest) },
                    "hide" to { rest -> ConcordChatCommands.hide(dataDir, rest) },
                    "invite" to { rest -> invite(dataDir, rest) },
                    "links" to { rest -> links(dataDir, rest) },
                    "preview" to { rest -> preview(dataDir, rest) },
                    "block" to { rest -> blockOrUnblock(dataDir, rest, block = true) },
                    "unblock" to { rest -> blockOrUnblock(dataDir, rest, block = false) },
                    "invites" to { rest -> invites(dataDir, rest) },
                    "accept" to { rest -> accept(dataDir, rest) },
                    "decline" to { rest -> decline(dataDir, rest) },
                    "revoke" to { rest -> revoke(dataDir, rest) },
                    "join" to { rest -> join(dataDir, rest) },
                    "leave" to { rest -> leave(dataDir, rest) },
                    "recover" to { rest -> recover(dataDir, rest) },
                    "rekey" to { rest -> rekey(dataDir, rest) },
                    "roles" to { rest -> ConcordModCommands.roles(dataDir, rest) },
                    "role" to { rest -> ConcordModCommands.defineRole(dataDir, rest) },
                    "grant" to { rest -> ConcordModCommands.grant(dataDir, rest) },
                    "admin" to { rest -> ConcordAdminCommands.dispatch(dataDir, rest) },
                    "ban" to { rest -> ConcordModCommands.ban(dataDir, rest) },
                    "kick" to { rest -> ConcordModCommands.kick(dataDir, rest) },
                    "unban" to { rest -> ConcordModCommands.unban(dataDir, rest) },
                    "pins" to { rest -> ConcordPinCommands.pins(dataDir, rest) },
                    "pin" to { rest -> ConcordPinCommands.pin(dataDir, rest) },
                    "unpin" to { rest -> ConcordPinCommands.unpin(dataDir, rest) },
                    "refound" to { rest -> ConcordModCommands.refound(dataDir, rest) },
                    "dissolve" to { rest -> ConcordModCommands.dissolve(dataDir, rest) },
                    "timer" to { rest -> ConcordModCommands.timer(dataDir, rest) },
                    "timeout" to { rest -> ConcordModCommands.timeout(dataDir, rest) },
                    "nick" to { rest -> ConcordModCommands.nick(dataDir, rest) },
                ),
        )

    /** The Guestbook as a member sees it: its coalesced motions (Kicks honored against the fold) and who is in. */
    private suspend fun members(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        args.rejectUnknown()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val state = ConcordChannelCommands.foldState(ctx, sc)
            val opened = guestbookOpenedOf(ctx, sc)
            val nowMs = TimeUtils.nowMillis()
            val moderation = moderationOf(opened, state.authority, nowMs)
            val authority = state.authority
            val coalesced = Guestbook.coalesce(opened.flatMap { it.entries }, nowMs, authority)
            val joined = ConcordActions.joinedMembers(coalesced)
            val inside = joined.mapTo(HashSet()) { it.lowercase() }
            Output.emit(
                mapOf(
                    "community_id" to sc.communityId,
                    "members" to joined.sorted(),
                    // Everyone the community knows of: who is in, whoever holds a Role, and the banned.
                    "roster" to
                        (joined.map { it.lowercase() } + authority.owner() + authority.roleHolders() + authority.bannedMembers())
                            .distinct()
                            .sortedWith(compareBy<String> { authority.rank(it) ?: Long.MAX_VALUE }.thenBy { it })
                            .map { member ->
                                mapOf(
                                    "member" to member,
                                    "joined" to (member in inside),
                                    "owner" to authority.isOwner(member),
                                    "admin" to ConcordAdmins.isAdmin(state, member),
                                    "rank" to authority.rank(member),
                                    "roles" to ConcordRoleRules.byRank(authority.roles().filterKeys { it in authority.rolesOf(member) }).map { mapOf("id" to it.key, "name" to it.value.name) },
                                    "banned" to authority.isBanned(member),
                                )
                            },
                    // CORD-04 §8: each member's deciding Timeout; `running` says whether it binds now.
                    "timeouts" to
                        moderation.timeouts.values.sortedBy { it.target }.map {
                            mapOf("member" to it.target, "until" to it.untilSecs, "running" to it.isRunning(nowMs / 1000), "by" to it.author)
                        },
                    // CORD-04 §10: the nicknames that show now (a running Timeout silences its target's own).
                    "nicknames" to moderation.nicknames.toSortedMap(),
                    "guestbook" to
                        coalesced.values.sortedBy { it.ms }.map {
                            mapOf("member" to it.member, "action" to it.action.name.lowercase(), "created_at" to it.createdAt, "by" to it.author, "snapshot" to it.fromSnapshot)
                        },
                ),
            )
            return 0
        }
    }

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val name = args.requireFlag("name")
        val about = args.flag("about")
        // `--relay` is the canonical spelling; `--relays` stays as a silent alias —
        // read eagerly so passing both spellings doesn't trip rejectUnknown().
        val relaysAlias = args.flag("relays")
        val relayArg = parseRelays(args.flag("relay") ?: relaysAlias)
        val rolesV2 = args.bool("roles-v2")
        val iconPath = args.flag("icon")
        val server = args.flag("server")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        require(server == null || iconPath != null) { "--server goes with --icon" }
        val iconFile = iconPath?.let { path -> File(path).also { require(it.isFile) { "no file at $path" } } }
        // CORD-02 §6 caps, which every reader also enforces at fold.
        if (!ConcordLimits.nameFits(name)) return Output.error("bad_args", "community name exceeds ${ConcordLimits.NAME_MAX_BYTES} bytes").let { 2 }
        if (!ConcordLimits.descriptionFits(about)) return Output.error("bad_args", "description exceeds ${ConcordLimits.DESCRIPTION_MAX_BYTES} bytes").let { 2 }
        // Read before anything is published: with nowhere to keep them, the new community's keys would be lost.
        val store = ConcordStore(dataDir.concordFile).also { it.load() }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays = relayArg.ifEmpty { ctx.outboxRelays().map { it.url } }
            // CORD-02 §6: the picture is sealed under its own key, which rides in the community's metadata.
            val icon = iconFile?.let { ConcordComposer.upload(ctx, listOf(it), server).first().pointer() }
            val community = ConcordActions.createCommunity(ctx.signer, name, TimeUtils.now(), about, relays, icon)

            val publishTo = normalize(relays).ifEmpty { ctx.outboxRelays() }
            val acked = mutableSetOf<NormalizedRelayUrl>()
            // A community whose genesis no relay holds can be folded by nobody, this account included,
            // so it is not kept: running the command again starts a whole one.
            for (wrap in community.genesisWraps) {
                val ack = ctx.publish(wrap, publishTo)
                RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
                acked += ack.filterValues { it.accepted }.keys
            }
            // `--roles-v2`: the owner's `@everyone` right after genesis switches it to Roles v2
            // (CORD-04 §2), so Roles are ranked and every later edition is marked.
            if (rolesV2) {
                val genesis = ConcordActions.controlEditions(community.genesisWraps, community.controlPlane)
                val everyone = ConcordModeration.switchToRolesV2(ctx.signer, community.controlPlane, community.communityId, genesis, TimeUtils.now(), owner = community.ownerPubKey)
                if (ctx.publish(everyone, publishTo).values.none { it.accepted }) return Output.error("publish_failed", "no relay accepted the Roles v2 switch (@everyone)")
            }

            store.upsert(
                StoredCommunity(
                    name = name,
                    communityId = community.communityIdHex,
                    owner = community.ownerPubKey,
                    ownerSalt = community.ownerSalt.toHexKey(),
                    root = community.communityRoot.toHexKey(),
                    rootEpoch = community.rootEpoch,
                    // The creator is the founding staff member: it keeps the write secret and
                    // publishes the pubkey to everyone else (CORD-02 §2).
                    controlPk = community.controlPkHex,
                    controlRoot = community.controlRoot.toHexKey(),
                    generalChannelId = community.generalChannelIdHex,
                    relays = relays,
                    addedAt = TimeUtils.nowMillis(),
                ),
            )

            Output.emit(
                mapOf(
                    "community_id" to community.communityIdHex,
                    "name" to name,
                    "general_channel_id" to community.generalChannelIdHex,
                    "roles_v2" to rolesV2,
                    "icon" to icon?.url,
                    "published_to" to acked.map { it.url },
                ),
            )
            return 0
        }
    }

    private fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        val communities =
            ConcordStore(dataDir.concordFile).load().map {
                mapOf(
                    "name" to it.name,
                    "community_id" to it.communityId,
                    "owner" to it.owner,
                    "relays" to it.relays,
                    "root_epoch" to it.rootEpoch,
                    // Whether this account holds the control write key (CORD-02 §2).
                    "staff" to it.controlRoot.isNotBlank(),
                    "private_channels" to it.privateChannels.map { c -> mapOf("id" to c.channelId, "name" to c.name, "epoch" to c.epoch) },
                )
            }
        Output.emit(mapOf("communities" to communities))
        return 0
    }

    /**
     * Fetch this account's own encrypted Concord Community List (the kind-33302 fragments, plus the
     * retired kind-13302 event as a rescue source), decrypt it, and
     * upsert every community into the local store — crucially carrying each community's
     * `heldRoots` (the prior-epoch access roots Amethyst accumulates across Refoundings, CORD-06).
     * With those persisted, `amy concord read --epoch <n>` can re-derive a pre-refounding Chat
     * Plane. A fresh account (never lived through a Refounding) simply has empty `heldRoots`.
     */
    private suspend fun import(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays = (ctx.outboxRelays() + ctx.bootstrapRelays())
            // The fragmented List (33302, CORD-02 §8) plus the retired single event (13302), which is
            // still read as a rescue source for memberships only it carries.
            val filter = Filter(kinds = listOf(ConcordCommunityListFragmentEvent.KIND, ConcordCommunityListEvent.KIND), authors = listOf(ctx.signer.pubKey))
            val events = ctx.drain(relays.associateWith { listOf(filter) }).map { it.second }
            val set = ConcordListFragmentSet.resolve(events.filterIsInstance<ConcordCommunityListFragmentEvent>(), ctx.signer)
            val legacy = events.filterIsInstance<ConcordCommunityListEvent>().maxByOrNull { it.createdAt }
            if (set.isEmpty && legacy == null) {
                return Output.error("not_found", "no Concord Community List (kind 33302 or 13302) published by this account").let { 1 }
            }
            val legacyPlaintext = legacy?.decryptPlaintext(ctx.signer)
            if (set.held.isEmpty() && legacyPlaintext == null) {
                return Output.error("decrypt_failed", "could not decrypt this account's Concord Community List").let { 1 }
            }
            val entries = ConcordCommunityList.decodeDocument(ConcordCommunityList.readWithLegacy(set, legacyPlaintext)).entries
            val store = ConcordStore(dataDir.concordFile)
            val existing = store.load().associateBy { it.communityId }
            val imported =
                entries.map { e ->
                    val prior = existing[e.id]
                    // The higher epoch wins, per root and per private channel: the List may be the older
                    // one here, and the store also holds rotations this account has not finished.
                    val merged = if (prior == null) e else ConcordListMerge.merge(entryFor(prior), e)
                    val base = prior ?: StoredCommunity(communityId = e.id, owner = e.owner, ownerSalt = e.ownerSalt)
                    store.upsert(storedFrom(base, merged).copy(addedAt = maxOf(e.addedAt, prior?.addedAt ?: 0)))
                    mapOf(
                        "name" to e.name,
                        "community_id" to e.id,
                        "root_epoch" to merged.rootEpoch,
                        "control_pk" to (merged.controlPk ?: ""),
                        "staff" to (merged.controlRoot != null),
                        "held_roots" to merged.heldRoots.map { mapOf("epoch" to it.epoch, "root" to it.key) },
                    )
                }
            Output.emit(mapOf("imported" to imported))
            return 0
        }
    }

    /**
     * Writes this account's own Concord Community List (CORD-02 §8, kind 33302 fragments): the List
     * on the relays (fragments plus the retired 13302) read, every stored community named (or all)
     * laid over its entry by id, and the changed fragments published. An entry's anchor (`seed`), the
     * fields amy doesn't model and the List's tombstones ride through untouched; a community the List
     * tombstoned later than amy added it is re-added past the tombstone. `--remove` drops a
     * membership from the List and tombstones it instead, for one amy already forgot.
     */
    private suspend fun publishList(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handles = args.positional
        val removeArg = args.flag("remove")
        args.rejectUnknown()
        args.rejectRepeated()
        val removeRefs = parseRelays(removeArg)
        require(removeArg == null || removeRefs.isNotEmpty()) { "--remove needs a community" }
        val store = ConcordStore(dataDir.concordFile)
        // Every stored community, unless some are named or this only removes one.
        val chosen = if (handles.isEmpty() && removeRefs.isEmpty()) store.load() else handles.map { store.find(it) ?: return notFound(it) }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val list = readCommunityList(ctx) ?: return Output.error("list_unreadable", "no relay answered for this account's Community List (kind 33302), and writing over a List that was not read would drop what it holds")
            val doc = list.doc
            val removing =
                removeRefs.map { ref ->
                    val stored = store.find(ref)?.communityId
                    doc.entries.firstOrNull { it.id == stored || it.id == ref.lowercase() || it.name == ref }?.id
                        ?: doc.entries.singleOrNull { it.id.startsWith(ref.lowercase()) }?.id
                        ?: return Output.error("not_found", "this account's Community List holds no community matching '$ref'")
                }
            require(chosen.none { it.communityId in removing }) { "a community can't be both published and removed" }
            val byId = doc.entries.associateBy { it.id }
            val now = TimeUtils.nowMillis()
            val written =
                chosen.map { sc ->
                    val existing = byId[sc.communityId]
                    val removedAt = doc.residue.removedAt(sc.communityId)
                    var addedAt = existing?.addedAt?.takeIf { it > 0 } ?: sc.addedAt.takeIf { it > 0 } ?: now
                    if (removedAt != null && addedAt <= removedAt) addedAt = maxOf(now, removedAt + 1)
                    ConcordListMerge.merge(entryFor(sc), existing, addedAt)
                }
            val ids = written.mapTo(HashSet()) { it.id } + removing
            val entries = doc.entries.filterNot { it.id in ids } + written
            val residue = removing.fold(doc.residue) { residue, id -> residue.withTombstone(id, now) }
            val (fragments, acked) = writeCommunityList(ctx, list, entries, residue)
            Output.emit(mapOf("communities" to written.map { it.id }, "removed" to removing, "entries" to entries.size, "fragments" to fragments, "published_to" to acked.toList()))
            return 0
        }
    }

    /** This account's Community List as the relays hold it: the fragments a write is planned over, and what they say. */
    private class PublishedList(
        val fragments: ConcordListFragmentSet,
        val doc: ConcordCommunityListDocument,
    )

    /**
     * Reads the Community List (CORD-02 §8: the kind-33302 fragments, the retired 13302 as a rescue
     * source). Null when no relay answered: the fragments are replaceable, so a write planned over a
     * List nobody served would drop every membership it holds.
     */
    private suspend fun readCommunityList(ctx: Context): PublishedList? {
        val relays = ctx.outboxRelays() + ctx.bootstrapRelays()
        val filter = Filter(kinds = listOf(ConcordCommunityListFragmentEvent.KIND, ConcordCommunityListEvent.KIND), authors = listOf(ctx.signer.pubKey))
        val result = ctx.drainResult(relays.associateWith { listOf(filter) })
        val events = result.events.map { it.second }
        if (events.isEmpty() && !result.anyRelayServed) return null
        val set = ConcordListFragmentSet.resolve(events.filterIsInstance<ConcordCommunityListFragmentEvent>(), ctx.signer)
        val legacy = events.filterIsInstance<ConcordCommunityListEvent>().maxByOrNull { it.createdAt }?.decryptPlaintext(ctx.signer)
        return PublishedList(set, ConcordCommunityList.decodeDocument(ConcordCommunityList.readWithLegacy(set, legacy)))
    }

    /** Publishes the fragments of [list] that [entries] and [residue] change; returns how many, and the relays that took them. */
    private suspend fun writeCommunityList(
        ctx: Context,
        list: PublishedList,
        entries: List<ConcordCommunityListEntry>,
        residue: ConcordListResidue,
    ): Pair<Int, Set<String>> {
        val plan = list.fragments.planWrites(ConcordCommunityList.encodeInternal(entries, residue), TimeUtils.now())
        val fragments = plan.map { w -> ConcordCommunityListFragmentEvent.create(ctx.signer, w.index, w.plaintext, w.createdAt) }
        val publishTo = ctx.outboxRelays()
        val acked = LinkedHashSet<String>()
        for (f in fragments) {
            val ack = ctx.publish(f, publishTo)
            if (ack.values.none { it.accepted }) throw CliFailure("publish_failed", "no relay accepted List fragment ${f.id}")
            acked += ack.filterValues { it.accepted }.keys.map { it.url }
        }
        return fragments.size to acked
    }

    private suspend fun invite(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val base = args.flag("base", ConcordActions.DEFAULT_INVITE_BASE)!!
        val to = args.flag("to")
        val expiresInSecs = args.flag("expires-in")?.let { it.toLongOrNull()?.takeIf { secs -> secs > 0 } ?: throw IllegalArgumentException("--expires-in expects a positive number of seconds, got '$it'") }
        val deliverTo = RawEventSupport.relayFlag(args)
        val label = args.flag("label")?.trim()?.ifEmpty { null }
        val channelRefs = parseRelays(args.flag("channel"))
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        require(to != null || deliverTo.isEmpty()) { "--relay applies to a Direct Invite (--to)" }
        require(to != null || channelRefs.isEmpty()) { "--channel applies to a Direct Invite (--to)" }
        require(to == null || label == null) { "--label applies to a link, not to a Direct Invite (--to)" }

        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return notFound(handle)
        if (to != null) return directInvite(dataDir, sc, to, expiresInSecs, deliverTo, channelRefs)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // No fold ever sees a link's bundle (it is published outside the Control Plane), so this is
            // the only check there is that a banned member, or one without the bit, mints no way in. The
            // owner is proven by the community id and needs no fold.
            val state = ConcordChannelCommands.foldState(ctx, sc)
            val me = ctx.signer.pubKey
            if (state.dissolved) return Output.error("dissolved", "community '$handle' has been dissolved; nobody can join it (CORD-02 §9)")
            if (!sc.owner.equals(me, ignoreCase = true) && !state.authority.hasPermission(me, ConcordPermissions.CREATE_INVITE)) {
                return Output.error("forbidden", "minting an invite link takes CREATE_INVITE, and no ban, in '$handle' (CORD-04 §3)")
            }
            // The folded name: the stored one is what the community was called when this account joined.
            val name = state.metadata?.name?.ifBlank { null } ?: sc.name
            val now = TimeUtils.now()
            val expiresAt = expiresInSecs?.let { now + it }
            // The joiner cannot derive the Control Plane address, so the invite carries it
            // (CORD-05 §1); omitted for a legacy community, which has none to carry.
            // The creator rides in the bundle so joiners echo it in their Guestbook Join (CORD-05 §1).
            val invite = ConcordActions.inviteFor(sc.communityId, sc.owner, sc.ownerSalt, sc.root, sc.rootEpoch, name, sc.relays, sc.controlPk.ifBlank { null }, creator = me, label = label).copy(expiresAt = expiresAt?.let { it * 1000 })
            // At most 3 bootstrap relays ride in the fragment (CORD-05 §3); the codec truncates.
            val minted = ConcordActions.mintInviteLink(base, invite, now, sc.relays)
            // Record the link BEFORE publishing the bundle (CORD-05, kind 13303): a link whose
            // `signer_sk` was never stored can never be refreshed, so the next Refounding orphans
            // it and every holder is stranded. Better to mint nothing than to hand out a link that
            // is already doomed.
            val recorded =
                publishInviteList(
                    ctx,
                    ConcordInviteListDocument(
                        entries =
                            listOf(
                                ConcordInviteListEntry(
                                    token = minted.token.toHexKey(),
                                    signerSk = minted.linkSignerPrivKey.toHexKey(),
                                    communityId = sc.communityId,
                                    url = minted.url,
                                    label = label,
                                    createdAt = now,
                                    expiresAt = expiresAt,
                                ).withEpoch(sc.rootEpoch),
                            ),
                    ),
                )
            if (recorded == null) {
                return Output.error(
                    "invite_unrecordable",
                    "could not record the link signer in your invite list (kind 13303), so this link could never be refreshed after a Refounding — not minting it",
                )
            }

            val ack = ctx.publish(minted.bundleEvent, relaysFor(ctx, sc))
            RawEventSupport.publishGuard(ack, minted.bundleEvent.id)?.let { return it }

            // "A Registry edit accompanies every mint" (CORD-05 §5): the link now makes the community Public.
            val registry = ConcordModCommands.publishInviteRegistry(ctx, sc, dataDir, recorded, minted = listOf(minted.linkSignerPubKey))

            Output.emit(
                mapOf(
                    "url" to minted.url,
                    "bundle_event_id" to minted.bundleEvent.id,
                    "link_signer" to minted.linkSignerPubKey,
                    "name" to name,
                    "label" to label,
                    "expires_at" to expiresAt,
                ) + registry + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /**
     * `concord links COMMUNITY` — the links this account minted and has not retired, newest first,
     * from its private Invite List (kind 13303). Only the minter can list or revoke them.
     */
    private suspend fun links(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // Never "you have no links" for a list that was not read: a leaked one would look gone.
            val list = readInviteList(ctx) ?: return Output.error("invite_list_unreadable", "could not read your invite list (kind 13303), so which links are live is unknown")
            val now = TimeUtils.now()
            val live = ConcordActions.liveInviteLinks(list, sc.communityId)
            Output.emit(
                mapOf(
                    "community_id" to sc.communityId,
                    "links" to
                        live.map {
                            mapOf(
                                "url" to it.url,
                                "token" to it.token,
                                "link_signer" to it.signerPubKeyHex(),
                                "label" to it.label,
                                "created_at" to it.createdAt,
                                "expires_at" to it.expiresAt,
                                "expired" to it.isExpired(now),
                                "root_epoch" to it.epoch(),
                            )
                        },
                ),
            )
            return 0
        }
    }

    /**
     * `amy concord revoke <community> <token|url>` — retires one link this account minted.
     *
     * Two records have to agree for a link to be gone, and they fail differently, so the order is
     * deliberate. The wire tombstone (`vsk=9` at the link's own coordinate) is what actually stops
     * a join, and publishing it needs the `signer_sk` that only the kind-13303 Invite List holds.
     * The list tombstone is bookkeeping: it stops a later Refounding from re-minting the link.
     *
     * So the wire goes first and the list second. The reverse order would delete the entry — a
     * merge drops a tombstoned token's entry terminally — and if the publish then failed, the link
     * would stay live with its `signer_sk` gone and no way left to retire it. A failed list write
     * is recoverable by comparison: the link is already dead on the wire, and the refresh path
     * re-mints only a coordinate that still resolves Live, so it will not resurrect this one.
     */
    private suspend fun revoke(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val link = args.positional(1, "token|url")
        args.rejectUnknown()

        // Accept either the shareable URL (what a creator actually has to hand) or the bare token.
        val token =
            ConcordActions
                .parseInviteLink(link)
                ?.fragment
                ?.token
                ?.toHexKey() ?: link.lowercase()
        if (!TOKEN_HEX.matches(token)) {
            return Output.error("bad_args", "expected an invite URL or a 32-hex-character link token, got '$link'").let { 2 }
        }

        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()

            val list =
                readInviteList(ctx)
                    ?: return Output.error("invite_list_unreadable", "could not read your invite list (kind 13303), so the link signer needed to revoke is unknown — refusing to guess")

            val entry = list.entries.firstOrNull { it.token == token }
            if (entry == null) {
                return if (list.tombstones.any { it.token == token }) {
                    Output.error("already_revoked", "this link was already revoked; its signer_sk is gone from the list, so there is nothing left to re-publish")
                } else {
                    Output.error("not_found", "no link with token $token in your invite list — only the account that minted a link can revoke it")
                }
            }
            if (entry.communityId != sc.communityId) {
                return Output.error("wrong_community", "that link belongs to community ${entry.communityId}, not '$handle' (${sc.communityId})")
            }

            val tombstone = ConcordActions.revokeBundleAt(entry.signerSk.hexToByteArray(), TimeUtils.now())
            val ack = ctx.publish(tombstone, relaysFor(ctx, sc))
            RawEventSupport.publishGuard(ack, tombstone.id)?.let { return it }

            val recorded =
                publishInviteList(
                    ctx,
                    ConcordInviteListDocument(tombstones = listOf(ConcordInviteListTombstone(token = token, communityId = sc.communityId))),
                )
            if (recorded == null) {
                System.err.println(
                    "[concord] the link is revoked on the wire but the tombstone could not be recorded in your invite list (kind 13303); re-run this command once your outbox relays are reachable",
                )
            }

            // "...and every retire" (CORD-05 §5). Retiring the last live link flips the community
            // Private, which is a Refounding (CORD-05 §2): reported, and run with `refound --privatize`.
            val signer = entry.signerPubKeyHex().lowercase()
            val registry = ConcordModCommands.publishInviteRegistry(ctx, sc, dataDir, recorded ?: list, retired = listOf(signer))
            if (registry["privatized"] == true) {
                System.err.println("[concord] that was the community's last live invite link, so it is Private now: run `amy concord refound ${sc.communityId} --privatize` to rotate its keys (CORD-06 §3)")
            }

            Output.emit(
                mapOf(
                    "revoked" to true,
                    "token" to token,
                    "community_id" to sc.communityId,
                    "link_signer" to signer,
                    "tombstone_event_id" to tombstone.id,
                    "tombstoned_in_list" to (recorded != null),
                ) + registry + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** A link token is 16 bytes on the wire, so 32 hex characters once stored in the list. */
    private val TOKEN_HEX = Regex("^[0-9a-f]{32}$")

    private suspend fun join(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val url = args.positional(0, "url")
        args.rejectUnknown()
        val parsed = requireNotNull(ConcordActions.parseInviteLink(url)) { "not a valid invite link" }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (relays, wraps) = fetchBundle(ctx, parsed)
            // Resolve the coordinate per CORD-05 §2 rather than opening whatever happens to decrypt:
            // the newest event wins, so a vsk=9 tombstone retires the link even when a stale but
            // still-openable copy is also present. Opening the first wrap that decrypts would let a
            // relay that kept the old version hand out a link its creator revoked — and it cannot
            // tell the user which of "revoked", "expired" or "gone" they are looking at.
            val bundle =
                when (val status = ConcordActions.classifyInvite(wraps, parsed.linkSignerPubKey, parsed.fragment.token)) {
                    is InviteBundleStatus.Live -> status.invite
                    is InviteBundleStatus.Expired -> return Output.error("expired", "this invite link has expired and can no longer be joined")
                    InviteBundleStatus.Revoked -> return Output.error("revoked", "this invite link was revoked by its creator")
                    InviteBundleStatus.Unreadable -> return Output.error("incompatible", "something is published at this link's coordinate, but it is not a bundle this client can open")
                    InviteBundleStatus.Absent -> return Output.error("not_found", "no bundle for this link on any of its relays")
                }

            return joinBundle(
                ctx = ctx,
                dataDir = dataDir,
                bundle = bundle,
                fallbackRelays = relays,
                // The stranded-recovery anchor: if a later Refounding leaves us out, re-resolving
                // this link is the only way back (CORD-05/06). Stored bare, domain-agnostic.
                inviteRef = ConcordActions.bareInviteRef(url) ?: "",
                inviteCreator = bundle.creatorNpub,
                inviteLabel = bundle.label,
            )
        }
    }

    /** Every bundle event at the coordinate [parsed] names, and the relays asked. */
    private suspend fun fetchBundle(
        ctx: Context,
        parsed: ParsedInviteLink,
    ): Pair<Set<NormalizedRelayUrl>, List<Event>> {
        val relays = normalize(parsed.fragment.relays) + ctx.bootstrapRelays()
        return relays to ctx.drain(relays.associateWith { listOf(ConcordActions.bundleFilter(parsed.linkSignerPubKey)) }).map { it.second }
    }

    /**
     * `concord preview URL` — what a link opens, without joining: the community's name, icon, relays
     * and who minted it. An expired or revoked link says so. The bundle's keys are never printed.
     */
    private suspend fun preview(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val url = args.positional(0, "url")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val parsed = requireNotNull(ConcordActions.parseInviteLink(url)) { "not a valid invite link" }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val status = ConcordActions.classifyInvite(fetchBundle(ctx, parsed).second, parsed.linkSignerPubKey, parsed.fragment.token)
            val (label, invite) =
                when (status) {
                    is InviteBundleStatus.Live -> "live" to status.invite
                    is InviteBundleStatus.Expired -> "expired" to status.invite
                    InviteBundleStatus.Revoked -> "revoked" to null
                    InviteBundleStatus.Unreadable -> "incompatible" to null
                    InviteBundleStatus.Absent -> return Output.error("not_found", "no bundle for this link on any of its relays")
                }
            Output.emit(
                mapOf(
                    "status" to label,
                    "link_signer" to parsed.linkSignerPubKey,
                    "community_id" to invite?.communityId,
                    "name" to invite?.name,
                    "icon" to invite?.icon?.url,
                    "owner" to invite?.owner,
                    "relays" to invite?.relays,
                    "root_epoch" to invite?.rootEpoch,
                    "creator" to invite?.creatorNpub,
                    "label" to invite?.label,
                    // Unix seconds, as `links` prints it; the bundle carries milliseconds.
                    "expires_at" to invite?.expiresAt?.let { it / 1000 },
                    "already_member" to (invite != null && ConcordStore(dataDir.concordFile).load().any { it.communityId.equals(invite.communityId, ignoreCase = true) }),
                ),
            )
            return 0
        }
    }

    /**
     * The join half shared by `join` (a link) and `accept` (a Direct Invite): [bundle] is already
     * opened, bounded, owner-proof validated and not expired. Ban-gates against the community's own
     * Control Plane (read over the bundle's relays, else [fallbackRelays]), stores the membership and
     * announces the Guestbook Join with [inviteCreator]/[inviteLabel] attribution.
     */
    private suspend fun joinBundle(
        ctx: Context,
        dataDir: DataDir,
        bundle: CommunityInvite,
        fallbackRelays: Set<NormalizedRelayUrl>,
        inviteRef: String,
        inviteCreator: String?,
        inviteLabel: String?,
    ): Int {
        // Refuse a link that readmits us after we were removed. A Refounding re-mints every
        // outstanding link onto the new root (CORD-05), and an ex-member keeps the URL and its
        // unlock token forever — so without this check the rotation that was supposed to expel
        // them hands them the new keys instead. `recover` has always been ban-gated; `join` is
        // the other door into the same room.
        //
        // Fails CLOSED on an unreadable plane: no verdict, no join. The banlist is only knowable
        // after the bundle yields the root, which is why the check lives here rather than before.
        val joinKeys =
            ConcordActions.controlPlaneKeys(
                communityRoot = bundle.communityRoot.hexToByteArray(),
                communityId = bundle.communityId.hexToByteArray(),
                rootEpoch = bundle.rootEpoch,
                controlPk = bundle.controlPk,
            )
        val joinRelays = normalize(bundle.relays).ifEmpty { fallbackRelays }
        val joinEditions =
            ConcordActions.controlEditions(
                ctx.drain(joinRelays.associateWith { listOf(ConcordActions.planeFilter(joinKeys.address)) }, pendingOnAuthRequired = true).map { it.second },
                joinKeys,
            )
        if (joinEditions.isEmpty()) {
            return Output.error("control_plane_unreadable", "could not fold this community's Control Plane, so whether it has banned you is unknown — refusing to join")
        }
        if (AuthorityResolver.resolve(joinEditions, bundle.communityId.hexToByteArray(), bundle.owner).isBanned(ctx.signer.pubKey)) {
            return Output.error("banned", "this community has banned this account; the invite opens but the roster does not admit you (CORD-04)")
        }

        val stored =
            StoredCommunity(
                name = bundle.name,
                communityId = bundle.communityId,
                owner = bundle.owner,
                ownerSalt = bundle.ownerSalt,
                root = bundle.communityRoot,
                rootEpoch = bundle.rootEpoch,
                // Read access to the Control Plane, never write (CORD-05 §1). Absent = the
                // community is still pre-split and folds at the legacy address.
                controlPk = bundle.controlPk ?: "",
                relays = bundle.relays,
                // The stranded-recovery anchor; blank for a Direct Invite, which has no link.
                inviteRef = inviteRef,
                privateChannels = ConcordActions.privateChannelKeysOf(bundle).map { StoredPrivateChannel(it.channelId, it.key, it.epoch, it.name) },
                // A (re-)join starts a new membership: a Kick from before it no longer applies.
                addedAt = TimeUtils.nowMillis(),
            )
        // An invite knows less than a membership already here: no staff key, no past roots, and only the
        // channel keys it carries.
        val store = ConcordStore(dataDir.concordFile)
        val held = store.load().firstOrNull { it.communityId.equals(stored.communityId, ignoreCase = true) }
        val joined = if (held == null) stored else storedFrom(held, ConcordListMerge.merge(entryFor(stored), entryFor(held))).copy(addedAt = stored.addedAt)
        store.upsert(joined)

        // Announce the membership (CORD-05 §6 / CORD-02 §5): a Guestbook Join is how a later
        // Refounding finds this member to re-key, and it echoes the link's attribution so link
        // holders can count per-link joins. Best-effort, like every Guestbook motion.
        val announced = announceGuestbookJoin(ctx, joined, inviteCreator, inviteLabel)
        Output.emit(mapOf("community_id" to bundle.communityId, "name" to bundle.name, "relays" to bundle.relays, "guestbook_join" to announced))
        return 0
    }

    // ---- Direct Invites (CORD-05 §6) -------------------------------------------

    /**
     * `concord invite COMMUNITY --to USER` — hands the community's keys straight to USER as a
     * Direct Invite: the §1 bundle giftwrapped (standard NIP-59, `k=3313`) to their inbox relays.
     * Which Private Channel keys ride along, and who is refused, is [ConcordActions.draftDirectInvite].
     */
    private suspend fun directInvite(
        dataDir: DataDir,
        sc: StoredCommunity,
        to: String,
        expiresInSecs: Long?,
        deliverTo: Set<NormalizedRelayUrl>,
        channelRefs: List<String>,
    ): Int {
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val recipient = ctx.requireUserHex(to)
            // The keys as the relays last rotated them: one from a stale store opens nothing said since.
            val held = ConcordPrivateChannelCommands.loadCurrentKeys(ctx, ConcordStore(dataDir.concordFile), sc, dataDir).community
            // The fold decides which Private Channel keys the recipient's Roles entitle them to and
            // whether either side is banned; no fold, no verdict, no send.
            val state = ConcordChannelCommands.foldState(ctx, sc)
            if (state.metadata == null) {
                return Output.error("control_plane_unreadable", "could not fold this community's Control Plane, so which keys the recipient may receive is unknown — not sending")
            }
            // --channel narrows the private channel keys that ride along; it never adds one the
            // recipient's Roles don't entitle them to.
            val onlyChannels =
                channelRefs
                    .map { ref -> ConcordChannelCommands.resolve(ctx, sc, ref) ?: return Output.error("not_found", "no channel '$ref'") }
                    .toSet()
                    .ifEmpty { null }
            val expiresAtMs = expiresInSecs?.let { TimeUtils.nowMillis() + it * 1000 }
            val invite =
                when (val draft = ConcordActions.draftDirectInvite(entryFor(held), state, ctx.signer.pubKey, recipient, expiresAtMs, onlyChannels)) {
                    is ConcordDirectInviteDraft.Ready -> {
                        draft.invite
                    }

                    is ConcordDirectInviteDraft.Refused -> {
                        return when (draft.reason) {
                            ConcordDirectInviteSendResult.RECIPIENT_BANNED -> Output.error("recipient_banned", "this community has banned $recipient; their join would be refused")
                            ConcordDirectInviteSendResult.INVALID_RECIPIENT -> Output.error("bad_args", "'$to' is not a 32-byte pubkey").let { 2 }
                            else -> Output.error("not_member", "this account is banned from, or no longer holds, this community")
                        }
                    }
                }
            val wrap = ConcordActions.buildDirectInvite(ctx.signer, recipient, invite)
            // --relay, else their kind-10050 DM relays, else NIP-65 read relays, else the stock set
            // (CORD-05 §6) — or AMY_BOOTSTRAP_RELAYS, so an offline run never reaches the stock set.
            val relays =
                deliverTo.ifEmpty {
                    val lists = ctx.cachedRelayListsOf(recipient) ?: RecipientRelayFetcher.fetchRelayLists(ctx.client, recipient, ctx.bootstrapRelays())
                    ConcordActions.directInviteDeliveryRelays(lists, Context.bootstrapOverride())
                }
            val ack = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            Output.emit(
                mapOf(
                    "sent" to true,
                    "wrap_id" to wrap.id,
                    "recipient" to recipient,
                    "community_id" to sc.communityId,
                    "channels" to invite.channels.map { mapOf("id" to it.id, "name" to it.name, "epoch" to it.epoch) },
                    "expires_at" to invite.expiresAt,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /**
     * Collects this account's Direct Invite wraps (`{"kinds":[1059],"#p":[me],"#k":["3313"]}`) from
     * where senders deliver them — our 10050 / NIP-65 read / stock relays, plus the DM inbox — into
     * the shared headless inbox, with the declines this account already made restored.
     */
    private suspend fun sweepDirectInvites(
        ctx: Context,
        dataDir: DataDir,
    ): ConcordDirectInviteInbox {
        val inbox = ConcordDirectInviteInbox(ctx.signer)
        inbox.restoreDeclined(ConcordInviteInboxStore(dataDir.concordInvitesFile).declined())
        val me = ctx.signer.pubKey
        val relays = ConcordActions.directInviteDeliveryRelays(ctx.cachedRelayListsOf(me), Context.bootstrapOverride()) + ctx.inboxRelays()
        val wraps = ctx.drain(relays.associateWith { listOf(ConcordActions.directInvitesFilter(me)) }).map { it.second }
        wraps.distinctBy { it.id }.forEach { inbox.offer(it) }
        return inbox
    }

    internal fun directInviteJson(view: ConcordDirectInviteView): Map<String, Any?> =
        mapOf(
            "wrap_id" to view.wrapId,
            "sender" to view.sender,
            "community_id" to view.communityId,
            "name" to view.name,
            "icon" to view.icon?.url,
            "relays" to view.invite.relays,
            "channels" to
                view.invite.channels
                    .filter { it.key.isNotBlank() }
                    .map { mapOf("id" to it.id, "name" to it.name, "epoch" to it.epoch) },
            "sent_at" to view.opened.sentAt,
            "expires_at" to view.invite.expiresAt,
            "expired" to view.expired,
            "catch_up" to view.catchUp,
        )

    /** `concord invites` — the Direct Invites waiting for this account. Read-only: nothing joins. */
    private suspend fun invites(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val views = visibleInvites(ctx, dataDir)
            Output.emit(mapOf("invites" to views.map { directInviteJson(it) })) {
                if (views.isEmpty()) {
                    "no pending direct invites"
                } else {
                    views.joinToString(System.lineSeparator()) { v ->
                        val flags = listOfNotNull("expired".takeIf { v.expired }, "catch-up".takeIf { v.catchUp }).joinToString(" ") { "[$it]" }
                        "${v.wrapId}  ${v.name.ifBlank { v.communityId.take(12) }}  from ${v.sender}" + if (flags.isNotEmpty()) "  $flags" else ""
                    }
                }
            }
            return 0
        }
    }

    /** The Direct Invites the user would be shown: none from a community they blocked, and one per community and sender. */
    internal suspend fun visibleInvites(
        ctx: Context,
        dataDir: DataDir,
    ): List<ConcordDirectInviteView> {
        val stored = ConcordStore(dataDir.concordFile).load()
        val blocked = ConcordInviteInboxStore(dataDir.concordInvitesFile).blocked()
        val pending =
            sweepDirectInvites(ctx, dataDir)
                .pending.value.values
                .filterNot { it.invite.communityId.lowercase() in blocked }
        // Fold only a held community some invite would move to a newer epoch: that is the one
        // case (a readmission after a ban) whose visibility depends on the held roster.
        val newerEpochIds =
            pending
                .filter { p -> stored.any { it.communityId.equals(p.invite.communityId, ignoreCase = true) && p.invite.rootEpoch > it.rootEpoch } }
                .mapTo(HashSet()) { it.invite.communityId.lowercase() }
        val folded = stored.filter { it.communityId.lowercase() in newerEpochIds }.associate { it.communityId.lowercase() to ConcordChannelCommands.foldState(ctx, it) }
        return ConcordDirectInviteInbox.visible(pending, stored.map { entryFor(it) }, heldStateOf = { folded[it.lowercase()] }, me = ctx.signer.pubKey)
    }

    /**
     * `concord block COMMUNITY` / `unblock COMMUNITY` — amy's own bookkeeping, as the app's is: a
     * blocked community is left when joined and its Direct Invites are never listed. Nothing in the
     * protocol says "blocked", so nothing is published beyond the Leave.
     */
    private suspend fun blockOrUnblock(
        dataDir: DataDir,
        rest: Array<String>,
        block: Boolean,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val joined = ConcordStore(dataDir.concordFile).find(handle)
        val communityId = joined?.communityId?.lowercase() ?: handle.lowercase().takeIf { HEX64.matches(it) }
        require(communityId != null) { "no joined community matching '$handle'; a community this account is not in is named by its 64-hex id (`amy concord invites` prints it)" }
        val changed = ConcordInviteInboxStore(dataDir.concordInvitesFile).setBlocked(communityId, block)
        val fields = mapOf("community_id" to communityId, "blocked" to block, "changed" to changed)
        if (!block || joined == null) {
            Output.emit(fields)
            return 0
        }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            Output.emit(fields + leaveCommunity(ctx, dataDir, joined))
            return 0
        }
    }

    /**
     * `concord accept WRAP-ID` — accepts a Direct Invite through the same join path as a link:
     * refused past `expires_at` or when the roster bans us; for a community already held, only a
     * catch-up adopting newly granted Private Channel keys on the same base (never a base move).
     */
    private suspend fun accept(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "wrap-id").lowercase()
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val pending = sweepDirectInvites(ctx, dataDir).pending.value.values
            val opened =
                pending.firstOrNull { it.wrapId == ref }
                    ?: pending.singleOrNull { it.wrapId.startsWith(ref) }
                    ?: return Output.error("not_found", "no pending direct invite with wrap id '$ref' (see `amy concord invites`)")

            val store = ConcordStore(dataDir.concordFile)
            val heldSc = store.load().firstOrNull { it.communityId.equals(opened.invite.communityId, ignoreCase = true) }
            // An unreadable held plane is no verdict (metadata is written at genesis), so it waits.
            val heldState = heldSc?.let { ConcordChannelCommands.foldState(ctx, it) }?.takeIf { it.metadata != null }

            fun done(extra: Map<String, Any?>) = mapOf("wrap_id" to opened.wrapId, "community_id" to opened.invite.communityId, "name" to opened.invite.name) + extra
            return when (val plan = ConcordDirectInviteInbox.acceptPlan(opened, heldSc?.let { entryFor(it) }, heldState, ctx.signer.pubKey)) {
                DirectInviteAcceptPlan.Expired -> {
                    Output.error("expired", "this direct invite has expired and can no longer be joined")
                }

                DirectInviteAcceptPlan.Banned -> {
                    Output.error("banned", "this community has banned this account (CORD-04)")
                }

                DirectInviteAcceptPlan.RosterNotLoaded -> {
                    Output.error("control_plane_unreadable", "could not fold this community's Control Plane, so whether it has banned you is unknown — refusing to adopt")
                }

                DirectInviteAcceptPlan.NothingNew -> {
                    Output.emit(done(mapOf("joined" to true, "already_member" to true, "catch_up" to false)))
                    0
                }

                is DirectInviteAcceptPlan.CatchUp -> {
                    // Re-applied to the record as stored NOW (the fold above took a while), never the
                    // snapshot the plan was computed from.
                    val held = store.load().firstOrNull { it.communityId == heldSc!!.communityId } ?: heldSc!!
                    val adopted = ConcordInviteVend.adoptCatchUp(entryFor(held), opened.invite, plan.channelIds) ?: plan.entry
                    store.upsert(storedFrom(held, adopted))
                    val added = adopted.privateChannels.filter { pc -> held.privateChannels.none { it.channelId.equals(pc.channelId, ignoreCase = true) && it.epoch == pc.epoch } }
                    Output.emit(done(mapOf("joined" to true, "catch_up" to true, "channels" to added.map { mapOf("id" to it.channelId, "name" to it.name, "epoch" to it.epoch) })))
                    0
                }

                // The Join is attributed to the seal-verified sender, never the bundle's claim.
                DirectInviteAcceptPlan.Join -> {
                    joinBundle(ctx, dataDir, opened.invite, emptySet(), inviteRef = "", inviteCreator = opened.sender, inviteLabel = opened.invite.label)
                }

                // Readmitted at a newer epoch after a ban: the join re-checks the ban there, and the
                // roots we already held stay banked so the history from before the ban reads.
                DirectInviteAcceptPlan.Readmit -> {
                    val code = joinBundle(ctx, dataDir, opened.invite, emptySet(), inviteRef = "", inviteCreator = opened.sender, inviteLabel = opened.invite.label)
                    val old = heldSc
                    if (code == 0 && old != null) {
                        store.find(old.communityId)?.let { now ->
                            val banked = (now.heldRoots + old.heldRoots + StoredHeldRoot(old.rootEpoch, old.root, old.controlPk, old.controlRoot)).distinctBy { it.epoch to it.root.lowercase() }
                            store.upsert(now.copy(heldRoots = banked))
                        }
                    }
                    code
                }
            }
        }
    }

    /** `concord decline WRAP-ID` — discards a Direct Invite locally; it is never listed again. */
    private fun decline(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val wrapId = args.positional(0, "wrap-id").lowercase()
        args.rejectUnknown()
        if (!HEX64.matches(wrapId)) return Output.error("bad_args", "expected the invite's full 64-hex wrap id, got '$wrapId'").let { 2 }
        ConcordInviteInboxStore(dataDir.concordInvitesFile).decline(wrapId)
        Output.emit(mapOf("declined" to wrapId))
        return 0
    }

    /**
     * `amy concord leave COMMUNITY`: what the app's Leave does. A self-signed Guestbook LEAVE
     * (CORD-02 §5) first, so members stop listing us and the next Refounding stops re-keying us,
     * then the community is forgotten here, and dropped and tombstoned in this account's Community
     * List when it is on it (CORD-02 §8), so no other client on this key keeps or re-imports it.
     * Forgotten even when no relay took the LEAVE (reported).
     */
    private suspend fun leave(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        args.rejectUnknown()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            Output.emit(leaveCommunity(ctx, dataDir, sc))
            return 0
        }
    }

    private suspend fun leaveCommunity(
        ctx: Context,
        dataDir: DataDir,
        sc: StoredCommunity,
    ): Map<String, Any?> {
        val guestbook = ConcordActions.guestbookPlane(sc.root.hexToByteArray(), sc.communityId.hexToByteArray(), sc.rootEpoch)
        val wrap = ConcordActions.buildGuestbookLeave(ctx.signer, guestbook, TimeUtils.now())
        val relays = relaysFor(ctx, sc)
        ctx.registerConcordStreamKeys(relays, listOf(guestbook.secretKey))
        val ack = ctx.publish(wrap, relays)
        ConcordStore(dataDir.concordFile).remove(sc.communityId)
        return mapOf(
            "left" to sc.communityId,
            "name" to sc.name,
            "event_id" to wrap.id,
            "announced" to ack.values.any { it.accepted },
            "list_tombstoned" to tombstoneInList(ctx, sc.communityId),
        ) + RawEventSupport.ackFields(ack)
    }

    /** Drops [communityId] from the Community List and tombstones it. False when the List holds no such membership, or could not be read or written. */
    private suspend fun tombstoneInList(
        ctx: Context,
        communityId: String,
    ): Boolean {
        val list = readCommunityList(ctx)
        if (list == null) {
            System.err.println("[concord] no relay answered for this account's Community List, so another client on this key may still show the community; re-run `amy concord publish-list --remove $communityId`")
            return false
        }
        if (list.doc.entries.none { it.id == communityId }) return false
        return try {
            writeCommunityList(ctx, list, list.doc.entries.filterNot { it.id == communityId }, list.doc.residue.withTombstone(communityId, TimeUtils.nowMillis()))
            true
        } catch (e: CliFailure) {
            System.err.println("[concord] the community is left, but its Community List tombstone was not published (${e.message}); re-run `amy concord publish-list --remove $communityId`")
            false
        }
    }

    // ---- shared helpers (used by ConcordChannelCommands too) ------------------

    private val HEX64 = Regex("^[0-9a-f]{64}$")

    /** Publishes a Guestbook Join for [sc] at its current epoch, echoing invite attribution; true if a relay took it. */
    suspend fun announceGuestbookJoin(
        ctx: Context,
        sc: StoredCommunity,
        inviteCreator: String?,
        inviteLabel: String?,
    ): Boolean {
        val creator = inviteCreator?.lowercase()?.takeIf { HEX64.matches(it) }
        val label = inviteLabel?.takeIf { creator != null && it.isNotBlank() }
        val guestbook = ConcordActions.guestbookPlane(sc.root.hexToByteArray(), sc.communityId.hexToByteArray(), sc.rootEpoch)
        val wrap = ConcordActions.buildGuestbookJoin(ctx.signer, guestbook, TimeUtils.now(), creator, label)
        val relays = relaysFor(ctx, sc)
        ctx.registerConcordStreamKeys(relays, listOf(guestbook.secretKey))
        return ctx.publish(wrap, relays).values.any { it.accepted }
    }

    /**
     * Whether [sc] carries a valid owner tombstone (CORD-02 §9). Death wins every race: no rekey,
     * recovery or Refounding moves a dissolved community forward.
     */
    suspend fun isDissolved(
        ctx: Context,
        sc: StoredCommunity,
    ): Boolean {
        val grave = ConcordDissolution.planeKey(sc.communityId)
        val relays = relaysFor(ctx, sc)
        ctx.registerConcordStreamKeys(relays, listOf(grave.secretKey))
        val wraps = ctx.drain(relays.associateWith { listOf(ConcordActions.planeFilter(grave.publicKeyHex)) }, pendingOnAuthRequired = true).map { it.second }
        return ConcordDissolution.isDissolved(wraps, sc.communityId, sc.owner)
    }

    fun parseRelays(csv: String?): List<String> = csv?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()

    fun normalize(urls: List<String>): Set<NormalizedRelayUrl> = urls.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }.toSet()

    suspend fun relaysFor(
        ctx: Context,
        sc: StoredCommunity,
    ): Set<NormalizedRelayUrl> = normalize(sc.relays).ifEmpty { ctx.outboxRelays() }

    /**
     * The Control Plane keys for [sc] as this account holds them (CORD-02 §5): staff
     * (write key held), member (address held, read-only), or legacy (pre-split, keyed
     * by the `community_root` alone).
     */
    fun controlPlaneKeysFor(sc: StoredCommunity) =
        ConcordActions.controlPlaneKeys(
            communityRoot = sc.root.hexToByteArray(),
            communityId = sc.communityId.hexToByteArray(),
            rootEpoch = sc.rootEpoch,
            controlPk = sc.controlPk.ifBlank { null },
            controlRoot = sc.controlRoot.ifBlank { null },
        )

    /**
     * Adopts the `control_root` a staff-making Grant delivered to us (CORD-04 §3), persisting it to
     * the local store and returning the now-writable keys — or null when nothing was delivered.
     *
     * The decision itself is [ConcordReceive.deliveredControlRoot], shared with Amethyst: it fails
     * closed unless our own fold seats us as staff, the wrap opens under the granter↔member pairwise
     * key, it names this epoch, and the secret derives to exactly the `control_pk` we already hold.
     *
     * Local-only on purpose: Amethyst republishes the kind-13302 list on adoption so a user's other
     * devices follow, and doing that here would need amy to rebuild and sign the whole list. A CLI
     * adoption therefore unblocks *this* account's writes; other devices adopt from their own fold.
     */
    suspend fun adoptDeliveredControlRoot(
        ctx: Context,
        dataDir: DataDir,
        sc: StoredCommunity,
        editions: List<ControlEdition>,
    ): Pair<StoredCommunity, ControlPlaneKeys>? {
        val entry = entryFor(sc)
        val authority = AuthorityResolver.resolve(editions, sc.communityId.hexToByteArray(), sc.owner)
        val delivered = ConcordReceive.deliveredControlRoot(entry, editions, authority, ctx.signer) ?: return null
        val updated = sc.copy(controlRoot = delivered)
        ConcordStore(dataDir.concordFile).upsert(updated)
        return updated to controlPlaneKeysFor(updated)
    }

    /** The quartz list entry a [StoredCommunity] describes — the shape every commons helper takes. */
    fun entryFor(sc: StoredCommunity) = sc.channelCuts.entries.fold(entryShape(sc)) { entry, (id, epoch) -> ConcordChannelKeyring.withCut(entry, id, epoch) }

    private fun entryShape(sc: StoredCommunity) =
        ConcordCommunityListEntry(
            id = sc.communityId,
            owner = sc.owner,
            ownerSalt = sc.ownerSalt,
            root = sc.root,
            rootEpoch = sc.rootEpoch,
            controlPk = sc.controlPk.ifBlank { null },
            controlRoot = sc.controlRoot.ifBlank { null },
            heldRoots = sc.heldRoots.map { HeldRoot(it.epoch, it.root, it.controlPk.ifBlank { null }, it.controlRoot.ifBlank { null }) },
            privateChannels = sc.privateChannels.map { PrivateChannelKey(it.channelId, it.key, it.epoch, it.name, it.extras) },
            relays = sc.relays,
            name = sc.name,
            inviteRef = sc.inviteRef.ifBlank { null },
        )

    /** Folds [entry] back into the stored shape after a rotation is adopted. */
    fun storedFrom(
        sc: StoredCommunity,
        entry: ConcordCommunityListEntry,
    ) = sc.copy(
        root = entry.root,
        rootEpoch = entry.rootEpoch,
        controlPk = entry.controlPk ?: "",
        controlRoot = entry.controlRoot ?: "",
        heldRoots = entry.heldRoots.map { StoredHeldRoot(it.epoch, it.key, it.controlPk ?: "", it.controlRoot ?: "") },
        relays = entry.relays,
        name = entry.name.ifBlank { sc.name },
        inviteRef = entry.inviteRef ?: sc.inviteRef,
        privateChannels = entry.privateChannels.filter { it.key.isNotBlank() }.map { StoredPrivateChannel(it.channelId, it.key, it.epoch, it.name, it.extras) },
        channelCuts = ConcordChannelKeyring.cutsOf(entry),
    )

    /**
     * `concord recover [COMMUNITY] [--rejoin]` — stranded detection (CORD-05/06).
     *
     * A Refounding carries only `(newRoot, newEpoch, rotator)` and **no recipient list**, so a
     * member simply left out of the rekey receives nothing and sits on the dead epoch while
     * everyone else moves on. The invite link the membership was joined through is re-minted at
     * the current epoch, so a live bundle there at a **strictly higher** epoch says we were left
     * behind.
     *
     * A bundle is NOT proof of continuity (nothing binds `community_root` to `community_id`), so
     * this verb only reports by default — a link creator must not be able to relocate everyone who
     * joined through their link (CORD-06 §2: the base moves only by a verifiable rekey).
     * `--rejoin` is the user explicitly re-accepting that link: the same trust decision as `join`.
     *
     * Ban-gated at the epoch we are leaving and **fails closed** (no fold, no verdict, no rejoin);
     * a dissolved community is never moved (CORD-02 §9).
     */
    private suspend fun recover(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positionalOrNull(0)
        val rejoin = args.bool("rejoin")
        args.rejectUnknown()
        val store = ConcordStore(dataDir.concordFile)
        val targets =
            if (handle != null) {
                listOf(store.find(handle) ?: return notFound(handle))
            } else {
                store.load()
            }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val results = mutableListOf<Map<String, Any?>>()
            for (sc in targets) {
                fun skip(reason: String) = mapOf("community_id" to sc.communityId, "name" to sc.name, "stranded" to false, "recovered" to false, "reason" to reason)

                val inviteRef = sc.inviteRef.ifBlank { null }
                if (inviteRef == null) {
                    results += skip("no_invite_ref")
                    continue
                }
                val parsed = ConcordActions.parseInviteLink(inviteRef)
                if (parsed == null) {
                    results += skip("bad_invite_ref")
                    continue
                }
                if (isDissolved(ctx, sc)) {
                    results += skip("dissolved")
                    continue
                }
                val relays = (normalize(parsed.fragment.relays) + normalize(sc.relays)).ifEmpty { ctx.outboxRelays() }
                val wraps = ctx.drain(relays.associateWith { listOf(ConcordActions.bundleFilter(parsed.linkSignerPubKey)) }).map { it.second }
                // Only a LIVE bundle counts: an expired or revoked link is not a rotation we missed.
                val bundle = (ConcordActions.classifyInvite(wraps, parsed.linkSignerPubKey, parsed.fragment.token) as? InviteBundleStatus.Live)?.invite
                if (bundle == null) {
                    results += skip("no_live_bundle")
                    continue
                }

                // Fold the epoch we are leaving to learn whether it banned us. No fold, no verdict.
                val cp = controlPlaneKeysFor(sc)
                ctx.registerConcordStreamKeys(relays, listOfNotNull(cp.signer?.secretKey))
                val controlWraps = ctx.drain(relays.associateWith { listOf(ConcordActions.planeFilter(cp.address)) }, pendingOnAuthRequired = true).map { it.second }
                val editions = ConcordActions.controlEditions(controlWraps, cp)
                if (editions.isEmpty()) {
                    results += skip("control_plane_not_folded")
                    continue
                }
                val bannedHere = AuthorityResolver.resolve(editions, sc.communityId.hexToByteArray(), sc.owner).isBanned(ctx.signer.pubKey)
                val entry = entryFor(sc)
                if (!ConcordActions.isStranded(entry, bundle, bannedHere)) {
                    results += skip(if (bannedHere) "banned" else "already_current") + ("root_epoch" to sc.rootEpoch)
                    continue
                }
                if (!rejoin) {
                    results +=
                        mapOf(
                            "community_id" to sc.communityId,
                            "name" to sc.name,
                            "stranded" to true,
                            "recovered" to false,
                            "reason" to "rejoin_required",
                            "root_epoch" to sc.rootEpoch,
                            "link_epoch" to bundle.rootEpoch,
                        )
                    continue
                }
                val merged = ConcordActions.rejoinStranded(entry, bundle, bannedHere) ?: continue
                val stored = storedFrom(sc, merged)
                store.upsert(stored)
                announceGuestbookJoin(ctx, stored, bundle.creatorNpub, bundle.label)
                results +=
                    mapOf(
                        "community_id" to sc.communityId,
                        "name" to sc.name,
                        "stranded" to true,
                        "recovered" to true,
                        "from_epoch" to sc.rootEpoch,
                        "root_epoch" to merged.rootEpoch,
                    )
            }
            Output.emit(mapOf("communities" to results))
            return 0
        }
    }

    /**
     * `concord rekey [COMMUNITY]` — follow a Refounding we WERE re-keyed for (CORD-06).
     *
     * The normal counterpart to [recover]: a retained member gets a per-recipient blob on the next
     * epoch's base-rekey plane, and opening it yields the new root. Amethyst drains this on its
     * revision tick; amy has no tick, so it is a verb. Without it a Refounding launched from the CLI
     * strands every other CLI member even though their blob is sitting on the relay.
     *
     * The rotator is authorized against the roster of the epoch being **left** — `hasPermission`,
     * never `effectivePermissions`, so a banned BAN-holder cannot rotate us — and must cite the
     * Grant it acts under (`vac`, CORD-06 §3) at a version that fold has synced; the owner cites
     * nothing. Racing honored rotations converge on the lowest new root. Fails closed: a plane that
     * will not fold yields no verdict and the community is skipped. A dissolved community is never
     * moved (CORD-02 §9).
     */
    private suspend fun rekey(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positionalOrNull(0)
        args.rejectUnknown()
        val store = ConcordStore(dataDir.concordFile)
        val targets = if (handle != null) listOf(store.find(handle) ?: return notFound(handle)) else store.load()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val results = mutableListOf<Map<String, Any?>>()
            for (sc in targets) {
                if (isDissolved(ctx, sc)) {
                    results += mapOf("community_id" to sc.communityId, "name" to sc.name, "rekeyed" to false, "reason" to "dissolved", "root_epoch" to sc.rootEpoch)
                    continue
                }
                val relays = relaysFor(ctx, sc)
                // Authorize against the epoch we are LEAVING — the last plane we can fold.
                val cp = controlPlaneKeysFor(sc)
                ctx.registerConcordStreamKeys(relays, listOfNotNull(cp.signer?.secretKey))
                val controlWraps = ctx.drain(relays.associateWith { listOf(ConcordActions.planeFilter(cp.address)) }, pendingOnAuthRequired = true).map { it.second }
                val editions = ConcordActions.controlEditions(controlWraps, cp)
                if (editions.isEmpty()) {
                    results += mapOf("community_id" to sc.communityId, "name" to sc.name, "rekeyed" to false, "reason" to "control_plane_not_folded")
                    continue
                }
                val entry = entryFor(sc)
                val authority = AuthorityResolver.resolve(editions, sc.communityId.hexToByteArray(), sc.owner)
                val honored = { r: ReceivedRefounding -> ConcordReceive.isHonoredRotation(entry, editions, authority, r) }

                val baseRekey = ConcordActions.nextBaseRekeyPlane(sc.root.hexToByteArray(), sc.communityId.hexToByteArray(), sc.rootEpoch)
                ctx.registerConcordStreamKeys(relays, listOf(baseRekey.secretKey))
                val wraps = ctx.drain(relays.associateWith { listOf(ConcordActions.planeFilter(baseRekey.publicKeyHex)) }, pendingOnAuthRequired = true).map { it.second }
                val received = ConcordActions.openBaseRekey(wraps, baseRekey, ctx.signer, sc.communityId, sc.root.hexToByteArray(), sc.rootEpoch, accept = honored)
                if (received == null) {
                    // Distinguish "no blob at all" from "only rotations we refuse to honor".
                    val any = ConcordActions.openBaseRekey(wraps, baseRekey, ctx.signer, sc.communityId, sc.root.hexToByteArray(), sc.rootEpoch)
                    val reason = if (any == null) "no_blob_for_us" else "unauthorized_rotator"
                    results += mapOf("community_id" to sc.communityId, "name" to sc.name, "rekeyed" to false, "reason" to reason, "root_epoch" to sc.rootEpoch) + (if (any != null) mapOf("rotator" to any.rotator) else emptyMap())
                    continue
                }
                if (received.newEpoch <= sc.rootEpoch) {
                    results += mapOf("community_id" to sc.communityId, "name" to sc.name, "rekeyed" to false, "reason" to "already_current", "root_epoch" to sc.rootEpoch)
                    continue
                }
                val adopted = ConcordReceive.withAdoptedRoot(entry, received.newRoot, received.newEpoch, received.newControlPk, received.newControlRoot)
                // A rotation we adopted supersedes any Refounding of ours still reserved.
                store.upsert(storedFrom(sc, adopted).copy(pendingRefounding = null))
                results += mapOf("community_id" to sc.communityId, "name" to sc.name, "rekeyed" to true, "from_epoch" to sc.rootEpoch, "root_epoch" to received.newEpoch, "rotator" to received.rotator)
            }
            // Then every Private Channel's own rotations (CORD-06 §2), off the records as stored now —
            // a base adoption above may have moved the root they are sealed under. Not only the held
            // ones: a conversion to Private hands a keyless member its first key the same way.
            val channelResults = mutableListOf<Map<String, Any?>>()
            for (id in targets.map { it.communityId }) {
                val fresh = store.load().firstOrNull { it.communityId == id } ?: continue
                if (isDissolved(ctx, fresh)) continue
                channelResults += ConcordPrivateChannelCommands.followChannelRekeys(ctx, store, ConcordModCommands.load(ctx, fresh)).results
            }
            Output.emit(mapOf("communities" to results, "channel_rekeys" to channelResults))
            return 0
        }
    }

    /**
     * This account's CORD-05 Invite List (kind 13303) — the creator's private, self-encrypted record
     * of every link they minted, so a rotation can refresh those links instead of orphaning them.
     * Empty when none was ever published.
     */
    suspend fun readInviteList(ctx: Context): ConcordInviteListDocument? {
        val relays = ctx.outboxRelays()
        if (relays.isEmpty()) return null
        val filter = Filter(kinds = listOf(ConcordInviteListEvent.KIND), authors = listOf(ctx.signer.pubKey))
        // Terminal reasons, not just events: a drain returns nothing both when a relay served us and
        // had nothing AND when nobody answered. Reading the second as "no list yet" is how the
        // read-merge-write below wipes the signer_sk of every link it failed to read.
        val result = ctx.drainResult(relays.associateWith { listOf(filter) })
        val newest =
            result
                .events
                // Filter by kind BEFORE picking the newest — a stray event at this coordinate would
                // otherwise make the list read as unreadable and refuse every later write.
                .mapNotNull { it.second as? ConcordInviteListEvent }
                .maxByOrNull { it.createdAt }
                ?: return if (result.anyRelayServed) ConcordInviteListDocument.EMPTY else null
        return newest.decrypt(ctx.signer)
    }

    /**
     * Merges [patch] into the published list and republishes it, returning the merged document when
     * it landed and null when it did not.
     *
     * Read-merge-write, and **aborts rather than overwriting** when the read fails: kind 13303 is
     * replaceable, so writing a patch-only document over a list we could not read deletes every
     * other link's `signer_sk`. Those secrets cannot be regenerated, and losing one orphans its
     * link at the next rotation, stranding everyone holding that URL.
     *
     * Account-scoped, like the coordinate itself — (13303, me, "") is one list for every community,
     * so reading or writing it on a single community's relays would fork it.
     */
    suspend fun publishInviteList(
        ctx: Context,
        patch: ConcordInviteListDocument,
    ): ConcordInviteListDocument? {
        val relays = ctx.outboxRelays()
        if (relays.isEmpty()) return null
        val base = readInviteList(ctx) ?: return null
        val merged = ConcordInviteList.merge(base, patch)
        val event = ConcordInviteListEvent.create(ctx.signer, merged, TimeUtils.now())
        return if (ctx.publish(event, relays).values.any { it.accepted }) merged else null
    }

    /** Opens every Guestbook motion at [sc]'s current epoch (CORD-02 §5); empty when the plane can't be read. */
    suspend fun guestbookEntriesOf(
        ctx: Context,
        sc: StoredCommunity,
    ): List<GuestbookEntry> = guestbookOpenedOf(ctx, sc).flatMap { it.entries }

    /** Every Guestbook wrap of [sc]'s live epoch, opened: its membership entries and any Timeout or Nickname rumor. */
    suspend fun guestbookOpenedOf(
        ctx: Context,
        sc: StoredCommunity,
    ): List<ConcordActions.OpenedGuestbookWrap> =
        runCatching {
            val gb = ConcordActions.guestbookPlane(sc.root.hexToByteArray(), sc.communityId.hexToByteArray(), sc.rootEpoch)
            val relays = relaysFor(ctx, sc)
            ctx.registerConcordStreamKeys(relays, listOf(gb.secretKey))
            ctx
                .drain(relays.associateWith { listOf(ConcordActions.planeFilter(gb.publicKeyHex)) }, pendingOnAuthRequired = true)
                .map { ConcordActions.openGuestbookWrap(it.second, gb) }
        }.getOrDefault(emptyList())

    /**
     * The Guestbook's moderation as a reader sees it right now (CORD-04 §8, §10): each member's
     * deciding Timeout (running or not) and the nicknames that show, a running Timeout silencing
     * its target's own. The same quartz folds the app's session runs.
     */
    class GuestbookModeration(
        val timeouts: Map<HexKey, ConcordTimeout>,
        val nicknames: Map<HexKey, String>,
    )

    fun moderationOf(
        opened: List<ConcordActions.OpenedGuestbookWrap>,
        authority: AuthorityResolver?,
        nowMs: Long = TimeUtils.nowMillis(),
    ): GuestbookModeration {
        val rumors = opened.mapNotNull { it.moderation }
        val timeouts = ConcordTimeouts.fold(rumors, nowMs, authority)
        return GuestbookModeration(timeouts, ConcordNicknames.displayNames(ConcordNicknames.fold(rumors, nowMs, authority, timeouts)))
    }

    /**
     * Compliance with a Kick against this account (CORD-04 §6). Amethyst drains this on its
     * revision tick; amy has no tick, so a command that folds the community is the moment to
     * check. When the Guestbook, coalesced against [authority], carries an honored Kick naming us
     * that postdates this membership, the community is dropped locally (as a Leave does) and the
     * command stops with `kicked`. A re-invite re-joins. An unreadable Guestbook is no verdict.
     */
    suspend fun kickedGuard(
        ctx: Context,
        dataDir: DataDir,
        sc: StoredCommunity,
        authority: AuthorityResolver,
    ): Int? {
        val coalesced = Guestbook.coalesce(guestbookEntriesOf(ctx, sc), TimeUtils.nowMillis(), authority)
        val kick = ConcordActions.honoredKickAgainst(coalesced, ctx.signer.pubKey, sc.owner, sc.addedAt) ?: return null
        ConcordStore(dataDir.concordFile).remove(sc.communityId)
        return Output.error(
            "kicked",
            "${kick.author} kicked this account from '${sc.name}' (CORD-04 §6), so it left the community locally; a new invite re-joins",
            mapOf("community_id" to sc.communityId, "kicked_by" to kick.author),
        )
    }

    fun notFound(handle: String): Int {
        Output.error("not_found", "no joined community matching '$handle' — run `amy concord list`")
        return 1
    }
}
