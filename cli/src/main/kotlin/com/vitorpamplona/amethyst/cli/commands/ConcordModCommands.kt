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
import com.vitorpamplona.amethyst.cli.stores.ConcordStore
import com.vitorpamplona.amethyst.cli.stores.StoredCommunity
import com.vitorpamplona.amethyst.cli.stores.StoredPendingRefounding
import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.amethyst.commons.actions.ConcordModeration
import com.vitorpamplona.amethyst.commons.actions.ConcordPrivateChannels
import com.vitorpamplona.amethyst.commons.actions.ConcordReceive
import com.vitorpamplona.amethyst.commons.model.concord.ConcordRoleRules
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord02Community.ConcordDissolution
import com.vitorpamplona.quartz.concord.cord02Community.Guestbook
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelKeyring
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordDisappearing
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityResolver
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordBanLift
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordLimits
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEdition
import com.vitorpamplona.quartz.concord.cord04Roles.RoleEntity
import com.vitorpamplona.quartz.concord.cord04Roles.nicknames.ConcordNicknameEvent
import com.vitorpamplona.quartz.concord.cord04Roles.nicknames.ConcordNicknames
import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeoutEvent
import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeouts
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteListDocument
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteRegistry
import com.vitorpamplona.quartz.concord.cord05Invites.InviteBundleStatus
import com.vitorpamplona.quartz.concord.cord06Rekey.ConcordChannelRekey
import com.vitorpamplona.quartz.concord.cord06Rekey.ConcordRefounding
import com.vitorpamplona.quartz.concord.cord06Rekey.IncompleteControlPlaneException
import com.vitorpamplona.quartz.concord.cord06Rekey.PendingRefounding
import com.vitorpamplona.quartz.concord.crypto.ControlPlaneKeys
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.TimeUtils

/** `amy concord roles|role|grant|ban|unban` — Control Plane roles & moderation (CORD-04). */
object ConcordModCommands {
    /** Lists the community's live roles and current banlist. */
    suspend fun roles(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        args.rejectUnknown()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (_, editions) = load(ctx, sc, dataDir)
            val state = ConcordCommunityState.fold(editions, sc.communityId.hexToByteArray(), sc.owner)
            Output.emit(
                mapOf(
                    "roles" to
                        // Rank order, as every client lists them (position, then id).
                        ConcordRoleRules.byRank(state.roles).map { (id, r) ->
                            mapOf("id" to id, "name" to r.name, "position" to r.position, "permissions" to r.permissions)
                        },
                    // The role-holder roster AFTER the authority fixpoint, so a grant that was
                    // published but dropped on fold (granter didn't outrank the role or the member)
                    // is visibly absent here rather than looking like it landed.
                    "grants" to
                        state.authority.roleHolders().sorted().map { member ->
                            mapOf(
                                "member" to member,
                                "rank" to state.authority.rank(member),
                                "roles" to ConcordRoleRules.byRank(state.authority.roles().filterKeys { it in state.authority.rolesOf(member) }).map { it.value.name },
                            )
                        },
                    "banned" to ConcordModeration.currentBanned(editions, sc.communityId.hexToByteArray(), sc.owner).toList(),
                    // CORD-05 §5: the folded Invite Registries are the Public/Private source of truth.
                    "public" to state.isPublic,
                    "live_invite_links" to state.liveInviteLinks.size,
                    "invite_registries" to state.inviteRegistries.mapValues { it.value.size },
                ),
            )
            return 0
        }
    }

    /**
     * Publishes this account's Invite Registry (CORD-05 §5, `vsk 8`) after a mint or a retire of
     * [sc]'s links, and reports the Public/Private mode around it. Best-effort, like Amethyst's: a
     * link works without its registry, so a missing permission or `control_root` only skips the edit.
     *
     * [list] is the Invite List as just written (null when unreadable); the next registry is
     * [ConcordInviteRegistry.nextLinks] over this account's honored head, so expired and tombstoned
     * links drop out and links minted before any registry existed are re-listed.
     */
    internal suspend fun publishInviteRegistry(
        ctx: Context,
        sc: StoredCommunity,
        dataDir: DataDir,
        list: ConcordInviteListDocument?,
        minted: List<String> = emptyList(),
        retired: List<String> = emptyList(),
    ): Map<String, Any?> {
        val (cp, editions) = load(ctx, sc, dataDir)
        val cid = sc.communityId.hexToByteArray()
        val before = ConcordCommunityState.fold(editions, cid, sc.owner)
        val me = ctx.signer.pubKey
        val privatizes = before.retiringWouldPrivatize(retired)
        val authorized = before.authority.isOwner(me) || before.authority.hasPermission(me, ConcordPermissions.CREATE_INVITE)
        val next = ConcordInviteRegistry.nextLinks(before.registryOf(me), list, sc.communityId, TimeUtils.now(), minted, retired)
        val wrap =
            if (authorized && cp.canWrite) {
                ConcordModeration.setInviteRegistry(ctx.signer, cp, cid, next, editions, TimeUtils.now(), owner = sc.owner)
            } else {
                System.err.println("[concord] invite registry not published: this account ${if (!authorized) "does not hold CREATE_INVITE" else "holds no control_root"} (CORD-05 §5)")
                null
            }
        val published = wrap != null && ctx.publish(wrap, ConcordCommands.relaysFor(ctx, sc)).values.any { it.accepted }
        // The mode as it reads once the edition lands: the same fold, with it.
        val after = if (published) ConcordCommunityState.fold(editions + ConcordActions.controlEditions(listOf(wrap), cp), cid, sc.owner) else before
        return mapOf(
            "registry_published" to published,
            "public" to after.isPublic,
            "live_invite_links" to after.liveInviteLinks.size,
        ) + (if (privatizes) mapOf("privatized" to true, "refound_required" to true) else emptyMap())
    }

    /** Defines a new role: `role <community> <name> <position> PERM...` (perms by name, e.g. BAN KICK). */
    suspend fun defineRole(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        // --delete ROLE-ID deletes a Role (terminal); --id ROLE-ID edits one instead of creating it.
        val deleteId = args.flag("delete")?.lowercase()
        val editId = args.flag("id")?.lowercase()
        val nameFlag = args.flag("name")
        val positionFlag = args.flag("position")
        val addPerms = args.flag("add-perm")
        val removePerms = args.flag("remove-perm")
        args.rejectUnknown()
        require(deleteId == null || editId == null) { "--delete and --id are two different actions" }
        if (deleteId != null) {
            args.rejectExtraPositionals(1)
            require(listOf(nameFlag, positionFlag, addPerms, removePerms).all { it == null }) { "--delete takes no other change" }
        }
        // A new Role takes its name and position; an edit changes only what it is given.
        // A flag takes the place of its positional, so what follows moves up one.
        var next = 1
        val changing = deleteId != null || editId != null
        // An edit by flag names what it changes: the words beside it are permissions, or a position.
        val byFlag = changing && (nameFlag != null || positionFlag != null)
        val name =
            nameFlag ?: when {
                byFlag -> null
                changing -> args.positionalOrNull(next++)
                else -> args.positional(next++, "name")
            }
        val positionText =
            positionFlag ?: when {
                byFlag && args.positionalOrNull(next)?.toLongOrNull() == null -> null
                changing -> args.positionalOrNull(next++)
                else -> args.positional(next++, "position")
            }
        val position = positionText?.let { requireNotNull(it.toLongOrNull()) { "position must be an integer" } }
        // Permission words replace the Role's whole set (`none` empties it); --add-perm/--remove-perm edit it.
        val permWords = args.positional.drop(next)
        val permBits = if (permWords.isEmpty()) null else permBitsOf(permWords.filterNot { it.equals("none", ignoreCase = true) })
        val addBits = permBitsOf(addPerms?.split(',').orEmpty())
        val removeBits = permBitsOf(removePerms?.split(',').orEmpty())
        // The CORD-04 §2/§3 rules every reader enforces at fold, refused here as bad input.
        require(name == null || name.isNotBlank()) { "a role needs a name" }
        require(name == null || ConcordLimits.nameFits(name)) { "role name exceeds ${ConcordLimits.NAME_MAX_BYTES} bytes" }
        require(position == null || position >= 1) { "position must be 1 or greater (position 0 is the owner's)" }
        require(editId == null || name != null || position != null || permBits != null || addBits.isNotEmpty() || removeBits.isNotEmpty()) {
            "role --id needs a change: --name, --position, --add-perm, --remove-perm, or NAME POSITION PERM…"
        }
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val store = ConcordStore(dataDir.concordFile)
            val control = ConcordPrivateChannelCommands.loadCurrentKeys(ctx, store, sc, dataDir)
            val (cp, loaded) = control
            writeGuard(cp)?.let { return it }
            val communityId = sc.communityId.hexToByteArray()
            val existingId = deleteId ?: editId
            val state = control.state()
            val existing = existingId?.let { state.roles[it] ?: return Output.error("not_found", "no live role '$it'") }
            val roleId = existingId?.hexToByteArray() ?: RandomInstance.bytes(32)
            val role =
                if (deleteId != null) {
                    existing!!.copy(deleted = true)
                } else {
                    val base = existing ?: RoleEntity()
                    // Bits this client doesn't name survive an edit that only adds or removes.
                    val kept = permBits?.let { ConcordPermissions.of(*it.toIntArray()) } ?: base.permissionBits()
                    val permissions = (kept union ConcordPermissions.of(*addBits.toIntArray())) minus ConcordPermissions.of(*removeBits.toIntArray())
                    base.copy(name = name ?: base.name, position = position ?: base.position, permissions = permissions.toWire(), deleted = false)
                }
            // Every reader drops an edition its author couldn't write, so publishing one would only look done.
            if (!state.authority.canWriteRole(ctx.signer.pubKey, roleId.toHexKey(), role)) {
                return Output.error("forbidden", "writing this role takes MANAGE_ROLES, a rank above it where it stands and where it goes, and every permission it carries (CORD-04 §2)")
            }
            val relays = ConcordCommands.relaysFor(ctx, sc)
            // An edit that drops a bit, moves the Role down or deletes it reduces its holders: each
            // one's Tenure goes first (CORD-04 §9), and the edit is refused when we can't seal one whole.
            val tenures =
                try {
                    ConcordModeration.roleEditTenures(ctx.signer, cp, communityId, roleId.toHexKey(), role, loaded, TimeUtils.now(), owner = sc.owner)
                } catch (_: UserNoticeException) {
                    return Output.error("cannot_seal", "a holder of this role has standing this account can't seal whole (CORD-04 §9); the edit waits for someone who can")
                }
            for (t in tenures) {
                if (ctx.publish(t, relays).values.none { it.accepted }) return Output.error("publish_failed", "no relay accepted a Tenure the role edit owes")
            }
            val editions = if (tenures.isEmpty()) loaded else loaded + ConcordActions.controlEditions(tenures, cp)
            val wrap = ConcordModeration.defineRole(ctx.signer, cp, communityId, roleId, role, editions, TimeUtils.now(), owner = sc.owner)
            val ack = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            // A Role's permissions or its deletion can open or close a private channel, like a Grant.
            val access = ConcordPrivateChannelCommands.reconcileAccess(ctx, store, control.community, state, editions + ConcordActions.controlEditions(listOf(wrap), cp))
            Output.emit(
                mapOf(
                    "role_id" to roleId.toHexKey(),
                    "name" to role.name,
                    "position" to role.position,
                    "permissions" to permNames(role.permissionBits()),
                    "deleted" to role.deleted,
                    "tenures" to tenures.size,
                ) + access + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** Grants a role to a member: `grant <community> <user> <roleId>`. */
    suspend fun grant(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val userRef = args.positional(1, "user")
        // ROLE-ID, a comma-separated list of them (the member's whole Role set), or `none` to strip all.
        val roleArg = args.positional(2, "roleId")
        val roleIds =
            if (roleArg == "none") {
                emptyList()
            } else {
                roleArg
                    .split(",")
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() }
                    .distinct()
            }
        args.rejectUnknown()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val member = ctx.requireUserHex(userRef)
            val store = ConcordStore(dataDir.concordFile)
            val loaded = ConcordPrivateChannelCommands.loadCurrentKeys(ctx, store, sc, dataDir)
            val (cp, granting) = loaded
            writeGuard(cp)?.let { return it }
            val relays = ConcordCommands.relaysFor(ctx, sc)
            val state = loaded.state()
            val authority = state.authority
            // A Grant replaces the member's whole Role set: one that drops a Role is a strip, and
            // writes the member's Tenure first (CORD-04 §9).
            val held = authority.rolesOf(member)
            grantRefusal(state, ctx.signer.pubKey, member, roleIds.toSet())?.let { (code, message) -> return Output.error(code, message) }
            val strips = (held - roleIds.toSet()).isNotEmpty()
            // A strip whose sealer can't seal the member's standing whole MUST be refused (CORD-04 §9).
            if (strips && !ConcordModeration.canSealWhole(granting, sc.communityId.hexToByteArray(), sc.owner, ctx.signer.pubKey, member)) {
                return Output.error("cannot_seal", "this member's standing can't be sealed whole by this account (CORD-04 §9); the strip waits for someone who can")
            }
            val editions = if (strips) publishTenure(ctx, cp, sc, member, granting, relays) else granting
            // A Grant that first makes its member staff must carry the write secret in the same
            // edition (CORD-04 §3); ConcordModeration wraps it pairwise when the granted roles
            // hold a Control-writing bit and we hold the secret to deliver.
            val wrap =
                ConcordModeration.grantWithStaffDelivery(
                    actor = ctx.signer,
                    controlPlane = cp,
                    communityId = sc.communityId.hexToByteArray(),
                    member = member,
                    roleIds = roleIds,
                    current = editions,
                    createdAt = TimeUtils.now(),
                    owner = sc.owner,
                    controlRoot =
                        loaded.community.controlRoot
                            .ifBlank { null }
                            ?.hexToByteArray(),
                    epoch = sc.rootEpoch,
                )
            val ack = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            // Role-gated channel keys follow the Grant (CORD-03/06): vend what it opened, rotate what it closed.
            val after = editions + ConcordActions.controlEditions(listOf(wrap), cp)
            val access = ConcordPrivateChannelCommands.reconcileAccess(ctx, store, loaded.community, state, after)
            Output.emit(mapOf("member" to member, "roles" to roleIds, "tenure" to (editions !== granting)) + access + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    /**
     * Why every reader would drop a Grant by [actor] giving [member] exactly [roleIds] (CORD-04 §2-3),
     * or null when it lands: it takes MANAGE_ROLES, a strict outrank of the member (never the owner)
     * and of every Role it adds or takes, and a live Role behind each id. Published anyway it would
     * print success and change nothing.
     */
    private fun grantRefusal(
        state: ConcordCommunityState,
        actor: HexKey,
        member: HexKey,
        roleIds: Set<String>,
    ): Pair<String, String>? {
        val authority = state.authority
        roleIds.firstOrNull { it !in state.roles }?.let { return "not_found" to "no live role '$it' (`amy concord roles` lists them)" }
        if (authority.isOwner(member)) return "forbidden" to "the owner holds every permission and takes no role (CORD-04 §3)"
        if (authority.isOwner(actor)) return null
        if (!authority.canActOn(actor, member, ConcordPermissions.MANAGE_ROLES)) return "forbidden" to "granting takes MANAGE_ROLES and a strict outrank of $member (CORD-04 §3)"
        val rank = authority.rank(actor) ?: return "forbidden" to "this account holds no rank in the community (CORD-04 §3)"
        val held = authority.rolesOf(member)
        val moved = (roleIds - held) + (held - roleIds)
        moved.firstOrNull { id -> state.roles[id]?.let { it.position <= rank } == true }?.let { return "forbidden" to "this account does not outrank role '$it' (CORD-04 §3, equal cannot act on equal)" }
        return null
    }

    /** Bans a member: `ban <community> <user>`. */
    suspend fun ban(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = banOrUnban(dataDir, rest, ban = true)

    /**
     * Dissolves a community (CORD-02 §9): `dissolve <community> --yes`. Publishes the owner-signed,
     * `eid`-bound tombstone at the community's dissolved address. Owner-only and irreversible, hence
     * the mandatory `--yes`.
     */
    suspend fun dissolve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val confirmed = args.bool("yes")
        args.rejectUnknown()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)
        if (!confirmed) return Output.error("confirm", "dissolving '$handle' is irreversible; re-run with --yes")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            if (!sc.owner.equals(ctx.signer.pubKey, ignoreCase = true)) {
                return Output.error("not_owner", "only the owner can dissolve '$handle' (CORD-02 §9)")
            }
            val wrap = ConcordDissolution.build(ctx.signer, sc.communityId)
            val relays = ConcordCommands.relaysFor(ctx, sc)
            // A relay that gates the plane on NIP-42 wants AUTH as the stream key the wrap is signed by.
            ctx.registerConcordStreamKeys(relays, listOf(ConcordDissolution.planeKey(sc.communityId).secretKey))
            val ack = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            Output.emit(mapOf("community" to sc.communityId, "dissolved" to true) + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    /**
     * `timer COMMUNITY [off|SECONDS|1d|1w|30d|90d|1y]` — CORD-08 disappearing messages. Without a
     * value, prints the folded timer (seconds, `0` = off). With one, publishes the metadata edition
     * (MANAGE_METADATA, laid over the folded metadata) and then one kind-1740 timer notice into every
     * channel this account holds a key for (§4).
     */
    suspend fun timer(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val raw = args.positionalOrNull(1)
        args.rejectUnknown()
        val secs =
            raw?.let {
                parseTimer(it) ?: return Output.error("bad_args", "timer must be off, a number of seconds, or Nd/Nw/Ny (e.g. 1d, 1w, 30d, 90d, 1y)").let { 2 }
            }
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val loaded = load(ctx, sc, dataDir)
            val cid = sc.communityId.hexToByteArray()
            val state = ConcordCommunityState.fold(loaded.editions, cid, sc.owner)
            val current = state.metadata?.messageExpirationSecs() ?: 0L
            if (secs == null) {
                Output.emit(mapOf("community" to sc.communityId, "message_expiration" to current, "enabled" to (current > 0)))
                return 0
            }
            writeGuard(loaded.keys)?.let { return it }
            if (!state.authority.hasPermission(ctx.signer.pubKey, ConcordPermissions.MANAGE_METADATA)) {
                return Output.error("forbidden", "setting the timer takes MANAGE_METADATA in '$handle' (CORD-08 §1)")
            }
            // The timer rides the metadata edition, so it is laid over the folded one: over nothing it
            // would write the community's name as "" (CORD-02 §6), for every reader.
            val standing = state.metadata ?: return Output.error("no_metadata", "no metadata folded for '$handle' yet: the timer is written over the community's metadata (CORD-02 §6)")
            val timer = secs.takeIf { it >= 1 }
            val relays = ConcordCommands.relaysFor(ctx, sc)
            val wrap = ConcordModeration.setMessageExpiration(ctx.signer, loaded.keys, cid, standing, timer, loaded.editions, TimeUtils.now(), owner = sc.owner)
            val ack = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }

            // CORD-08 §4: one notice per channel whose key we hold; the fold stays the authority.
            val entry = ConcordCommands.entryFor(loaded.community)
            val now = TimeUtils.now()
            var notices = 0
            for (channelIdHex in state.channels.keys) {
                val plane = ConcordActions.currentChannelPlane(entry, state, channelIdHex) ?: continue
                ctx.registerConcordStreamKeys(relays, listOf(plane.key.secretKey))
                val notice = ConcordActions.buildChannelTimerNotice(ctx.signer, plane.key, channelIdHex, plane.epoch, timer ?: 0L, now)
                // Best effort, like the reference client: a notice that no relay took is only counted out.
                if (ctx.publish(notice, relays).values.any { it.accepted }) notices++
            }
            Output.emit(mapOf("community" to sc.communityId, "message_expiration" to (timer ?: 0L), "previous" to current, "notices" to notices) + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    /** `off`/`0`, plain seconds, or a count of days/weeks/years (`1d`, `1w`, `30d`, `1y`); null if unparseable. */
    private fun parseTimer(raw: String): Long? {
        val v = raw.trim().lowercase()
        if (v == "off") return 0L
        v.toLongOrNull()?.let { return it.takeIf { it >= 0 } }
        val n = v.dropLast(1).toLongOrNull()?.takeIf { it >= 1 } ?: return null
        val day = ConcordDisappearing.MIN_OFFERED_SECS
        return when (v.last()) {
            'd' -> n * day
            'w' -> n * 7 * day
            'y' -> n * 365 * day
            else -> null
        }
    }

    /**
     * Kicks a member: `kick <community> <user>` (CORD-04 §6, the Cooperative Kick). Role Removal
     * first — an empty Grant when the target holds roles and we may strip them (MANAGE_ROLES +
     * outrank, and the control_root to publish it; best-effort) — then the Guestbook directive
     * (kind 3309) citing our Grant. Needs KICK and a strict outrank of the target.
     */
    suspend fun kick(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val userRef = args.positional(1, "user")
        // Interop negatives only: post the Kick even without KICK, so a test can check that the
        // OTHER client refuses it too (cli/tests/concord/armada-interop.sh).
        val unchecked = args.bool("unchecked")
        args.rejectUnknown()
        val store = ConcordStore(dataDir.concordFile)
        val sc = store.find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val member = ctx.requireUserHex(userRef)
            val loaded = ConcordPrivateChannelCommands.loadCurrentKeys(ctx, store, sc, dataDir)
            val (cp, editions) = loaded
            val cid = sc.communityId.hexToByteArray()
            val me = ctx.signer.pubKey
            val state = loaded.state()
            val authority = state.authority
            if (!unchecked && !authority.canActOn(me, member, ConcordPermissions.KICK)) {
                return Output.error("forbidden", "kicking $member takes KICK and a strict outrank in '$handle' (CORD-04 §6)")
            }
            val relays = ConcordCommands.relaysFor(ctx, sc)

            // Strip first, so the target's rank is gone before the departure lands; on Roles v2 the
            // member's Tenure goes ahead of the strip (CORD-04 §9).
            var chain = editions
            var sealed = false
            val strip = authority.rolesOf(member).isNotEmpty() && cp.canWrite && authority.canActOn(me, member, ConcordPermissions.MANAGE_ROLES)
            if (strip) {
                val stripOn = publishTenure(ctx, cp, sc, member, editions, relays)
                sealed = stripOn !== editions
                val stripWrap = ConcordModeration.grant(ctx.signer, cp, cid, member, emptyList(), stripOn, TimeUtils.now(), owner = sc.owner)
                if (ctx.publish(stripWrap, relays).values.any { it.accepted }) {
                    chain = stripOn + ConcordActions.controlEditions(listOf(stripWrap), cp)
                } else {
                    System.err.println("[concord] the role strip for $member was not accepted by any relay; kicking anyway")
                }
            }
            // Also with nothing stripped now: an earlier kick may have stripped them and failed to rotate.
            val access = ConcordPrivateChannelCommands.reconcileAccess(ctx, store, loaded.community, state, chain)

            val gb = ConcordActions.guestbookPlane(sc.root.hexToByteArray(), cid, sc.rootEpoch)
            ctx.registerConcordStreamKeys(relays, listOf(gb.secretKey))
            val citation = AuthorityResolver.resolve(chain, cid, sc.owner).citationFor(me)
            val wrap = ConcordActions.buildGuestbookKick(ctx.signer, gb, member, citation, TimeUtils.now())
            val ack = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            Output.emit(mapOf("member" to member, "kicked" to true, "roles_stripped" to (chain !== editions), "tenure" to sealed) + access + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    /**
     * Times a member out (CORD-04 §8): `timeout <community> <user> --for SECONDS`, or `--lift` to end a
     * running one early. A Guestbook Timeout (kind 3314) citing our Grant, dated strictly after the
     * member's newest one so it decides; capped at the 28 days a reader honors. Takes
     * MODERATE_MEMBERS and a strict outrank, as in the app (`AccountConcordActions.timeoutConcordMember`).
     */
    suspend fun timeout(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val userRef = args.positional(1, "user")
        val forSecs = args.flag("for")?.let { it.toLongOrNull()?.takeIf { s -> s >= 1 } ?: return Output.error("bad_args", "--for takes a number of seconds").let { 2 } }
        val lift = args.bool("lift")
        args.rejectUnknown()
        if ((forSecs == null) == !lift) return Output.error("bad_args", "give --for SECONDS or --lift").let { 2 }
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val member = ctx.requireUserHex(userRef)
            val (_, editions) = load(ctx, sc, dataDir)
            val cid = sc.communityId.hexToByteArray()
            val me = ctx.signer.pubKey
            val authority = AuthorityResolver.resolve(editions, cid, sc.owner)
            if (sc.owner.equals(member, ignoreCase = true) || !authority.canActOn(me, member, ConcordPermissions.MODERATE_MEMBERS)) {
                return Output.error("forbidden", "timing $member out takes MODERATE_MEMBERS and a strict outrank in '$handle' (CORD-04 §8)")
            }
            val relays = ConcordCommands.relaysFor(ctx, sc)
            val gb = ConcordActions.guestbookPlane(sc.root.hexToByteArray(), cid, sc.rootEpoch)
            val prior = ConcordCommands.moderationOf(ConcordCommands.guestbookOpenedOf(ctx, sc), authority).timeouts[member.lowercase()]
            val nowMs = TimeUtils.nowMillis()
            val atMs = ConcordTimeouts.nextMs(prior?.ms, nowMs)
            val until = if (lift) 0L else minOf(nowMs / 1000 + forSecs!!, nowMs / 1000 + ConcordTimeoutEvent.MAX_DURATION_SECS)
            ctx.registerConcordStreamKeys(relays, listOf(gb.secretKey))
            val wrap = ConcordActions.buildGuestbookTimeout(ctx.signer, gb, member, until, authority.citationFor(me), atMs / 1000, (atMs % 1000).toInt())
            val ack = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            Output.emit(mapOf("member" to member, "until" to until, "lifted" to lift) + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    /**
     * Sets a community nickname (CORD-04 §10): `nick <community> NICKNAME [--member USER]` ("" clears
     * it). One's own takes CHANGE_NICKNAME (any member of a legacy Roster) and is refused while a
     * Timeout runs, which silences it; someone else's takes MANAGE_NICKNAMES, a strict outrank and
     * our Grant cited. The app's rules (`AccountConcordActions.canSetConcordNickname`).
     */
    suspend fun nick(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val raw = args.positional(1, "nickname")
        val userRef = args.flag("member")
        args.rejectUnknown()
        val clean = ConcordNicknames.cleanNickname(raw) ?: return Output.error("bad_args", "a nickname is at most ${ConcordNicknameEvent.MAX_LENGTH} characters, with no control characters").let { 2 }
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.signer.pubKey
            val member = userRef?.let { ctx.requireUserHex(it) } ?: me
            val self = member.equals(me, ignoreCase = true)
            val (_, editions) = load(ctx, sc, dataDir)
            val cid = sc.communityId.hexToByteArray()
            val authority = AuthorityResolver.resolve(editions, cid, sc.owner)
            if (self) {
                val running = ConcordCommands.moderationOf(ConcordCommands.guestbookOpenedOf(ctx, sc), authority).timeouts[me.lowercase()]
                if (running?.isRunning(TimeUtils.now()) == true) {
                    return Output.error("timed_out", "this account is timed out in '$handle' until ${running.untilSecs}; its own nickname is silenced until then (CORD-04 §8, §10)")
                }
            }
            val allowed =
                when {
                    authority.isBanned(me) -> false
                    sc.owner.equals(me, ignoreCase = true) -> true
                    sc.owner.equals(member, ignoreCase = true) -> false
                    self -> authority.rankedRoster() == null || authority.hasPermission(me, ConcordPermissions.CHANGE_NICKNAME)
                    else -> authority.canActOn(me, member, ConcordPermissions.MANAGE_NICKNAMES)
                }
            if (!allowed) return Output.error("forbidden", "naming $member takes ${if (self) "CHANGE_NICKNAME" else "MANAGE_NICKNAMES and a strict outrank"} in '$handle' (CORD-04 §10)")
            val relays = ConcordCommands.relaysFor(ctx, sc)
            val gb = ConcordActions.guestbookPlane(sc.root.hexToByteArray(), cid, sc.rootEpoch)
            ctx.registerConcordStreamKeys(relays, listOf(gb.secretKey))
            val wrap = ConcordActions.buildGuestbookNickname(ctx.signer, gb, member, clean, if (self) null else authority.citationFor(me), TimeUtils.now())
            val ack = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            Output.emit(mapOf("member" to member, "nickname" to clean) + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    /** Unbans a member: `unban <community> <user>`. */
    suspend fun unban(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = banOrUnban(dataDir, rest, ban = false)

    private suspend fun banOrUnban(
        dataDir: DataDir,
        rest: Array<String>,
        ban: Boolean,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val userRef = args.positional(1, "user")
        args.rejectUnknown()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val member = ctx.requireUserHex(userRef)
            val store = ConcordStore(dataDir.concordFile)
            val loaded = ConcordPrivateChannelCommands.loadCurrentKeys(ctx, store, sc, dataDir)
            val (cp, loadedEditions) = loaded
            writeGuard(cp)?.let { return it }
            val cid = sc.communityId.hexToByteArray()
            val before = loaded.state()
            // CORD-04 §3: BAN, never against the owner or someone at or above this account. Every
            // reader drops a Banlist edition without it, so publishing one would only look done.
            if (!before.authority.canActOn(ctx.signer.pubKey, member, ConcordPermissions.BAN)) {
                return Output.error("forbidden", "${if (ban) "banning" else "unbanning"} $member takes BAN and a strict outrank in '$handle' (CORD-04 §3)")
            }
            val relays = ConcordCommands.relaysFor(ctx, sc)
            val extra = LinkedHashMap<String, Any?>()
            val editions =
                if (ban) {
                    // CORD-04 §9: the Tenure first, so what they decided outlives the ban.
                    publishTenure(ctx, cp, sc, member, loadedEditions, relays).also { extra["tenure"] = it !== loadedEditions }
                } else {
                    loadedEditions
                }
            if (!ban) {
                // CORD-04 §6, lifting a Ban: the departure the Ban made goes first, a Kick dated at
                // the Ban with `ms` "0", for a member whose standing Join predates it.
                val bannedAt = ConcordBanLift.bannedAt(editions, cid, sc.owner, member)
                val authority = AuthorityResolver.resolve(editions, cid, sc.owner)
                // The Banlist not applied: a banned member's Join is exactly what the lift reads.
                val standing = Guestbook.coalesce(ConcordCommands.guestbookEntriesOf(ctx, sc), TimeUtils.nowMillis(), canKick = { Guestbook.canKick(authority, it) })[member.lowercase()]
                val owed = bannedAt != null && ConcordBanLift.departureOwed(bannedAt, standing)
                if (owed) {
                    val gb = ConcordActions.guestbookPlane(sc.root.hexToByteArray(), cid, sc.rootEpoch)
                    ctx.registerConcordStreamKeys(relays, listOf(gb.secretKey))
                    val departure = ConcordActions.buildGuestbookKick(ctx.signer, gb, member, authority.citationFor(ctx.signer.pubKey), bannedAt, subMs = 0)
                    val departed = ctx.publish(departure, relays)
                    RawEventSupport.publishGuard(departed, departure.id)?.let { return it }
                }
                extra["departure_kick_at"] = if (owed) bannedAt else null
            }
            val wrap =
                if (ban) {
                    ConcordModeration.ban(ctx.signer, cp, cid, member, editions, TimeUtils.now(), owner = sc.owner)
                } else {
                    ConcordModeration.unban(ctx.signer, cp, cid, member, editions, TimeUtils.now(), owner = sc.owner)
                }
            val ack = ctx.publish(wrap, relays)
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            var chain = editions + ConcordActions.controlEditions(listOf(wrap), cp)
            if (ban) {
                // CORD-04 §6: a Ban is the Banlist edition with the Grant strip alongside. Best-effort:
                // the ban already silences them.
                val me = ctx.signer.pubKey
                val authority = AuthorityResolver.resolve(editions, cid, sc.owner)
                var stripped = false
                if (authority.rolesOf(member).isNotEmpty() && (authority.isOwner(me) || authority.canActOn(me, member, ConcordPermissions.MANAGE_ROLES))) {
                    val strip = ConcordModeration.grant(ctx.signer, cp, cid, member, emptyList(), editions, TimeUtils.now(), owner = sc.owner)
                    stripped = ctx.publish(strip, relays).values.any { it.accepted }
                    if (stripped) chain = chain + ConcordActions.controlEditions(listOf(strip), cp)
                    if (!stripped) System.err.println("[concord] the role strip for $member was not accepted by any relay; the ban stands")
                }
                extra["roles_stripped"] = stripped
            }
            // CORD-04 §6: the Private Channels the target could read are cut by their own rekeys. In
            // a Private community the Refounding rotates them again, but it is a command of its own
            // here, and until it runs the banned member would read everything said in them. An un-ban
            // opens again those the roles they still hold give them, so it hands the keys back.
            val access = ConcordPrivateChannelCommands.reconcileAccess(ctx, store, loaded.community, before, chain, banned = member.takeIf { ban })
            // CORD-06 §3 / CORD-05 §5: a Public ban is the Banlist alone; a ban from a Private
            // community owes a Refounding (`concord refound COMMUNITY --remove USER`). Judged with
            // the target's own invite registry left out, since the ban stops honoring it.
            val mode =
                if (ban) {
                    val state = ConcordCommunityState.fold(editions, cid, sc.owner)
                    val refound = state.banRequiresRefounding(listOf(member))
                    if (refound) System.err.println("[concord] the community is Private: run `amy concord refound ${sc.communityId} --remove $member` to sever the banned member's keys (CORD-06 §3)")
                    mapOf("public" to !refound, "refound_required" to refound)
                } else {
                    emptyMap()
                }
            Output.emit(mapOf("member" to member, "banned" to ban) + mode + extra + access + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    /**
     * Publishes [member]'s Tenure (CORD-04 §9) ahead of a reduction of their authority, and returns
     * [editions] with it folded in for the reduction to chain on, or [editions] itself when none is
     * owed (a legacy Community, nothing they authored, a sealer who can't seal there) or no relay
     * took it.
     */
    internal suspend fun publishTenure(
        ctx: Context,
        cp: ControlPlaneKeys,
        sc: StoredCommunity,
        member: HexKey,
        editions: List<ControlEdition>,
        relays: Set<NormalizedRelayUrl>,
    ): List<ControlEdition> {
        if (!cp.canWrite) return editions
        val wrap = ConcordModeration.tenure(ctx.signer, cp, sc.communityId.hexToByteArray(), member, editions, TimeUtils.now(), owner = sc.owner) ?: return editions
        if (ctx.publish(wrap, relays).values.none { it.accepted }) {
            System.err.println("[concord] the Tenure of $member was not accepted by any relay")
            return editions
        }
        return editions + ConcordActions.controlEditions(listOf(wrap), cp)
    }

    /**
     * The drained Control Plane: the community as stored *after* any adoption, its keys, and the
     * editions to chain onto. [community] matters because adopting a delivered `control_root`
     * rewrites the stored record — a caller that kept the pre-load copy would then fail to pass the
     * secret on in its own Grant (CORD-04 §3).
     */
    internal class LoadedControl(
        val community: StoredCommunity,
        val keys: ControlPlaneKeys,
        val editions: List<ControlEdition>,
    ) {
        operator fun component1() = keys

        operator fun component2() = editions

        /** What [editions] fold to, a held Private Channel's sealed metadata opened (CORD-03 §2). */
        fun state(): ConcordCommunityState = fold(community, editions)
    }

    /** [editions] folded as the app folds them: with the held Private Channel keys, which open a sealed Channel. */
    internal fun fold(
        sc: StoredCommunity,
        editions: List<ControlEdition>,
    ): ConcordCommunityState = ConcordCommunityState.fold(editions, sc.communityId.hexToByteArray(), sc.owner, emptyMap(), ConcordActions.channelConversationKeys(ConcordCommands.entryFor(sc)))

    /**
     * `concord refound COMMUNITY --remove USER[,USER…]` — a CORD-06 Refounding: the hard removal.
     *
     * A ban only strips standing; the removed member keeps every key they ever held, so the room is
     * only truly closed to them by rotating the `community_root` (and, since CORD-02 §2, a fresh
     * `control_root` beside it, so a demoted staffer's retained secret dies with the epoch). The
     * compacted Control Plane is re-sealed at the new epoch and each retained member gets a rekey
     * blob; nobody else can follow.
     *
     * Authority mirrors Amethyst exactly: `hasPermission`, never `effectivePermissions`, so a banned
     * BAN-holder cannot launch one; the owner is never a valid target; and removal takes the same
     * rank rule as a ban (CORD-04 §3) — an admin cannot Refound a peer admin out.
     *
     * **The recipient set is a floor, not a census.** It is the roster ∪ Guestbook ∪ the authors of
     * every channel message we can decrypt ∪ ourselves, minus the removed and already-banned — the
     * same union Amethyst builds, because a member who only ever posted holds no role and leaves no
     * Guestbook motion, and omitting them silently expels them. A member with no trace at all still
     * cannot be re-keyed; `concord recover` is how they get back.
     */
    suspend fun refound(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val removeArg = args.flag("remove")
        // CORD-06 §3 "converting a Public Community to Private": a Refounding that removes nobody,
        // owed when the last live invite link is retired (CORD-05 §2/§5).
        val privatize = args.bool("privatize")
        if (removeArg == null && !privatize) return Output.error("bad_args", "refound <community> --remove USER[,USER…] | --privatize").let { 2 }
        args.rejectUnknown()
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val removed =
                removeArg
                    ?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.map { ctx.requireUserHex(it).lowercase() }
                    ?.toSet()
                    .orEmpty()
            if (removed.isEmpty() && !privatize) return Output.error("bad_args", "--remove needs at least one user")

            // Death wins every race (CORD-02 §9): no epoch advance past a tombstone is honored.
            if (ConcordCommands.isDissolved(ctx, sc)) {
                return Output.error("dissolved", "community '$handle' has been dissolved; a Refounding cannot cross the tombstone (CORD-02 §9)")
            }

            val loaded = ConcordPrivateChannelCommands.loadCurrentKeys(ctx, ConcordStore(dataDir.concordFile), sc, dataDir)
            val (cp, editions) = loaded
            val state = loaded.state()
            val authority = state.authority
            val me = ctx.signer.pubKey

            if (!ConcordReceive.isAuthorizedRotator(authority, me)) {
                return Output.error("forbidden", "this account cannot refound: a Refounding takes BAN (or ownership), and a banned holder is refused (CORD-06)")
            }
            if (removed.any { authority.isOwner(it) }) {
                return Output.error("forbidden", "the owner is never a valid removal target (CORD-04 §3)")
            }
            // An admin cannot Refound a peer admin out any more than they could ban one.
            if (!authority.isOwner(me) && removed.any { !authority.canActOn(me, it, ConcordPermissions.BAN) }) {
                return Output.error("forbidden", "you do not outrank every member you are removing (CORD-04 §3, equal cannot act on equal)")
            }
            // A Refounding writes the current plane (the pre-rotation bans) and the new one, so on a
            // split epoch it takes the current control_root (CORD-02 §2).
            writeGuard(cp)?.let { return it }

            // The rotation cites the Grant it acts under (CORD-06 §3 "Authority"), or no receiver
            // honors it; the owner cites nothing.
            val citation = ConcordReceive.rotationCitation(ConcordCommands.entryFor(loaded.community), editions, me)
            if (citation == null && !authority.isOwner(me)) {
                return Output.error("forbidden", "no Grant of yours in this community's fold to cite; receivers would drop the rotation (CORD-06 §3)")
            }

            val relays = ConcordCommands.relaysFor(ctx, sc)

            // 0. Acquire the WHOLE plane before the first publish (CORD-06 §3: a Refounder that cannot
            //    fold every Control event must abort). Paged to completion, not a single capped REQ.
            val swept = ctx.drainAllPages(relays.associateWith { listOf(ConcordActions.planeFilter(cp.address)) }).map { it.second }
            if (swept.isEmpty()) {
                return Output.error("control_plane_unreadable", "could not page this community's Control Plane; refusing to compact a partial plane (CORD-06 §3)")
            }

            // 1. Ban the removed on the CURRENT plane, so the compacted snapshot — and therefore the
            //    new epoch — carries the ban. Each edition chains onto the updated banlist head.
            var chain = editions
            val banWraps = mutableListOf<Event>()
            for (target in removed) {
                val banWrap = ConcordModeration.ban(ctx.signer, cp, sc.communityId.hexToByteArray(), target, chain, TimeUtils.now(), owner = sc.owner)
                val ack = ctx.publish(banWrap, relays)
                if (ack.values.none { it.accepted }) {
                    return Output.error("ban_not_published", "the pre-rotation ban for $target was not accepted by any relay; refusing to refound with a banlist that would not survive")
                }
                banWraps += banWrap
                chain = chain + (ConcordActions.controlEditions(listOf(banWrap), cp))
            }

            // 2. Everyone we are keeping. See the note above on why this reaches past the roster.
            val candidates =
                (rosterOf(authority) + guestbookMembersOf(ctx, sc) + channelAuthorsOf(ctx, sc, state) + me)
                    .mapTo(HashSet()) { it.lowercase() }
                    .apply {
                        removeAll(removed)
                        removeAll(authority.bannedMembers().map { it.lowercase() }.toSet())
                    }
            val recipients = boundRecipients(candidates, authority)

            // 3. Build: new root + fresh control_root, compacted plane, per-recipient blobs (staff
            //    get the 136-byte form carrying the secret, everyone else the 104-byte pubkey one).
            //    The keys are RESERVED and persisted before anything is published, so a retried
            //    `refound` re-delivers the same root instead of minting a sibling (CORD-06 §3).
            val priorRoot = sc.root.hexToByteArray()
            val keys =
                ConcordRefounding.reserveKeys(
                    loaded.community.pendingRefounding?.let { PendingRefounding(sc.communityId, it.rootEpoch, it.prevCommit, it.newRoot.hexToByteArray(), it.newControlRoot.hexToByteArray()) },
                    sc.communityId,
                    sc.rootEpoch,
                    priorRoot,
                )
            val reserved = loaded.community.copy(pendingRefounding = StoredPendingRefounding(keys.rootEpoch, keys.prevCommit, keys.newRoot.toHexKey(), keys.newControlRoot.toHexKey()))
            ConcordStore(dataDir.concordFile).upsert(reserved)
            // Compact from what we KNOW the plane holds: the paged sweep plus the bans we just
            // published. Re-draining alone would race the relay's indexing, and a relay that has not
            // yet echoed the ban back (or that ACKed and stored nothing) would produce a new epoch
            // whose roster never banned the member we are removing.
            val controlWraps = (swept + banWraps).distinctBy { it.id }
            val build =
                try {
                    ConcordActions.buildRefounding(
                        rotatorSigner = ctx.signer,
                        communityId = sc.communityId,
                        priorRoot = priorRoot,
                        newRoot = keys.newRoot,
                        newControlRoot = keys.newControlRoot,
                        rootEpoch = sc.rootEpoch,
                        priorControlWraps = controlWraps,
                        priorControlKeys = cp,
                        recipientsXOnly = recipients,
                        staffXOnly = authority.staffMembers(recipients),
                        createdAt = TimeUtils.now(),
                        ownerPubKey = sc.owner,
                        authority = citation,
                        // Every head our own fold honors (bans included) must survive the compaction.
                        mustCarry = ConcordRefounding.headVersions(chain, sc.communityId.hexToByteArray(), sc.owner),
                    )
                } catch (e: IncompleteControlPlaneException) {
                    return Output.error("control_plane_incomplete", "${e.missing.size} Control Plane head(s) could not be carried into the new epoch; aborted before publishing the rotation (CORD-06 §3)")
                }

            // 4. The root roll FIRST, every chunk confirmed; the compacted plane only after it
            //    (CORD-06 §3). A chunk no relay took aborts with nothing adopted — the reserved keys
            //    make re-running this command re-deliver the same root.
            for (wrap in build.rekeyWraps) {
                if (ctx.publish(wrap, relays).values.none { it.accepted }) {
                    return Output.error("rekey_not_published", "a rekey chunk was not accepted by any relay; re-run to resume with the same keys")
                }
            }
            val compactionFailures = build.controlWraps.count { wrap -> ctx.publish(wrap, relays).values.none { it.accepted } }

            // 4b. Rotate every held Private Channel (CORD-06 §3), each to its OWN entitled set among
            //     the kept members, sealed under the PRIOR root so a base-fork loser can still open
            //     it. One that no relay takes keeps its key and is reported: resumable, not atomic.
            val afterBans = fold(loaded.community, chain)
            val kept = recipients.mapTo(HashSet()) { it.lowercase() }
            var withChannels = ConcordCommands.entryFor(loaded.community)
            val channelsRotated = mutableListOf<String>()
            val channelsNotRotated = mutableListOf<String>()
            for (held in withChannels.privateChannels) {
                val id = held.channelId.lowercase()
                if (id !in afterBans.privateChannelIds || ConcordChannelKeyring.heldKey(withChannels, id) == null) continue
                val keep = ConcordPrivateChannels.keepSet(afterBans, id, me).filterTo(HashSet()) { it in kept || it == me.lowercase() }
                val newKey = ConcordChannelRekey.mintKey()
                val wraps = ConcordPrivateChannels.buildRotation(ctx.signer, priorRoot, held, newKey, keep, TimeUtils.now(), citation)
                if (wraps.all { wrap -> ctx.publish(wrap, relays).values.any { it.accepted } }) {
                    withChannels = ConcordChannelKeyring.withRotatedKey(withChannels, id, newKey.toHexKey(), held.epoch + 1) ?: withChannels
                    channelsRotated += id
                } else {
                    channelsNotRotated += id
                }
            }

            // 5. Adopt the new epoch ourselves — the same pure rewrite Amethyst uses, banking the
            //    epoch we are leaving for the anti-rollback floor — and drop the reservation.
            val adopted =
                ConcordReceive.withAdoptedRoot(
                    withChannels,
                    keys.newRoot,
                    build.newEpoch,
                    build.newControlKeys.address.hexToByteArray(),
                    keys.newControlRoot,
                )
            val stored = ConcordCommands.storedFrom(loaded.community, adopted).copy(pendingRefounding = null)
            ConcordStore(dataDir.concordFile).upsert(stored)

            // 5b. CORD-03 §2: while @everyone reads a Public Channel's history, publish its plane under
            //     every root we hold from before this Refounding in its `history`, so a member who
            //     joins at the new epoch reads what was said before it. An empty plane is skipped.
            val newEditions = ConcordActions.controlEditions(build.controlWraps, build.newControlKeys)
            val newState = ConcordCommunityState.fold(newEditions, sc.communityId.hexToByteArray(), sc.owner)
            val historyWraps =
                ConcordPrivateChannels.pastRootHistoryEditions(ctx.signer, build.newControlKeys, adopted, newState, newEditions, TimeUtils.now()) { plane ->
                    ctx.registerConcordStreamKeys(relays, listOf(plane.key.secretKey))
                    ctx.drain(relays.associateWith { listOf(ConcordActions.planeFilter(plane.key.publicKeyHex)) }, pendingOnAuthRequired = true).isNotEmpty()
                }
            val historyPublished = historyWraps.count { wrap -> ctx.publish(wrap, relays).values.any { it.accepted } }

            // 5c. CORD-06: the old Guestbook's present members, minus the removed and the banned, as a
            //     snapshot (kind 3312) on the new epoch's Guestbook, so a member who never posts again
            //     still shows as present to everyone at the new epoch.
            val present =
                ConcordActions
                    .joinedMembers(Guestbook.coalesce(ConcordCommands.guestbookEntriesOf(ctx, sc), TimeUtils.nowMillis(), authority))
                    .map { it.lowercase() }
                    .filterNot { it in removed || authority.isBanned(it) }
            val newGuestbook = ConcordActions.guestbookPlane(keys.newRoot, sc.communityId.hexToByteArray(), build.newEpoch)
            ctx.registerConcordStreamKeys(relays, listOf(newGuestbook.secretKey))
            val snapshotWraps = ConcordActions.buildGuestbookSnapshot(ctx.signer, newGuestbook, present, TimeUtils.now())
            val snapshotPublished = snapshotWraps.count { wrap -> ctx.publish(wrap, relays).values.any { it.accepted } }

            // 6. Refresh every link we minted, at its OWN coordinate, so it now resolves to the new
            //    epoch. This is the liveness half of stranded recovery (A2): a member this Refounding
            //    left out has no rekey blob and no message to miss, so re-resolving their link is the
            //    only way back — and it only works if the bundle moves with the community instead of
            //    being orphaned at a dead epoch. Minting a fresh link would not help them; the link
            //    they hold is the one that must move.
            //
            //    Safe for every link because recovery is ban-gated at the epoch being left, and step 1
            //    banned everyone being removed — so a removed member's own `recover` is refused even
            //    though their link now resolves.
            val now = TimeUtils.now()
            var refreshed = 0
            val list = ConcordCommands.readInviteList(ctx)
            val tombstoned = list?.tombstones?.mapTo(HashSet()) { it.token } ?: emptySet<String>()
            for (link in list?.entries.orEmpty()) {
                if (link.communityId != stored.communityId) continue
                // An elapsed or retired link can no longer be joined, so re-posting it would only
                // resurrect a dead URL at a live epoch (CORD-05).
                if (link.isExpired(now) || link.token in tombstoned) continue
                val _ =
                    runCatching {
                        val token = link.token.hexToByteArray()
                        // Refresh from the link's CURRENT bundle so its own fields — expiry, channel
                        // grants, icon, label — survive the rotation, and so a coordinate whose newest
                        // event is a revocation tombstone is left revoked instead of being re-opened.
                        val wraps = ctx.drain(relays.associateWith { listOf(ConcordActions.bundleFilter(link.signerPubKeyHex())) }).map { it.second }
                        val live = ConcordActions.classifyInvite(wraps, link.signerPubKeyHex(), token) as? InviteBundleStatus.Live ?: return@runCatching
                        val moved =
                            live.invite.copy(
                                communityRoot = stored.root,
                                rootEpoch = stored.rootEpoch,
                                controlPk = stored.controlPk.ifBlank { null },
                                relays = stored.relays,
                            )
                        ctx.publish(ConcordActions.remintBundleAt(link.signerSk.hexToByteArray(), token, moved, now), relays)
                        refreshed++
                    }
            }

            Output.emit(
                mapOf(
                    "community_id" to sc.communityId,
                    "removed" to removed.toList(),
                    "from_epoch" to sc.rootEpoch,
                    "root_epoch" to build.newEpoch,
                    "recipients" to recipients.size,
                    "control_wraps" to build.controlWraps.size,
                    "rekey_wraps" to build.rekeyWraps.size,
                    "compaction_failures" to compactionFailures,
                    "invites_refreshed" to refreshed,
                    "channels_rotated" to channelsRotated,
                    "channels_not_rotated" to channelsNotRotated,
                    "history_published" to historyPublished,
                    "snapshot_members" to present.size,
                    "snapshot_chunks" to snapshotPublished,
                ),
            )
            return 0
        }
    }

    /**
     * How many recipients one Refounding will re-key, mirroring Amethyst's own cap.
     *
     * Two thirds of the recipient union — Guestbook joins and observed channel authors — are
     * attacker-writable: any key can announce a join or post once. Without a bound, padding those
     * sets inflates the cost of the only hard removal Concord has until rotating becomes
     * impractical, so the attack raises the price of its own remedy (B4 in the soft-ban audit).
     */
    private const val MAX_REFOUNDING_RECIPIENTS = 5_000

    /**
     * Caps [candidates], keeping the members whose standing is owner-rooted and therefore cannot be
     * padded from outside. Anything dropped is reported rather than silently truncated — a dropped
     * member is stranded on the dead epoch and their only way back is `concord recover`.
     */
    private fun boundRecipients(
        candidates: Set<String>,
        authority: com.vitorpamplona.quartz.concord.cord04Roles.AuthorityResolver,
    ): List<String> {
        if (candidates.size <= MAX_REFOUNDING_RECIPIENTS) return candidates.toList()
        val vouched = (authority.roleHolders() + authority.staffMembers()).mapTo(HashSet()) { it.lowercase() }
        val kept = LinkedHashSet<String>()
        candidates.filterTo(kept) { it in vouched }
        for (candidate in candidates) {
            if (kept.size >= MAX_REFOUNDING_RECIPIENTS) break
            kept.add(candidate)
        }
        val dropped = candidates.size - kept.size
        if (dropped > 0) {
            System.err.println("[concord] refounding recipient set trimmed to ${kept.size} of ${candidates.size}: $dropped member(s) will be stranded on the prior epoch")
        }
        return kept.toList()
    }

    /** Owner + everyone holding a role — owner-rooted, so it cannot be padded from outside. */
    private fun rosterOf(authority: com.vitorpamplona.quartz.concord.cord04Roles.AuthorityResolver): Set<String> = (authority.roleHolders() + authority.staffMembers()).mapTo(HashSet()) { it.lowercase() }

    /** Live Guestbook membership at this epoch (joins minus later leaves, CORD-02 §5). */
    private suspend fun guestbookMembersOf(
        ctx: Context,
        sc: StoredCommunity,
    ): Set<String> = ConcordActions.projectGuestbook(ConcordCommands.guestbookEntriesOf(ctx, sc)).mapTo(HashSet()) { it.lowercase() }

    /**
     * Authors of every channel message we can decrypt. Most members never send a Guestbook motion,
     * so without this a Refounding silently expels everyone who had only ever posted.
     */
    private suspend fun channelAuthorsOf(
        ctx: Context,
        sc: StoredCommunity,
        state: ConcordCommunityState,
    ): Set<String> {
        val out = HashSet<String>()
        val relays = ConcordCommands.relaysFor(ctx, sc)
        val entry = ConcordCommands.entryFor(sc)
        for (channelIdHex in state.channels.keys) {
            // A Private Channel we hold no key for has no plane we may read (CORD-03 §1).
            val plane = ConcordActions.currentChannelPlane(entry, state, channelIdHex) ?: continue
            val _ =
                runCatching {
                    val key = plane.key
                    ctx.registerConcordStreamKeys(relays, listOf(key.secretKey))
                    val wraps = ctx.drain(relays.associateWith { listOf(ConcordActions.planeFilter(key.publicKeyHex)) }, pendingOnAuthRequired = true).map { it.second }
                    ConcordActions.channelMessages(wraps, key, channelIdHex, plane.epoch).mapTo(out) { it.author.lowercase() }
                }
        }
        return out
    }

    /** Drain the control plane and return its keys + current editions to chain onto. */
    internal suspend fun load(
        ctx: Context,
        sc: StoredCommunity,
        dataDir: DataDir? = null,
    ): LoadedControl {
        val cp = ConcordCommands.controlPlaneKeysFor(sc)
        val relays = ConcordCommands.relaysFor(ctx, sc)
        // Concord relays serve the plane's kind-1059 only to a connection AUTHed as the stream
        // key — register it so the drain isn't refused (else the fold is empty). On a split epoch
        // that secret is staff-only (CORD-02 §2), and a member simply has nothing to register.
        ctx.registerConcordStreamKeys(relays, listOfNotNull(cp.signer?.secretKey))
        val wraps = ctx.drain(relays.associateWith { listOf(ConcordActions.planeFilter(cp.address)) }, pendingOnAuthRequired = true).map { it.second }
        val editions = ConcordActions.controlEditions(wraps, cp)

        // A promotion to staff delivers the Control Plane write key inside the Grant itself
        // (CORD-04 §3), so the fold that seats the role is also when the key arrives. Amethyst
        // drains this on its revision tick; amy has no tick, so the fold a command already does is
        // the moment to adopt — otherwise a CLI-promoted staffer holds a rank it can never write
        // under. Same shared, fail-closed check both clients use.
        if (dataDir != null && !cp.canWrite) {
            val adopted = ConcordCommands.adoptDeliveredControlRoot(ctx, dataDir, sc, editions)
            if (adopted != null) return LoadedControl(adopted.first, adopted.second, ConcordActions.controlEditions(wraps, adopted.second))
        }
        return LoadedControl(sc, cp, editions)
    }

    /**
     * Refuses a moderation command that this account cannot publish: on a split epoch
     * only `control_root` holders can mint a wrap the plane accepts (CORD-02 §2), so a
     * member would otherwise sign an edition every relay and reader drops. Possession is
     * a spam gate, never authority — holding the key still does not make the action
     * honored, which the Roster decides at fold (CORD-04 §5).
     */
    internal fun writeGuard(cp: ControlPlaneKeys): Int? {
        if (cp.canWrite) return null
        Output.error("forbidden", "this account holds no control_root for the community, so it cannot publish Control Plane editions (CORD-02 §2) — ask a staff member to grant you a Control-writing role")
        return 1
    }

    /** [names] as permission bits; one this client doesn't know is `bad_args`, never a Role quietly without it. */
    private fun permBitsOf(names: List<String>): List<Int> =
        names.map { it.trim() }.filter { it.isNotEmpty() }.map { name ->
            requireNotNull(permByName(name)) { "unknown permission '$name' (use ${PERMISSIONS.keys.joinToString(", ")}, or none)" }
        }

    /** The names of the permissions [bits] carries, in the order an editor lists them. */
    internal fun permNames(bits: ConcordPermissions): List<String> = PERMISSIONS.filterValues { bits.has(it) }.keys.toList()

    private fun permByName(name: String): Int? = PERMISSIONS[name.uppercase()]

    private val PERMISSIONS: Map<String, Int> =
        linkedMapOf(
            "MANAGE_ROLES" to ConcordPermissions.MANAGE_ROLES,
            "MANAGE_CHANNELS" to ConcordPermissions.MANAGE_CHANNELS,
            "MANAGE_METADATA" to ConcordPermissions.MANAGE_METADATA,
            "KICK" to ConcordPermissions.KICK,
            "BAN" to ConcordPermissions.BAN,
            "MANAGE_MESSAGES" to ConcordPermissions.MANAGE_MESSAGES,
            "CREATE_INVITE" to ConcordPermissions.CREATE_INVITE,
            "VIEW_AUDIT_LOG" to ConcordPermissions.VIEW_AUDIT_LOG,
            "MENTION_EVERYONE" to ConcordPermissions.MENTION_EVERYONE,
            "PIN_MESSAGES" to ConcordPermissions.PIN_MESSAGES,
        )
}
