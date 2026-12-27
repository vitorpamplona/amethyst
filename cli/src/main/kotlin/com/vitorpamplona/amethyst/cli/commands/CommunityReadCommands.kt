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
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ChannelDiscoveryLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.CommunityLoader
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.follow.CommunityListEvent
import com.vitorpamplona.quartz.nip72ModCommunities.follow.tags.CommunityTag
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Reading NIP-72 communities the way the app's community screens do ([CommunityLoader],
 * [ChannelDiscoveryLoader]), and the account's list of joined ones.
 */
internal object CommunityReadCommands {
    private val COMMUNITIES = JoinedListSupport.JoinedList(CommunityListEvent.KIND) { it.communityList }

    private suspend fun joinedCommunities(account: Account): List<CommunityTag> =
        account.communityList
            .getCommunityList()
            ?.let { account.communityListDecryptionCache.communities(it) }
            .orEmpty()

    private suspend fun isJoined(
        account: Account,
        community: CommunityDefinitionEvent,
    ) = joinedCommunities(account).any { it.address == community.address() }

    /** The community's `naddr1…`, hinting its own relays, else [seenOn]. */
    fun naddr(
        community: CommunityDefinitionEvent,
        seenOn: Collection<NormalizedRelayUrl> = emptyList(),
    ): String =
        NAddress.create(
            community.kind,
            community.pubKey,
            community.dTag(),
            community
                .relayUrls()
                .ifEmpty { seenOn.toList() }
                .distinct()
                .take(3),
        )

    fun definitionFields(community: CommunityDefinitionEvent): Map<String, Any?> =
        mapOf(
            "name" to community.name(),
            "description" to community.description(),
            "image" to community.image()?.imageUrl,
            "guidelines" to community.rules(),
            "owner" to community.pubKey,
            "moderators" to community.moderators().map { mapOf("pubkey" to it.pubKey, "role" to it.role) },
            "relays" to community.relays().map { mapOf("relay" to it.url.url, "marker" to it.marker) },
        )

    private fun json(
        community: CommunityDefinitionEvent,
        seenOn: Collection<NormalizedRelayUrl> = emptyList(),
    ): Map<String, Any?> =
        mapOf("address" to community.addressTag(), "naddr" to naddr(community, seenOn)) +
            definitionFields(community) +
            mapOf("created_at" to community.createdAt)

    suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val communityArg = args.positional(0, "community")
        RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val found = CommunityCommands.find(ctx, args, communityArg)
            val rules = CommunityLoader(NoteSupport.access(ctx), timeoutMs).rules(found.event, found.seenOn)
            val mine =
                if (ctx.anonymous) {
                    emptyMap()
                } else {
                    mapOf("joined" to isJoined(ctx.account(), found.event), "moderating" to (ctx.identity.pubKeyHex in found.event.moderatorKeys()))
                }
            Output.emit(json(found.event, found.seenOn) + mapOf("rules" to rules?.let(CommunityCommands::rulesJson)) + mine)
            0
        }
    }

    /** `community feed|queue`: the Feed or the Mod queue tab. */
    suspend fun posts(
        dataDir: DataDir,
        rest: Array<String>,
        queue: Boolean,
    ): Int {
        val args = Args(rest)
        val communityArg = args.positional(0, "community")
        val limit = args.intFlag("limit", 50)
        if (limit < 1) return Output.error("bad_args", "--limit must be positive")
        val includeHidden = args.bool("include-hidden")
        val includeViolations = args.bool("include-violations")
        val hideViolationsFlag = args.bool("hide-violations")
        require(!includeViolations || !hideViolationsFlag) { "pass at most one of --include-violations and --hide-violations" }
        RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val (found, hidden) =
                coroutineScope {
                    val hidden = if (includeHidden) null else async { ChatSupport.hiddenUsers(ctx, timeoutMs) }
                    CommunityCommands.find(ctx, args, communityArg) to hidden?.await()
                }
            val loader = CommunityLoader(NoteSupport.access(ctx), timeoutMs)
            // The app's setting, off unless you turned it on; either flag overrides it.
            val hideViolations =
                when {
                    hideViolationsFlag -> {
                        true
                    }

                    includeViolations || ctx.anonymous -> {
                        false
                    }

                    else -> {
                        ctx
                            .account()
                            .settings.hideCommunityRulesViolations.value
                    }
                }
            val loaded = loader.load(found.event, hidden, found.seenOn, hideViolations)
            val all = if (queue) loaded.pending else loaded.approved
            val posts = FeedCommand.render(ctx, all.take(limit).mapNotNull { it.event }, timeoutMs / 1000)
            Output.emit(
                mapOf(
                    "community" to found.event.addressTag(),
                    "name" to found.event.name(),
                    "queried_relays" to loaded.queriedRelays.map { it.url },
                    "count" to posts.size,
                    "posts" to posts,
                ),
            )
            0
        }
    }

    suspend fun membership(
        dataDir: DataDir,
        rest: Array<String>,
        join: Boolean,
    ): Int {
        val args = Args(rest)
        val communityArg = args.positional(0, "community")
        val extra = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val ref =
                RawEventSupport.resolveAddress(communityArg, CommunityDefinitionEvent.KIND, ctx.identity.pubKeyHex)
                    ?: return@use Output.error("bad_args", CommunityCommands.EXPECTED)
            // Joining needs a community to join; leaving one that is gone must still work.
            val community = if (join) CommunityCommands.find(ctx, args, communityArg).event else null
            val note = ctx.account().cache.getOrCreateAddressableNote(ref.address)
            (community?.relayUrls().orEmpty() + ref.relays).firstOrNull()?.let { note.addRelay(it) }
            val outcome =
                JoinedListSupport.apply(ctx, COMMUNITIES, join, extra, { account -> joinedCommunities(account).any { it.address == ref.address } }) {
                    if (join) it.communityList.follow(note) else it.communityList.unfollow(note)
                }
            JoinedListSupport.emit(outcome, mapOf("community" to ref.address.toValue(), "name" to community?.name()))
        }
    }

    /** The new [community] in its owner's list, as the app puts it there. */
    suspend fun joinCreated(
        ctx: Context,
        community: CommunityDefinitionEvent,
        sentTo: Set<NormalizedRelayUrl>,
    ): Map<String, Any?> {
        val account = ctx.account()
        val note = account.cache.getOrCreateAddressableNote(community.address())
        (community.relayUrls() + sentTo + ctx.outboxRelays()).firstOrNull()?.let { note.addRelay(it) }
        return JoinedListSupport.tryApply(ctx, COMMUNITIES, join = true, { isJoined(it, community) }) { it.communityList.follow(note) }
    }

    suspend fun joined(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(8)
        val extra = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val fresh = JoinedListSupport.refreshForReading(ctx, listOf(COMMUNITIES), extra, timeoutMs)
            val tags = joinedCommunities(ctx.account()).distinctBy { it.address }
            val filters = tags.groupBy { it.address.pubKeyHex }.map { (owner, list) -> Filter(kinds = listOf(CommunityDefinitionEvent.KIND), authors = listOf(owner), tags = mapOf("d" to list.map { it.address.dTag })) }
            if (filters.isNotEmpty()) {
                val relays = tags.mapNotNull { it.relayHint }.toSet() + ctx.outboxRelays() + ctx.bootstrapRelays()
                ctx.drain(relays.associateWith { filters }, timeoutMs)
            }
            val definitions =
                filters
                    .flatMap { ctx.store.query<Event>(it) }
                    .filterIsInstance<CommunityDefinitionEvent>()
                    .groupBy { it.address() }
                    .mapValues { (_, versions) -> versions.maxBy { it.createdAt } }
            Output.emit(
                mapOf(
                    "count" to tags.size,
                    "up_to_date" to fresh,
                    "communities" to
                        tags.map { tag ->
                            definitions[tag.address]?.let { json(it, listOfNotNull(tag.relayHint)) }
                                ?: mapOf("address" to tag.address.toValue(), "name" to null, "owner" to tag.address.pubKeyHex)
                        },
                ),
            )
            0
        }
    }

    suspend fun browse(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val request = ChatChannelCommands.BrowseRequest.parse(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val relays = RawEventSupport.queryTargets(ctx, args)
            if (relays.isEmpty()) return@use RawEventSupport.noRelays()
            val scope = request.scope(ctx) ?: return@use Output.error("no_account", "--following needs an account (amy login)")
            val loader = ChannelDiscoveryLoader(NoteSupport.access(ctx), request.timeoutMs)
            val found: List<AddressableNote> = loader.communities(relays, scope, ChatSupport.hiddenUsers(ctx, request.timeoutMs), request.limit)
            val joined = if (ctx.anonymous) emptySet() else joinedCommunities(ctx.account()).mapTo(HashSet()) { it.address }
            Output.emit(
                mapOf(
                    "queried_relays" to relays.map { it.url },
                    "count" to found.size,
                    "communities" to
                        found.mapNotNull { note ->
                            (note.event as? CommunityDefinitionEvent)?.let { json(it, note.relays) + mapOf("joined" to (note.address in joined)) }
                        },
                ),
            )
            0
        }
    }
}
