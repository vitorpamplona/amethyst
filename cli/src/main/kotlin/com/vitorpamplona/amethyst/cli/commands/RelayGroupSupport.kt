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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupRead
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayReadFailure
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.buzz.membershipAuthority.MembershipAuthority
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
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

    fun relay(url: String): NormalizedRelayUrl = normalizeGroupRelay(url) ?: throw BadArgs("invalid relay url: $url")

    /** The [value] given to `--[name] true|false`, or null when not given. */
    fun trueFalse(
        name: String,
        value: String?,
    ): Boolean? =
        when (value) {
            null -> null
            "true" -> true
            "false" -> false
            else -> throw BadArgs("--$name takes true or false, not $value")
        }

    /** One of two opposite switches (`--private` / `--public`), or null when neither is given. */
    fun eitherOr(
        args: Args,
        on: String,
        off: String,
    ): Boolean? {
        val isOn = args.bool(on)
        val isOff = args.bool(off)
        if (isOn && isOff) throw BadArgs("give --$on or --$off, not both")
        return if (isOn) {
            true
        } else if (isOff) {
            false
        } else {
            null
        }
    }

    /** The topics of `--topics a,b`: without `#`, lower case, once each. */
    fun topics(values: List<String>): List<String> = values.map { it.removePrefix("#").lowercase() }.filter { it.isNotEmpty() }.distinct()

    /** `--geohash`: empty clears it. */
    fun geohashes(value: String): List<String> = if (value.isBlank()) emptyList() else listOf(ChatSupport.geohash(value) ?: throw BadArgs("--geohash is not a geohash: $value"))

    suspend fun isBuzz(
        ctx: Context,
        relay: NormalizedRelayUrl,
    ): Boolean = BuzzRelayDialect.isBuzz(relay) || BuzzRelayDialect.looksLikeBuzzRelay(relay, ctx.relayInfo(relay))

    suspend fun isBuzz(target: GroupTarget): Boolean = BuzzRelayDialect.isBuzz(target.relay) || BuzzRelayDialect.looksLikeBuzzRelay(target.relay, target.relayInfo())

    /** The group [group] names; ends the verb when its address can't be looked up or names another relay's key. */
    suspend fun target(
        ctx: Context,
        group: GroupArg,
    ): GroupTarget =
        when (val found = group.resolve(ctx)) {
            is GroupArg.Resolved.Target -> found.target
            is GroupArg.Resolved.Failed -> throw CliFailure(found.code, found.detail)
        }

    /** What its host relay says of a group. [channel] is the app's model of it, for what it derives. */
    class GroupState(
        val target: GroupTarget,
        val channel: RelayGroupChannel,
        val read: RelayGroupRead,
    ) {
        private val found = (read as? RelayGroupRead.Found)?.state
        val metadata: GroupMetadataEvent? = found?.metadata
        val membersEvent: GroupMembersEvent? = found?.members
        val admins: List<GroupAdminTag> = found?.admins?.admins().orEmpty()
        val members: List<HexKey> = membersEvent?.members().orEmpty()
        val people: Set<HexKey> = members.toSet() + admins.map { it.pubKey }
        val exists: Boolean get() = found != null

        /** False when the relay did not finish answering: missing state is then unknown, not absent. */
        val answered: Boolean get() = read !is RelayGroupRead.Failed

        /** Ends the verb with why there is nothing to show, when there is nothing. */
        fun requireFound(): GroupState {
            val url = target.relay.url
            return when (read) {
                is RelayGroupRead.Found -> {
                    this
                }

                is RelayGroupRead.Missing -> {
                    throw CliFailure("not_found", "no group ${target.id} found on $url")
                }

                is RelayGroupRead.Unverified -> {
                    throw CliFailure("unverified", "$url has events for ${target.id}, but its own key signed none of them")
                }

                is RelayGroupRead.Failed -> {
                    val why = read.failure
                    val code = if (why.reason == RelayReadFailure.Reason.TIMEOUT) "timeout" else "fetch_failed"
                    throw CliFailure(code, "could not read the group ${target.id} from $url (${why.reason.code}${if (why.message.isBlank()) "" else ": ${why.message}"})", mapOf("reason" to why.reason.code))
                }
            }
        }
    }

    /** Reads [target]'s metadata, roster and roles from its relay, as [RelayGroupReadCommands.readGroup] trusts them. */
    suspend fun state(
        ctx: Context,
        target: GroupTarget,
        timeoutMs: Long,
        notes: OneShotNoteCache = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs),
    ): GroupState = stateOf(ctx, target, RelayGroupReadCommands.readGroup(ctx, target, timeoutMs), notes)

    /** [read] of [target] in the app's own model. */
    suspend fun stateOf(
        ctx: Context,
        target: GroupTarget,
        read: RelayGroupRead,
        notes: OneShotNoteCache,
    ): GroupState {
        val info = target.relayInfo()
        info?.self?.let { ctx.state.groupRelayKeys[target.relay.url] = it }
        BuzzRelayDialect.looksLikeBuzzRelay(target.relay, info)
        (read as? RelayGroupRead.Found)?.state?.let { state ->
            notes.addAll(listOfNotNull(state.metadata, state.admins, state.members, state.roles).map { target.relay to it })
        }
        return GroupState(target, notes.cache.getOrCreateRelayGroupChannel(target.groupId), read)
    }

    suspend fun state(
        ctx: Context,
        groupId: GroupId,
        timeoutMs: Long,
    ): GroupState = state(ctx, GroupTarget(groupId, null, ctx), timeoutMs)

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
            val why = "the kind-10009 group list was not updated: ${e.message}"
            Output.warn(why)
            ListUpdate(groupId in joinedIds(ctx.account()), why)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ListUpdate(groupId in joinedIds(ctx.account()), "the kind-10009 group list was not updated: ${JoinedListSupport.reason(e)}")
        }
}
