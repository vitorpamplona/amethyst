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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEntry
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord02Community.PrivateChannelKey
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelKeyring
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordHistoryPlane
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityCitation
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityResolver
import com.vitorpamplona.quartz.concord.cord04Roles.ChannelEntity
import com.vitorpamplona.quartz.concord.cord04Roles.ChannelOverwrite
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordJson
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordLimits
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEdition
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEntityKind
import com.vitorpamplona.quartz.concord.cord04Roles.RoleEntity
import com.vitorpamplona.quartz.concord.cord04Roles.RoleScope
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteVend
import com.vitorpamplona.quartz.concord.cord06Rekey.ChannelRekeyOutcome
import com.vitorpamplona.quartz.concord.cord06Rekey.ChannelRotation
import com.vitorpamplona.quartz.concord.cord06Rekey.ConcordChannelRekey
import com.vitorpamplona.quartz.concord.cord06Rekey.ConcordRefounding
import com.vitorpamplona.quartz.concord.cord06Rekey.ConcordRotationAuthority
import com.vitorpamplona.quartz.concord.crypto.ConcordKeyDerivation
import com.vitorpamplona.quartz.concord.crypto.ControlPlaneKeys
import com.vitorpamplona.quartz.concord.crypto.GroupKey
import com.vitorpamplona.quartz.concord.envelope.StreamWrapOpener
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * A Private Channel just minted or privatised (CORD-03 §2): its [channelIdHex], the independent
 * [key] to store in the Community List **before** [wraps] publish (a lost List write would orphan
 * the only copy), the access Role minted beside it ([roleIdHex]), and the Control editions to
 * publish in order — the Role first (an orphan Role is inert), then the channel edition.
 */
class PrivateChannelBuild(
    val channelIdHex: HexKey,
    val key: PrivateChannelKey,
    val roleIdHex: HexKey,
    val wraps: List<Event>,
)

/**
 * What one change to a community's access owes a Private Channel: the members to hand its key to
 * ([gained]), and whether to rotate it, cutting [lost] ([ConcordPrivateChannels.accessPlan]).
 */
class ChannelAccessStep(
    val channelIdHex: HexKey,
    val gained: Set<HexKey>,
    val lost: Set<HexKey>,
    val rotate: Boolean,
)

/**
 * A channel key reserved for a rotation that has not been adopted yet, with everyone it was
 * addressed to ([keep], null when that was not recorded). A retry must re-deliver the same key, never
 * a sibling that splits the members at one epoch (CORD-06 §3).
 */
class ReservedChannelKey(
    val key: ByteArray,
    val keep: Set<HexKey>?,
) {
    /**
     * Whether the key may already be in the hands of someone [keep] no longer names: a chunk can land
     * with its OK lost. Such a key still has to be delivered (members may have adopted it), but it cuts
     * nobody, so another rotation must follow it.
     */
    fun mayHaveReachedOthers(keep: Set<HexKey>): Boolean = this.keep == null || this.keep.any { it !in keep }
}

/**
 * Private Channels end to end (CORD-03 §1-2, CORD-04 §2, CORD-05 §6, CORD-06 §1-3) as pure
 * builders and decisions, shared by the app and `amy`. The network and the Community List write
 * stay with the caller.
 *
 * Who may read a Private Channel is its Roles: a Role scoped `{kind:"channel", channel_id}` IS its
 * access list ([ConcordInviteVend.isEntitled]). Read access is enforced by key possession alone, so
 * this decides who a key is delivered TO (a Direct Invite on grant) and who a rotation keeps (a
 * channel rekey on revoke). Pinned to Armada's `channelAccess.ts`, `useCommunityActions`
 * (`createChannel`, `privatiseChannel`, `publiciseChannel`) and `useRekey` (`useChannelRekey`,
 * `useChannelRekeyWatch`).
 */
object ConcordPrivateChannels {
    /**
     * The position a new access Role takes (Armada `accessRolePosition`): the bottom of the roster,
     * never above what [actor] may mint (the owner mints from 1, anyone else strictly below their
     * own rank), so a grantee is never promoted by being let into a channel. Null when [actor] holds
     * no rank to mint from.
     */
    fun accessRolePosition(
        authority: AuthorityResolver?,
        actor: HexKey,
        owner: HexKey,
    ): Long? {
        val ceiling =
            if (actor.equals(owner, ignoreCase = true)) {
                1L
            } else {
                (authority?.rank(actor) ?: return null) + 1
            }
        val lowest =
            authority
                ?.roles()
                ?.values
                ?.filterNot { it.deleted }
                ?.maxOfOrNull { it.position } ?: 0L
        return maxOf(ceiling, lowest + 1)
    }

    /** [name] cut to the protocol's 64-byte cap on a character boundary (Armada slices the same way). */
    private fun fitName(name: String): String {
        var out = name
        while (!ConcordLimits.nameFits(out)) out = out.dropLast(1)
        return out
    }

    /** The bit-less access Role scoped to [channelIdHex] (CORD-04 §2): read access is the key, never a bit. */
    fun accessRole(
        name: String,
        channelIdHex: HexKey,
        position: Long,
    ): RoleEntity =
        RoleEntity(
            name = fitName(name),
            position = position,
            permissions = "0",
            scope = RoleScope(kind = "channel", channelId = channelIdHex.lowercase()),
        )

    /**
     * A new channel (CORD-03 §2): a random `channel_id`, and for a Private one an independent key
     * at channel epoch 0 plus its access Role (Armada `createChannel`: a born-private channel is
     * epoch 0; the first *privatisation* of a public channel is epoch 1). Returns null when the
     * name is invalid or the actor has no rank to mint the Role from.
     */
    suspend fun create(
        actor: NostrSigner,
        cp: ControlPlaneKeys,
        communityId: ByteArray,
        name: String,
        accessRoleName: String?,
        current: List<ControlEdition>,
        authority: AuthorityResolver?,
        owner: HexKey,
        createdAt: Long,
    ): PrivateChannelBuild? {
        val channel = ChannelEntity(name = name.trim(), private = true)
        if (!channel.hasValidName()) return null
        val position = accessRolePosition(authority, actor.pubKey, owner) ?: return null
        val channelId = RandomInstance.bytes(32)
        val channelIdHex = channelId.toHexKey()
        val roleId = RandomInstance.bytes(32)
        val role = accessRole(accessRoleName?.trim()?.ifBlank { null } ?: channel.name, channelIdHex, position)
        val roleWrap = ConcordModeration.defineRole(actor, cp, communityId, roleId, role, current, createdAt, owner = owner)
        val channelWrap = ConcordModeration.defineChannel(actor, cp, communityId, channelId, channel, current, createdAt, owner = owner)
        return PrivateChannelBuild(
            channelIdHex = channelIdHex,
            key = PrivateChannelKey(channelIdHex, ConcordChannelRekey.mintKey().toHexKey(), 0, channel.name),
            roleIdHex = roleId.toHexKey(),
            wraps = listOf(roleWrap, channelWrap),
        )
    }

    /**
     * Converts the Public channel [channelIdHex] to Private (CORD-03 §2): a fresh independent key at
     * the NEXT channel epoch ([ConcordChannelKeyring.nextChannelEpoch], floored at [observedFloor],
     * the highest channel rotation seen on the wire), a new access Role, and the channel edition
     * flipping `private` on — every other field of [standing] carried through. Protects the future
     * only: the public era stays readable to every member. Null when the actor can't mint the Role.
     */
    suspend fun privatize(
        actor: NostrSigner,
        cp: ControlPlaneKeys,
        entry: ConcordCommunityListEntry,
        channelIdHex: HexKey,
        standing: ChannelEntity,
        accessRoleName: String?,
        current: List<ControlEdition>,
        authority: AuthorityResolver?,
        createdAt: Long,
        observedFloor: Long = 0,
    ): PrivateChannelBuild? {
        if (standing.private || standing.deleted) return null
        val position = accessRolePosition(authority, actor.pubKey, entry.owner) ?: return null
        val communityId = entry.id.hexToByteArray()
        val roleId = RandomInstance.bytes(32)
        val role = accessRole(accessRoleName?.trim()?.ifBlank { null } ?: standing.name, channelIdHex, position)
        val roleWrap = ConcordModeration.defineRole(actor, cp, communityId, roleId, role, current, createdAt, owner = entry.owner)
        val channelWrap = ConcordModeration.defineChannel(actor, cp, communityId, channelIdHex.hexToByteArray(), standing.copy(private = true), current, createdAt, owner = entry.owner)
        val epoch = ConcordChannelKeyring.nextChannelEpoch(entry, channelIdHex, observedFloor)
        return PrivateChannelBuild(
            channelIdHex = channelIdHex.lowercase(),
            key = PrivateChannelKey(channelIdHex.lowercase(), ConcordChannelRekey.mintKey().toHexKey(), epoch, standing.name),
            roleIdHex = roleId.toHexKey(),
            wraps = listOf(roleWrap, channelWrap),
        )
    }

    /**
     * Converts the Private channel [channelIdHex] back to Public (CORD-03 §2): the flag only. The
     * channel derives from the `community_root` from here on; the held key stays in the List so its
     * holders keep reading the private era. [history] publishes the private era's planes in the
     * edition's `history` (CORD-03 §2, [ConcordActions.privateEraHistory]): pass them while
     * `@everyone` reads the Channel's history ([ConcordCommunityState.everyoneReadsHistory]), so a
     * member who joins later reads it too. Null when it is not private.
     */
    suspend fun publicize(
        actor: NostrSigner,
        cp: ControlPlaneKeys,
        communityId: ByteArray,
        channelIdHex: HexKey,
        standing: ChannelEntity,
        current: List<ControlEdition>,
        owner: HexKey,
        createdAt: Long,
        history: List<ConcordHistoryPlane> = emptyList(),
    ): Event? {
        if (!standing.private || standing.deleted) return null
        return ConcordModeration.defineChannel(actor, cp, communityId, channelIdHex.hexToByteArray(), standing.copy(private = false), current, createdAt, owner = owner, history = history)
    }

    /**
     * The editions that publish, in each Public Channel of [state] whose `@everyone` reads its
     * history, the planes under every past root [entry] holds that its `history` lacks (CORD-03 §2):
     * a manager's duty once a Refounding moved the root, so a member who joins after it reads what
     * came before. [holdsAnything] says whether a past plane carries anything (an empty one is never
     * published). Empty when [actor] doesn't manage Channels.
     */
    suspend fun pastRootHistoryEditions(
        actor: NostrSigner,
        cp: ControlPlaneKeys,
        entry: ConcordCommunityListEntry,
        state: ConcordCommunityState,
        current: List<ControlEdition>,
        createdAt: Long,
        holdsAnything: suspend (ConcordHistoryPlane) -> Boolean = { true },
    ): List<Event> {
        val authority = state.authority
        if (!authority.isOwner(actor.pubKey) && !authority.hasPermission(actor.pubKey, ConcordPermissions.MANAGE_CHANNELS)) return emptyList()
        val communityId = entry.id.hexToByteArray()
        val out = ArrayList<Event>()
        var chain = current
        for (channel in state.orderedChannels) {
            if (channel.definition.private || !state.everyoneReadsHistory(channel.channelIdHex)) continue
            val lacking = ConcordActions.pastRootHistory(entry, channel.channelIdHex).filter { p -> channel.history.none { it.key.publicKeyHex == p.key.publicKeyHex } }
            val add = lacking.filter { holdsAnything(it) }
            if (add.isEmpty()) continue
            val wrap = ConcordModeration.defineChannel(actor, cp, communityId, channel.channelIdHex.hexToByteArray(), channel.definition, chain, createdAt, owner = entry.owner, history = add)
            out += wrap
            chain = chain + ConcordActions.controlEditions(listOf(wrap), cp)
        }
        return out
    }

    // ---- channel rotations (CORD-06 §1-2) -------------------------------------

    /**
     * The bit a Channel rotator acts on members under (CORD-06 §3 "Authority"): `MANAGE_CHANNELS`
     * when it holds it, `BAN` otherwise. Every reader honors a Channel rotation from an unbanned
     * holder of either, which is how a moderator who can only ban still cuts the banned member from
     * the Private Channels they could read.
     */
    fun rotationBit(
        authority: AuthorityResolver,
        actor: HexKey,
    ): Int = if (authority.hasPermission(actor, ConcordPermissions.MANAGE_CHANNELS)) ConcordPermissions.MANAGE_CHANNELS else ConcordPermissions.BAN

    /**
     * Whether [actor] may launch a single-channel Rekey cutting [removed] (CORD-06 §3 "Authority"):
     * `MANAGE_CHANNELS` or `BAN` ([rotationBit]), strictly outranking every removed target. The owner
     * may always; the owner is never a valid target.
     */
    fun canRotate(
        authority: AuthorityResolver,
        actor: HexKey,
        removed: Collection<HexKey>,
    ): Boolean {
        if (authority.isOwner(actor)) return true
        val bit = rotationBit(authority, actor)
        if (!authority.hasPermission(actor, bit)) return false
        return removed.all { it.equals(actor, ignoreCase = true) || authority.canActOn(actor, it, bit) }
    }

    /**
     * Everyone entitled to the Private Channel [channelIdHex] in [state], the owner included and the
     * banned never. On the legacy Roster that is the holders of a Role scoped to it
     * ([ConcordInviteVend.entitledMembers]); on Roles v2 it is whoever resolves VIEW_CHANNEL there as
     * a Private Channel (CORD-04 §8). Only a Role, an overwrite naming the member or having created
     * the Channel can open one, so the fold names every candidate and no member census is needed.
     */
    fun entitledMembers(
        state: ConcordCommunityState,
        channelIdHex: HexKey,
    ): Set<HexKey> {
        val authority = state.authority
        if (!state.isRolesV2) return ConcordInviteVend.entitledMembers(authority, channelIdHex)
        val id = channelIdHex.lowercase()
        val candidates = HashSet<HexKey>(authority.roleHolders())
        state.overwritesIn(state.syncs[id] ?: id).forEach { o -> if (o.targetKind == ChannelOverwrite.MEMBER) o.targetId?.let { candidates.add(it.lowercase()) } }
        state.openedChannels[id]?.creator?.let { candidates.add(it.lowercase()) }
        return candidates
            .filterTo(HashSet()) { !authority.isBanned(it) && state.channelPermissions(it, id, isPrivate = true).has(ConcordPermissions.VIEW_CHANNEL) }
            .apply { add(authority.owner()) }
    }

    /**
     * Who gained and who lost each Private Channel of [after] between two folds: the members to hand
     * its key to, and the ones a rotation must cut (a Grant, a revoke, a Role edit, a ban).
     *
     * On Roles v2 only the losses are reported: there a gained key is delivered on the Channel's
     * access plane by whoever holds it (CORD-03 §5), while a cut is owed by the member whose change
     * caused it.
     */
    fun accessChanges(
        before: ConcordCommunityState,
        after: ConcordCommunityState,
    ): List<ConcordInviteVend.AccessChange> {
        if (!after.isRolesV2) return ConcordInviteVend.accessChanges(before.authority, after.authority, after.privateChannelIds)
        return after.privateChannelIds.mapNotNull { id ->
            val lost = entitledMembers(before, id) - entitledMembers(after, id)
            if (lost.isEmpty()) null else ConcordInviteVend.AccessChange(id.lowercase(), emptySet(), lost)
        }
    }

    /**
     * Everything a change of access owes the Private Channels, for a front end to carry out:
     *  - what moved between the two folds ([accessChanges]);
     *  - with [banned], the channels that member can still read because an earlier attempt at their ban
     *    never rotated them ([channelsLeftOpenBy]), so repeating the ban finishes it;
     *  - the channels of [entry] with a rotation started and never finished ([reserved] holds the
     *    [reservationId] of each), whoever it was cutting.
     */
    fun accessPlan(
        entry: ConcordCommunityListEntry,
        before: ConcordCommunityState,
        after: ConcordCommunityState,
        editions: Collection<ControlEdition>,
        banned: HexKey? = null,
        reserved: Collection<String> = emptyList(),
    ): List<ChannelAccessStep> {
        val gained = LinkedHashMap<HexKey, Set<HexKey>>()
        val lost = LinkedHashMap<HexKey, Set<HexKey>>()
        for (change in accessChanges(before, after)) {
            gained[change.channelIdHex] = change.gained
            lost[change.channelIdHex] = change.lost
        }
        if (banned != null) {
            for (id in channelsLeftOpenBy(entry, after, editions, banned)) lost[id] = lost[id].orEmpty() + banned.lowercase()
        }
        val unfinished =
            after.privateChannelIds.map { it.lowercase() }.filterTo(HashSet()) { id ->
                ConcordChannelKeyring.heldKey(entry, id)?.let { reservationId(it) in reserved } == true
            }
        return (gained.keys + lost.keys + unfinished).map { id ->
            val cut = lost[id].orEmpty()
            ChannelAccessStep(id, gained[id].orEmpty(), cut, rotate = cut.isNotEmpty() || id in unfinished)
        }
    }

    /**
     * The held Private Channels the standing ban of [member] should have cut and did not: they could
     * read the channel when they were banned, and the key [entry] holds is older than the ban. A ban
     * whose rotation no relay took leaves such a channel, and nothing in the folds shows it afterwards.
     */
    fun channelsLeftOpenBy(
        entry: ConcordCommunityListEntry,
        state: ConcordCommunityState,
        editions: Collection<ControlEdition>,
        member: HexKey,
    ): Set<HexKey> {
        val m = member.lowercase()
        if (!state.authority.isBanned(m)) return emptySet()
        val communityId = entry.id.hexToByteArray()
        val authority = state.authority
        val banlists = ControlEdition.admissibleIn(editions, communityId).filter { it.entityKind == ControlEntityKind.BANLIST }
        // An edition its author had no standing for is noise, unless no other says when the ban began.
        val since =
            bannedSince(banlists.filter { authority.isOwner(it.author) || authority.hasPermission(it.author, ConcordPermissions.BAN) }, m)
                ?: bannedSince(banlists, m)
                ?: return emptySet()
        val stale =
            state.privateChannelIds.map { it.lowercase() }.filter { id ->
                val held = ConcordChannelKeyring.heldKey(entry, id) ?: return@filter false
                val mintedAt = keyedSince(held)
                mintedAt == null || mintedAt < since
            }
        if (stale.isEmpty()) return emptySet()
        // The roster as it stood without the ban: no Banlist, and not the strip that came with it.
        val grant = ConcordKeyDerivation.grantCoordinate(communityId, m.hexToByteArray()).toHexKey()
        val unbanned =
            editions.filterNot {
                it.entityKind == ControlEntityKind.BANLIST ||
                    (it.entityKind == ControlEntityKind.GRANT && it.entityIdHex == grant && it.createdAt >= since)
            }
        val then = ConcordCommunityState.fold(unbanned, communityId, entry.owner, emptyMap(), ConcordActions.channelConversationKeys(entry))
        return stale.filterTo(LinkedHashSet()) { m in entitledMembers(then, it) }
    }

    /**
     * When the ban of [member] that stands today began: the first Banlist edition naming them since
     * the last one that did not. Every later ban of someone else names them again, so the newest
     * edition alone would date the ban too late.
     */
    private fun bannedSince(
        banlists: Collection<ControlEdition>,
        member: HexKey,
    ): Long? {
        var since: Long? = null
        for (e in banlists.sortedBy { it.version }) {
            val names = ConcordJson.decodeBanlist(e.content) ?: continue
            since = if (names.any { it.equals(member, ignoreCase = true) }) since ?: e.createdAt else null
        }
        return since
    }

    /** When [held] replaced the key before it, from the newest retired key's `retired_at`; null when it is the first. */
    private fun keyedSince(held: PrivateChannelKey): Long? =
        (held.extras[ConcordChannelKeyring.PRIORS] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?.maxByOrNull { (it["epoch"] as? JsonPrimitive)?.longOrNull ?: Long.MIN_VALUE }
            ?.let { (it["retired_at"] as? JsonPrimitive)?.longOrNull }

    /**
     * Names the rotation off [held]: its channel, the epoch it moves to and the key it replaces. A
     * reservation under this id belongs to a rotation still owed; once the key moves on, the id does too.
     */
    fun reservationId(held: PrivateChannelKey): String = "${held.channelId.lowercase()}:${held.epoch + 1}:${ConcordChannelRekey.prevCommit(held.epoch, held.key.hexToByteArray())}"

    /**
     * The members a rotation of [channelIdHex] keeps (Armada `handleRotateChannelKey`): exactly
     * those entitled today ([entitledMembers]) plus the [rotator], who must keep every key or nobody
     * could rotate the channel next time.
     */
    fun keepSet(
        state: ConcordCommunityState,
        channelIdHex: HexKey,
        rotator: HexKey,
    ): Set<HexKey> = entitledMembers(state, channelIdHex) + rotator.lowercase()

    /**
     * The wraps of one rotation of [held] to [newKey] for [keep], sealed under [sealingRoot] (the
     * current root for a single-channel Rekey, the PRIOR root inside a Refounding — CORD-06 §3), and
     * citing [authority] on every chunk.
     */
    suspend fun buildRotation(
        rotator: NostrSigner,
        sealingRoot: ByteArray,
        held: PrivateChannelKey,
        newKey: ByteArray,
        keep: Collection<HexKey>,
        createdAt: Long,
        authority: AuthorityCitation?,
    ): List<Event> =
        ConcordChannelRekey.build(
            rotatorSigner = rotator,
            sealingRoot = sealingRoot,
            channelId = held.channelId.hexToByteArray(),
            heldKey = held.key.hexToByteArray(),
            heldEpoch = held.epoch,
            newKey = newKey,
            recipients = keep + rotator.pubKey,
            createdAt = createdAt,
            authority = authority,
        )

    /** The roots a member watches channel rekeys under: the current one and the canonical prior one (CORD-06 §3). */
    fun watchRoots(entry: ConcordCommunityListEntry): List<ByteArray> {
        val prior = ConcordRefounding.canonicalHeldRoots(entry.heldRoots).filter { it.epoch == entry.rootEpoch - 1 }
        return (listOf(entry.root) + prior.map { it.key }).distinct().map { it.hexToByteArray() }
    }

    /**
     * Every channel-rekey address this entry should watch (CORD-06 §2): per held Private Channel,
     * the next [ConcordChannelRekey.LOOKAHEAD] channel epochs past the held one, under each of
     * [watchRoots]. Address hex → key.
     */
    fun watchKeys(
        entry: ConcordCommunityListEntry,
        keyless: Collection<HexKey> = emptyList(),
    ): Map<HexKey, GroupKey> {
        val out = LinkedHashMap<HexKey, GroupKey>()
        val roots = watchRoots(entry)
        for (held in entry.privateChannels) {
            if (ConcordChannelKeyring.heldKey(entry, held.channelId) == null) continue
            val channelId = held.channelId.hexToByteArray()
            for (root in roots) {
                for (ahead in 1..ConcordChannelRekey.LOOKAHEAD) {
                    val key = ConcordChannelRekey.address(root, channelId, held.epoch + ahead)
                    out[key.publicKeyHex] = key
                }
            }
        }
        out.putAll(keylessWatchKeys(entry, keyless))
        return out
    }

    /**
     * The Private Channels [state] folds that [entry] holds no key for. A rotation may still hand
     * one over (CORD-03 §2: making a Public Channel private sends its first key that way), so
     * their rekey addresses are watched too ([keylessWatchKeys]).
     */
    fun keylessPrivateChannels(
        entry: ConcordCommunityListEntry,
        state: ConcordCommunityState,
    ): List<HexKey> =
        state.channels.values
            .filter { it.definition.private && ConcordChannelKeyring.heldKey(entry, it.channelIdHex) == null }
            .map { it.channelIdHex.lowercase() }

    /**
     * The channel-rekey addresses of [keyless] channels (CORD-06 §2): channel epochs
     * 1..[ConcordChannelRekey.LOOKAHEAD] under each of [watchRoots]. With no key held there is no
     * epoch to count from, so a conversion minted past that window is not seen.
     */
    fun keylessWatchKeys(
        entry: ConcordCommunityListEntry,
        keyless: Collection<HexKey>,
    ): Map<HexKey, GroupKey> {
        if (keyless.isEmpty()) return emptyMap()
        val out = LinkedHashMap<HexKey, GroupKey>()
        val roots = watchRoots(entry)
        for (id in keyless) {
            if (ConcordChannelKeyring.heldKey(entry, id) != null) continue
            val channelId = id.hexToByteArray()
            for (root in roots) {
                for (epoch in 1..ConcordChannelRekey.LOOKAHEAD) {
                    val key = ConcordChannelRekey.address(root, channelId, epoch.toLong())
                    out[key.publicKeyHex] = key
                }
            }
        }
        return out
    }

    /**
     * Whether a received channel rotation's Rotator may be honored (CORD-06 §3 Authority): the owner,
     * or a non-banned holder of `MANAGE_CHANNELS` (a single-channel Rekey) or `BAN` (a Refounding's
     * channel rekeys), whose `vac` cites a Grant our fold has synced. Key possession is never
     * authority.
     */
    fun isHonoredRotation(
        entry: ConcordCommunityListEntry,
        editions: Collection<ControlEdition>,
        authority: AuthorityResolver,
        rotation: ChannelRotation,
    ): Boolean {
        val rotator = rotation.rotator
        if (!authority.isOwner(rotator)) {
            if (authority.isBanned(rotator)) return false
            if (!authority.hasPermission(rotator, ConcordPermissions.MANAGE_CHANNELS) && !authority.hasPermission(rotator, ConcordPermissions.BAN)) return false
        }
        val heads = ConcordRotationAuthority.headsOf(editions, entry.id, entry.owner)
        return ConcordRotationAuthority.citationSatisfied(entry.id, rotator, entry.owner, rotation.authority, heads)
    }

    /** Whether [rotator] strictly outranks [me] — only such a Rotator's omission is a cut (CORD-06 §3). */
    fun outranks(
        authority: AuthorityResolver,
        rotator: HexKey,
        me: HexKey,
    ): Boolean {
        if (authority.isOwner(me)) return false
        val theirs = authority.rank(rotator) ?: return false
        val mine = authority.rank(me) ?: Long.MAX_VALUE
        return theirs < mine
    }

    /**
     * What the buffered channel-rekey [wraps] mean for each Private Channel [entry] holds a key for
     * (CORD-06 §2), per channel id: an adoption moves that channel's key forward, a cut drops it and
     * records `channel_cuts`. Channels with nothing to do are omitted. The caller applies the result
     * inside its List write ([applyOutcome]).
     */
    suspend fun receive(
        entry: ConcordCommunityListEntry,
        wraps: Collection<Event>,
        editions: Collection<ControlEdition>,
        authority: AuthorityResolver,
        recipient: NostrSigner,
        open: StreamWrapOpener = StreamWrapOpener.DIRECT,
        keyless: Collection<HexKey> = emptyList(),
    ): Map<HexKey, ChannelRekeyOutcome> {
        if (wraps.isEmpty()) return emptyMap()
        val keys = watchKeys(entry, keyless)
        val me = recipient.pubKey
        val joinedAtSecs = entry.addedAt / 1000
        val out = LinkedHashMap<HexKey, ChannelRekeyOutcome>()
        for (held in entry.privateChannels) {
            if (ConcordChannelKeyring.heldKey(entry, held.channelId) == null) continue
            val id = held.channelId.lowercase()
            val rotations = ConcordChannelRekey.rotations(wraps, keys, id, open)
            if (rotations.isEmpty()) continue
            val outcome =
                ConcordChannelRekey.walk(
                    rotations = rotations,
                    channelIdHex = id,
                    heldKey = held.key.hexToByteArray(),
                    heldEpoch = held.epoch,
                    recipientSigner = recipient,
                    joinedAtSecs = joinedAtSecs,
                    honored = { isHonoredRotation(entry, editions, authority, it) },
                    outranksMe = { outranks(authority, it, me) },
                )
            // A rotation that makes the Channel private again commits to the community root, not to
            // the earlier private era's key we still hold: it extends our chain too (CORD-03 §2).
            val result = if (outcome is ChannelRekeyOutcome.None) conversion(entry, rotations, id, editions, authority, recipient, joinedAtSecs) else outcome
            if (result !is ChannelRekeyOutcome.None) out[id] = result
        }
        for (id in keyless) {
            if (ConcordChannelKeyring.heldKey(entry, id) != null) continue
            val rotations = ConcordChannelRekey.rotations(wraps, keys, id, open)
            if (rotations.isEmpty()) continue
            val result = conversion(entry, rotations, id, editions, authority, recipient, joinedAtSecs)
            if (result !is ChannelRekeyOutcome.None) out[id.lowercase()] = result
        }
        return out
    }

    /**
     * Follows a conversion to Private (CORD-03 §2, CORD-06 §2): a Channel rotation from the owner or
     * a `MANAGE_CHANNELS` holder committing to `(prevepoch, community_root)` for a root [entry]
     * holds, carrying our blob. The walk starts at each such `prevepoch`, newest first, from the
     * root, and moves on through any later rotation chained off the converted key. It never removes
     * us (that is the regular walk's call), and the root it steps off is not a channel key, so it
     * is left out of the stepped-over keys (Armada `convertsChannel`).
     */
    private suspend fun conversion(
        entry: ConcordCommunityListEntry,
        rotations: List<ChannelRotation>,
        channelIdHex: HexKey,
        editions: Collection<ControlEdition>,
        authority: AuthorityResolver,
        recipient: NostrSigner,
        joinedAtSecs: Long,
    ): ChannelRekeyOutcome {
        val roots = watchRoots(entry)
        val converts = { r: ChannelRotation ->
            isHonoredRotation(entry, editions, authority, r) &&
                (authority.isOwner(r.rotator) || authority.hasPermission(r.rotator, ConcordPermissions.MANAGE_CHANNELS))
        }
        val starts =
            rotations
                .filter { r -> roots.any { r.prevCommit == ConcordChannelRekey.prevCommit(r.prevEpoch, it) } }
                .map { it.prevEpoch }
                .distinct()
                .sortedDescending()
        for (start in starts) {
            for (root in roots) {
                val walked =
                    ConcordChannelRekey.walk(
                        rotations = rotations,
                        channelIdHex = channelIdHex,
                        heldKey = root,
                        heldEpoch = start,
                        recipientSigner = recipient,
                        joinedAtSecs = joinedAtSecs,
                        honored = { r -> if (r.newEpoch == start + 1) converts(r) else isHonoredRotation(entry, editions, authority, r) },
                        outranksMe = { false },
                    )
                if (walked is ChannelRekeyOutcome.Adopted) {
                    val stepped = walked.steppedOver.filter { s -> roots.none { it.contentEquals(s.key) } }
                    return ChannelRekeyOutcome.Adopted(walked.key, walked.epoch, stepped)
                }
            }
        }
        return ChannelRekeyOutcome.None
    }

    /**
     * [current] with [outcomes] applied — only where the channel is still at the epoch the outcome
     * was computed from ([fromEpochs]), so a write racing another adoption never rolls a key back —
     * or null when nothing changed.
     */
    fun applyOutcome(
        current: ConcordCommunityListEntry,
        outcomes: Map<HexKey, ChannelRekeyOutcome>,
        fromEpochs: Map<HexKey, Long>,
    ): ConcordCommunityListEntry? {
        var next = current
        for ((id, outcome) in outcomes) {
            val held = ConcordChannelKeyring.heldKey(next, id)
            if (held == null) {
                // A keyless channel's first key (a conversion to Private), only while still keyless.
                if (outcome is ChannelRekeyOutcome.Adopted && fromEpochs[id] == null) {
                    next = ConcordChannelKeyring.withChannelKey(next, PrivateChannelKey(id, outcome.key.toHexKey(), outcome.epoch), steppedOver = outcome.steppedOver) ?: next
                }
                continue
            }
            if (held.epoch != fromEpochs[id]) continue
            next =
                when (outcome) {
                    is ChannelRekeyOutcome.Adopted -> ConcordChannelKeyring.withRotatedKey(next, id, outcome.key.toHexKey(), outcome.epoch, steppedOver = outcome.steppedOver) ?: next
                    is ChannelRekeyOutcome.Removed -> ConcordChannelKeyring.withoutChannel(next, id, outcome.epoch)
                    ChannelRekeyOutcome.None -> next
                }
        }
        return if (next === current) null else next
    }
}
