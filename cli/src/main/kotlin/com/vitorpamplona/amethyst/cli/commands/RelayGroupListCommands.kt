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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupMigrationDetector
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupAdminsEvent
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** The account's kind-10009 list of relay groups: reading it, editing it, and following a group that moved. */
internal object RelayGroupListCommands {
    /** `relaygroup list` — the caller's joined groups from their kind-10009 list (public + private). */
    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays = ctx.outboxRelays()
            if (relays.isEmpty()) return@use Output.error("no_relays", "no relays configured; run `amy relay add`")
            val list = RelayGroupReadCommands.readGroupList(ctx, timeoutMs)
            // An unanswered read with nothing stored is not "no groups".
            if (list.unknown) {
                val why = if (list.unanswered.isEmpty()) "no relay answered for your relay list (kind 10002)" else "not every relay answered (${list.whoDidNotAnswer()})"
                return@use Output.error("fetch_failed", "no group list found, but $why, so there may be one", mapOf("queried_relays" to relays.map { it.url }))
            }
            val account = ctx.account()
            list.latest?.let { account.cache.justConsumeMyOwnEvent(it) }
            val groups = RelayGroupSupport.joined(account).distinctBy { it.groupId to it.relayUrl }
            Output.emit(
                mapOf(
                    "count" to groups.size,
                    "up_to_date" to list.served,
                    "groups" to groups.map { mapOf("group_id" to it.groupId, "relay" to it.relayUrl, "name" to it.name) },
                ),
            )
            0
        }
    }

    /** `relaygroup list add|remove ADDRESS`: the app's "Add to / Remove from Messages", with no 9021 or 9022. */
    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
        add: Boolean,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup list ${if (add) "add" else "remove"} ${GroupArg.USAGE} [--timeout S]")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = RelayGroupSupport.target(ctx, group)
            val groupId = target.groupId
            val metadata = if (add) RelayGroupSupport.state(ctx, target, timeoutMs).requireFound().metadata else null
            // As the app: a group taken off the list isn't offered again as a pending invite.
            val settings = ctx.account().settings
            if (add) settings.undismissChannelInvite(groupId.id) else settings.dismissChannelInvite(groupId.id)
            emit(RelayGroupSupport.edit(ctx, groupId, add, metadata), target.fields() + mapOf("name" to metadata?.name()))
        }
    }

    /** [JoinedListSupport.emit] under this group's own word for it, `listed`: being on the list isn't membership. */
    private fun emit(
        outcome: JoinedListSupport.Outcome,
        fields: Map<String, Any?>,
    ): Int {
        val signed = outcome.signed
        if (signed != null) {
            if (outcome.ack.isEmpty()) return RawEventSupport.noRelays()
            RawEventSupport.publishGuard(outcome.ack, signed.id)?.let { return it }
        }
        Output.emit(
            fields + mapOf("listed" to outcome.listed, "changed" to outcome.changed) +
                (signed?.let { mapOf("event_id" to it.id, "kind" to it.kind) + RawEventSupport.ackFields(outcome.ack) } ?: emptyMap()),
        )
        return 0
    }

    /** `relaygroup move ADDRESS NEW_RELAY`: the migration bar's "Move": one new version of the list, same group id. */
    suspend fun move(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup move ${GroupArg.USAGE} NEW_RELAY [--force] [--timeout S]"
        val group = GroupArg.read(args, usage)
        val newRelay = RelayGroupSupport.relay(args.positionalOrNull(group.next) ?: throw BadArgs(usage))
        // Only an address that has to be looked up waits for the check below.
        if (group.next == 2 && RelayGroupSupport.relay(args.positional(0, "relay")) == newRelay) throw BadArgs("the group is already on ${newRelay.url}")
        val force = args.bool("force")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val from = RelayGroupSupport.target(ctx, group).groupId
            val to = GroupId(from.id, newRelay)
            if (from == to) return@use Output.error("bad_args", "the group is already on ${to.relayUrl.url}")
            val account = JoinedListSupport.refresh(ctx, RelayGroupSupport.LIST, emptySet())
            if (from !in RelayGroupSupport.joinedIds(account)) return@use Output.error("not_found", "group ${from.id} on ${from.relayUrl.url} is not in your list")
            val state = RelayGroupSupport.state(ctx, to, timeoutMs)
            if (!state.exists && !force) return@use Output.error("not_found", "${to.relayUrl.url} shows no group ${to.id}; --force moves your list there anyway")
            val source = RelayGroupSupport.accountChannel(account, from, null)
            val target = RelayGroupSupport.accountChannel(account, to, state.metadata)
            val signed = account.editListTracked(account.relayGroupList) { account.relayGroupList.move(source, target) } ?: return@use Output.error("runtime", "could not write the new list")
            val ack = ctx.publish(signed, ActionSupport.accountOutbox(ctx))
            emit(JoinedListSupport.Outcome(true, signed, ack), mapOf("group_id" to to.id, "relay" to to.relayUrl.url, "from_relay" to from.relayUrl.url, "name" to state.metadata?.name()))
        }
    }

    /** `relaygroup moved [ADDRESS]`: the app's migration check, on one group or on every group of the list. */
    suspend fun moved(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = if (args.positionalOrNull(0) != null) GroupArg.read(args, "relaygroup moved [${GroupArg.USAGE}] [--timeout S]") else null
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val one = group?.let { RelayGroupSupport.target(ctx, it).groupId }
            val me = ctx.identity.pubKeyHex
            val account = ctx.account()
            AccountSync.refreshHomeLists(ctx, account, timeoutMs)
            val groups =
                if (one != null) {
                    setOf(one)
                } else {
                    JoinedListSupport.refreshForReading(ctx, listOf(RelayGroupSupport.LIST), emptySet(), timeoutMs)
                    RelayGroupSupport.joinedIds(account)
                }
            val friends =
                account.allFollows.flow
                    .settled()
                    .authors - me
            // Side by side: a relay that is gone, which is what this looks for, takes the whole timeout.
            val slots = Semaphore(MAX_STATES_AT_ONCE)
            val states = coroutineScope { groups.map { async { it to slots.withPermit { RelayGroupSupport.state(ctx, it, timeoutMs) } } }.awaitAll() }.toMap()
            val admins = states.mapValues { (groupId, state) -> adminsOf(ctx, groupId, state) }

            val people = admins.values.flatten().toSet() + friends - me
            val listFilters = people.chunked(AUTHORS_PER_FILTER).map { Filter(kinds = listOf(SimpleGroupListEvent.KIND), authors = it) }
            val adminRelays =
                admins.values
                    .flatten()
                    .distinct()
                    .take(MAX_ADMIN_LOOKUPS)
                    .flatMap { ctx.readRelaysOf(it) }
            val relays = ctx.outboxRelays() + ctx.bootstrapRelays() + groups.map { it.relayUrl } + adminRelays
            if (listFilters.isNotEmpty()) ctx.drain(relays.associateWith { listFilters }, timeoutMs)
            val lists = listFilters.flatMap { ctx.store.query<SimpleGroupListEvent>(it) }

            Output.emit(
                mapOf(
                    "checked" to groups.size,
                    "groups" to
                        states.map { (groupId, state) ->
                            val found = RelayGroupMigrationDetector.detect(groupId, lists, admins.getValue(groupId), friends, me)
                            mapOf(
                                "group_id" to groupId.id,
                                "relay" to groupId.relayUrl.url,
                                "name" to state.metadata?.name(),
                                "reachable" to state.answered,
                                "admins_known" to (state.answered || admins.getValue(groupId).isNotEmpty()),
                                "relocations" to
                                    found.map {
                                        mapOf(
                                            "relay" to it.relay.url,
                                            "admins" to it.admins.sorted(),
                                            "friends" to it.friends.sorted(),
                                            "still_list_current" to it.stillListsCurrent.sorted(),
                                            "looks_like_move" to it.looksLikeMove,
                                        )
                                    },
                            )
                        },
                ),
            )
            0
        }
    }

    /**
     * The group's admins: read now, or as last seen when its relay stopped answering, which is when a
     * move matters most. Ids such as `_` are used on many relays and anyone can sign a 39001, so a
     * stored one counts only by the key the relay says, or last said, is its own; without that they are not known.
     */
    private suspend fun adminsOf(
        ctx: Context,
        groupId: GroupId,
        state: RelayGroupSupport.GroupState,
    ): Set<HexKey> {
        val current = state.admins.mapTo(HashSet<HexKey>()) { it.pubKey }
        if (current.isNotEmpty() || state.answered) return current
        val relayKey = ctx.relayInfo(groupId.relayUrl)?.self ?: ctx.state.groupRelayKeys[groupId.relayUrl.url] ?: return emptySet()
        return ctx.store
            .query<GroupAdminsEvent>(Filter(kinds = listOf(GroupAdminsEvent.KIND), authors = listOf(relayKey), tags = mapOf("d" to listOf(groupId.id))))
            .maxByOrNull { it.createdAt }
            ?.admins()
            ?.mapTo(HashSet()) { it.pubKey }
            .orEmpty()
    }

    private const val AUTHORS_PER_FILTER = 500
    private const val MAX_ADMIN_LOOKUPS = 20
    private const val MAX_STATES_AT_ONCE = 8
}
