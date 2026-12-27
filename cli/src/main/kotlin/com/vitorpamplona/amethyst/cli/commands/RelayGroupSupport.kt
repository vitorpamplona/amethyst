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
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.buzz.membershipAuthority.MembershipAuthority
import com.vitorpamplona.quartz.buzz.membershipAuthority.ParsedList
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupAdminsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupRolesEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupAdminTag
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.GroupTag
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent
import kotlin.coroutines.cancellation.CancellationException

/**
 * NIP-MA: whether a relay stored this membership request (9000, 9001, 9021, 9022) for the channel's
 * membership authority to decide instead of applying it: its `OK true` starts with `pending:`.
 */
internal fun Map<NormalizedRelayUrl, PublishResult>.isPendingRequest(): Boolean = values.any { it.accepted && MembershipAuthority.isPendingReply(it.message) }

/** Normalize a user-supplied relay URL for a group, or null if unparseable. */
internal fun normalizeGroupRelay(url: String): NormalizedRelayUrl? = RelayUrlNormalizer.normalizeOrNull(url.trim())

/**
 * Whether the caller's kind-10009 group list now names the group, and why it could not be changed.
 * Only bookkeeping: the relay decides membership, so a group that is not listed still works. A Buzz
 * relay refuses 10009 from members, so when it is the only outbox relay the list cannot be stored.
 */
internal class ListUpdate(
    val listed: Boolean,
    val detail: String? = null,
) {
    fun fields(): Map<String, Any?> = if (detail == null) mapOf("listed" to listed) else mapOf("listed" to listed, "list_note" to detail)
}

/** What the `relaygroup` verbs share: naming a group, reading its relay-signed state, and the kind-10009 list. */
internal object RelayGroupSupport {
    /** The account's kind-10009 list of joined groups. */
    val LIST = JoinedListSupport.JoinedList(SimpleGroupListEvent.KIND) { it.relayGroupList }

    /** RELAY and GROUP_ID, the first two words of most verbs; `bad_args` with [usage] when missing. */
    fun groupId(
        args: Args,
        usage: String,
    ): GroupId {
        val relayUrl = requireNotNull(args.positionalOrNull(0)) { usage }
        val id = requireNotNull(args.positionalOrNull(1)) { usage }
        return GroupId(id, relay(relayUrl))
    }

    fun relay(url: String): NormalizedRelayUrl = requireNotNull(normalizeGroupRelay(url)) { "invalid relay url: $url" }

    /** The [value] given to `--[name] true|false`, or null when not given. */
    fun trueFalse(
        name: String,
        value: String?,
    ): Boolean? =
        when (value) {
            null -> null
            "true" -> true
            "false" -> false
            else -> throw IllegalArgumentException("--$name takes true or false, not $value")
        }

    /** One of two opposite switches (`--private` / `--public`), or null when neither is given. */
    fun eitherOr(
        args: Args,
        on: String,
        off: String,
    ): Boolean? {
        val isOn = args.bool(on)
        val isOff = args.bool(off)
        require(!(isOn && isOff)) { "pass one of --$on and --$off, not both" }
        return if (isOn) {
            true
        } else if (isOff) {
            false
        } else {
            null
        }
    }

    /** The topics of `--topics a,b`: without `#`, lower case, once each. */
    fun topics(value: String): List<String> =
        value
            .split(',')
            .map { it.trim().removePrefix("#").lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()

    /** `--geohash`: empty clears it. */
    fun geohashes(value: String): List<String> = if (value.isBlank()) emptyList() else listOf(requireNotNull(ChatSupport.geohash(value)) { "--geohash is not a geohash: $value" })

    suspend fun isBuzz(
        ctx: Context,
        relay: NormalizedRelayUrl,
    ): Boolean = BuzzRelayDialect.isBuzz(relay) || BuzzRelayDialect.looksLikeBuzzRelay(relay, ctx.relayInfo(relay))

    /**
     * A predicate for whether a 39xxx author is the host relay's approved key. NIP-29: metadata is
     * "signed by the relay keypair directly … as stated by the NIP-11 `self` pubkey". When the relay
     * publishes `self` we enforce it strictly; when it omits `self` we fall back to the weaker
     * "advertises NIP-29" signal; a relay with neither yields no genuine groups.
     */
    fun relaySignedFilter(info: Nip11RelayInformation?): (HexKey) -> Boolean {
        val self = info?.self
        return when {
            self != null -> { author -> author == self }
            info?.supported_nips?.any { it == "29" } == true -> { _ -> true }
            else -> { _ -> false }
        }
    }

    /** A group's relay-signed state. [channel] is the app's model of it, for what it derives. */
    class GroupState(
        val groupId: GroupId,
        val channel: RelayGroupChannel,
        val metadata: GroupMetadataEvent?,
        val adminsEvent: GroupAdminsEvent?,
        val membersEvent: GroupMembersEvent?,
        val rolesEvent: GroupRolesEvent?,
        /** False when the relay did not answer: missing state is then unknown, not absent. */
        val answered: Boolean,
    ) {
        val admins: List<GroupAdminTag> = adminsEvent?.admins().orEmpty()
        val members: List<HexKey> = membersEvent?.members().orEmpty()
        val people: Set<HexKey> = members.toSet() + admins.map { it.pubKey }
        val exists: Boolean get() = metadata != null || people.isNotEmpty()

        /** Ends the verb with `not_found`, or `fetch_failed` when the relay didn't answer. */
        fun requireFound(): GroupState {
            if (exists) return this
            if (!answered) throw CliFailure("fetch_failed", "could not read group ${groupId.id} from ${groupId.relayUrl.url}")
            throw CliFailure("not_found", "no group ${groupId.id} found on ${groupId.relayUrl.url}")
        }
    }

    /** Reads [groupId]'s metadata, roster and roles from its relay, keeping only what the relay's own key signed. */
    suspend fun state(
        ctx: Context,
        groupId: GroupId,
        timeoutMs: Long,
        notes: OneShotNoteCache = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs),
    ): GroupState {
        val relay = groupId.relayUrl
        val info = ctx.relayInfo(relay)
        info?.self?.let { ctx.state.groupRelayKeys[relay.url] = it }
        val relaySigned = relaySignedFilter(info)
        BuzzRelayDialect.looksLikeBuzzRelay(relay, info)
        val filter =
            Filter(
                kinds = listOf(GroupMetadataEvent.KIND, GroupAdminsEvent.KIND, GroupMembersEvent.KIND, GroupRolesEvent.KIND),
                tags = mapOf("d" to listOf(groupId.id)),
                limit = 10,
            )
        val result = ctx.drainResult(mapOf(relay to listOf(filter)), timeoutMs)
        val served = result.events.map { it.second }
        val events = served.filter { relaySigned(it.pubKey) }

        val metadata = events.filterIsInstance<GroupMetadataEvent>().maxByOrNull { it.createdAt }
        val admins = events.filterIsInstance<GroupAdminsEvent>().maxByOrNull { it.createdAt }
        // NIP-MA: on a relay that advertises it, the key the relay-signed 39000 names signs the
        // member list instead, and only a well-formed list of that key's is the roster.
        val authority = metadata?.membershipAuthority()?.takeIf { info?.supportsExtension(MembershipAuthority.NIP11_EXTENSION) == true }
        val community = metadata?.buzzCommunity()
        val members =
            if (authority != null) {
                served
                    .filterIsInstance<GroupMembersEvent>()
                    .filter { community != null && MembershipAuthority.parseList(it, authority, groupId.id, community, metadata.buzzChannelType()) is ParsedList.Ok }
                    .maxByOrNull { it.createdAt }
            } else {
                events.filterIsInstance<GroupMembersEvent>().maxByOrNull { it.createdAt }
            }
        val roles = events.filterIsInstance<GroupRolesEvent>().maxByOrNull { it.createdAt }

        notes.addAll(listOfNotNull(metadata, admins, members, roles).map { relay to it })
        return GroupState(groupId, notes.cache.getOrCreateRelayGroupChannel(groupId), metadata, admins, members, roles, result.anyRelayServed)
    }

    /** Signs [template], sends it to the group's relay and reports it, with what [after] adds once the relay took it. */
    suspend fun send(
        ctx: Context,
        groupId: GroupId,
        template: EventTemplate<out Event>,
        fields: Map<String, Any?> = emptyMap(),
        after: suspend (Map<NormalizedRelayUrl, PublishResult>) -> Map<String, Any?> = { emptyMap() },
    ): Int {
        val signed: Event = ctx.signer.sign(template)
        val ack = ctx.publish(signed, setOf(groupId.relayUrl))
        RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
        Output.emit(
            mapOf("event_id" to signed.id, "kind" to signed.kind, "group_id" to groupId.id, "relay" to groupId.relayUrl.url) +
                fields + mapOf("published" to ack.values.any { it.accepted }) + after(ack),
        )
        return 0
    }

    /** The groups the account's list names. */
    suspend fun joined(account: Account): Set<GroupTag> =
        account.relayGroupList
            .getRelayGroupList()
            ?.let { account.relayGroupListDecryptionCache.groupSet(it) }
            .orEmpty()

    /** [joined] by group, however each relay is spelled in the list. */
    suspend fun joinedIds(account: Account): Set<GroupId> = joined(account).mapNotNullTo(LinkedHashSet()) { tag -> RelayUrlNormalizer.normalizeOrNull(tag.relayUrl)?.let { GroupId(tag.groupId, it) } }

    /** The account's channel for [groupId], with [metadata] so the list entry carries the group's name. */
    fun accountChannel(
        account: Account,
        groupId: GroupId,
        metadata: GroupMetadataEvent?,
    ): RelayGroupChannel {
        metadata?.let { account.cache.consume(it, groupId.relayUrl, true) }
        return account.cache.getOrCreateRelayGroupChannel(groupId)
    }

    /** Adds the group to (or removes it from) the account's kind-10009 list, as the app's follow and unfollow do. */
    suspend fun edit(
        ctx: Context,
        groupId: GroupId,
        add: Boolean,
        metadata: GroupMetadataEvent? = null,
    ): JoinedListSupport.Outcome {
        val channel = accountChannel(ctx.account(), groupId, metadata)
        return JoinedListSupport.apply(ctx, LIST, add, emptySet(), { groupId in joinedIds(it) }) {
            if (add) it.relayGroupList.follow(channel) else it.relayGroupList.unfollow(channel)
        }
    }

    /** [edit] after a verb's main work: a list that can't be read or stored is noted, not an error. */
    suspend fun track(
        ctx: Context,
        groupId: GroupId,
        add: Boolean,
        metadata: GroupMetadataEvent? = null,
    ): ListUpdate =
        try {
            val outcome = edit(ctx, groupId, add, metadata)
            when {
                outcome.accepted -> ListUpdate(outcome.listed)
                outcome.ack.isEmpty() -> ListUpdate(outcome.listed, "no outbox relays: the kind-10009 group list was not updated (`amy relay add` one)")
                else -> ListUpdate(outcome.listed, "no outbox relay accepted the kind-10009 group list (${outcome.refusal()}); the group still works, only your list wasn't changed")
            }
        } catch (e: CliFailure) {
            ListUpdate(groupId in joinedIds(ctx.account()), "the kind-10009 group list was not updated: ${e.message}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ListUpdate(groupId in joinedIds(ctx.account()), "the kind-10009 group list was not updated: ${JoinedListSupport.reason(e)}")
        }
}

/**
 * Shared skeleton for the group-scoped write verbs: parse RELAY + GROUP_ID from
 * positionals 0/1, build a template pinned to that group, sign, publish to the
 * host relay, and emit the ack. The [build] lambda returns the event template.
 * [allowedFlags] names flags a caller consumed on a *separate* [Args] instance
 * (e.g. a Buzz status' `--mention`), so [Args.rejectUnknown] doesn't flag them here.
 */
internal suspend fun publishScoped(
    dataDir: DataDir,
    rest: Array<String>,
    usage: String,
    allowedFlags: Array<String> = emptyArray(),
    build: (relay: NormalizedRelayUrl, groupId: String, args: Args) -> EventTemplate<out Event>,
): Int {
    val args = Args(rest)
    val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
    val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
    val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")

    Context.open(dataDir).use { ctx ->
        ctx.prepare()
        val template = build(relay, groupId, args)
        args.rejectUnknown(*allowedFlags)
        val signed = ctx.signer.sign(template)
        val ack = ctx.publish(signed, setOf(relay))
        RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
        Output.emit(
            mapOf(
                "event_id" to signed.id,
                "kind" to signed.kind,
                "group_id" to groupId,
                "relay" to relay.url,
                "published" to ack.values.any { it.accepted },
            ),
        )
        return 0
    }
}
