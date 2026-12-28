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
import com.vitorpamplona.amethyst.cli.commands.lists.ListSupport
import com.vitorpamplona.amethyst.commons.badges.actions.BadgeTemplates
import com.vitorpamplona.amethyst.commons.badges.actions.ProfileBadges
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip58Badges.accepted.AcceptedBadgeSetEvent
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent
import com.vitorpamplona.quartz.nip58Badges.definition.tags.ThumbTag
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag

/**
 * `amy badge …` — NIP-58 badges, built by commons' [BadgeTemplates] (what `Account.sendBadgeDefinition`,
 * `sendBadgeAward`, `addAcceptedBadge` and `removeAcceptedBadge` publish in the app) and read by its
 * [ProfileBadges], sent where the app sends them.
 */
object BadgeCommands {
    /** The `d` of the legacy (kind 30008) list of accepted badges; other sets of that kind are not it. */
    private const val LEGACY_LIST = "profile_badges"

    val USAGE: String =
        """
        |amy badge — NIP-58 badges
        |
        |  badge define --id ID [--name N] [--image URL [--dim WxH]] [--thumb URL] [--description D]
        |                                            a badge definition (30009)
        |  badge edit DEFINITION [--name N] [--image URL [--dim WxH]] [--thumb URL] [--description D]
        |                                            change one of yours; an empty value clears a field
        |  badge delete DEFINITION --yes
        |  badge award DEFINITION USER[,USER]        award it (kind 8) to npubs / hex keys
        |  badge received                            the awards given to you, and which you accepted
        |  badge accept AWARD                        show an award on your profile (profile badges)
        |  badge unaccept AWARD                      take it off
        |  badge list [USER] [--worn]                the badges USER defined; --worn: those on their profile
        |  badge show DEFINITION                     a badge and who has it
        |
        |DEFINITION is an naddr1…, 30009:<pubkey>:<id> or the id of one of yours; AWARD a note/nevent/hex id.
        |Every verb takes --relay URL[,URL] and --timeout SECS (default 8).
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "badge",
            tail,
            "badge <define|edit|delete|award|received|accept|unaccept|list|show>",
            mapOf(
                "define" to { rest -> define(dataDir, rest) },
                "edit" to { rest -> edit(dataDir, rest) },
                "delete" to { rest -> delete(dataDir, rest) },
                "award" to { rest -> award(dataDir, rest) },
                "received" to { rest -> received(dataDir, rest) },
                "accept" to { rest -> accept(dataDir, rest, accept = true) },
                "unaccept" to { rest -> accept(dataDir, rest, accept = false) },
                "list" to { rest -> list(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
            ),
            help = USAGE,
        )

    /** `--dim WxH`, the size of `--image`. */
    private fun dimensions(
        args: Args,
        image: String?,
    ): DimensionTag? {
        val raw = args.flag("dim") ?: return null
        require(!image.isNullOrBlank()) { "--dim is the size of --image" }
        return requireNotNull(DimensionTag.parse(raw)) { "--dim is WxH, like 1024x1024" }
    }

    private suspend fun define(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val id = args.flag("id")?.trim()?.ifBlank { null } ?: return Output.error("bad_args", "badge define needs --id")
        val image = args.flag("image")
        val thumbs =
            listOfNotNull(
                args
                    .flag("thumb")
                    ?.trim()
                    ?.ifBlank { null }
                    ?.let { ThumbTag(it) },
            )
        val template = BadgeTemplates.definition(id, args.flag("name"), image, dimensions(args, image), args.flag("description"), thumbs)
        val relays = RawEventSupport.relayFlag(args)
        val _ = args.timeoutMs(8)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(ctx, signed, relays.ifEmpty { ctx.outboxRelays() }, mapOf("kind" to signed.kind, "address" to signed.address().toValue()))
        }
    }

    private fun resolve(
        ctx: Context,
        ref: String,
    ): RawEventSupport.AddressRef =
        RawEventSupport.resolveAddress(ref, BadgeDefinitionEvent.KIND, ctx.identity.pubKeyHex)
            ?: throw IllegalArgumentException("DEFINITION is an naddr1…, 30009:<pubkey>:<id> or your badge's id")

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "DEFINITION")
        val name = args.flag("name")
        val image = args.flag("image")
        val dimensions = dimensions(args, image)
        val description = args.flag("description")
        val thumb = args.flag("thumb")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(name != null || image != null || description != null || thumb != null) { "badge edit needs --name, --image, --thumb or --description" }
        return ListSupport.editing(dataDir) { ctx ->
            val current = ownDefinition(ctx, args, ref, timeoutMs)
            val thumbs = thumb?.let { url -> listOfNotNull(url.trim().ifBlank { null }?.let { ThumbTag(it) }) }
            val signed = ctx.signer.sign(BadgeTemplates.edit(current, name, image, dimensions, description, thumbs))
            RawEventSupport.publishAndEmit(ctx, signed, relays.ifEmpty { ctx.outboxRelays() }, mapOf("kind" to signed.kind, "based_on" to current.id) + definitionFields(signed))
        }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "DEFINITION")
        val yes = args.bool("yes")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (!yes) return Output.error("bad_args", "badge delete takes the badge from everyone who has it; pass --yes")
        return ListSupport.editing(dataDir) { ctx ->
            val current = ownDefinition(ctx, args, ref, timeoutMs)
            ListSupport.delete(ctx, current, relays) { mapOf("address" to current.address().toValue(), "deleted_event_id" to current.id) }
        }
    }

    private suspend fun ownDefinition(
        ctx: Context,
        args: Args,
        ref: String,
        timeoutMs: Long,
    ): BadgeDefinitionEvent {
        val address = resolve(ctx, ref).address
        require(address.pubKeyHex == ctx.identity.pubKeyHex) { "${address.toValue()} is not yours" }
        return ListSupport.ownSet(ctx, args, address.kind, address.dTag, timeoutMs) as? BadgeDefinitionEvent
            ?: throw ListSupport.notFound("you have no badge $ref")
    }

    private suspend fun award(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val definitionArg = args.positional(0, "definition")
        val usersArg = args.positional(1, "users")
        val relays = RawEventSupport.relayFlag(args)
        val _ = args.timeoutMs(8)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val ref = resolve(ctx, definitionArg)
            val definition = ActionSupport.load(ctx, ref, args) as? BadgeDefinitionEvent ?: return@use Output.error("not_found", "no badge definition at ${ref.address.toValue()}")
            val awardees =
                usersArg
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .map { PTag(ctx.requireUserHex(it)) }
            val template = BadgeTemplates.award(definition, awardees) ?: return@use Output.error("bad_args", "no one to award")
            val targets = relays.ifEmpty { BadgeTemplates.awardRelays(ctx.outboxRelays(), ActionSupport.inboxesOf(ctx, args, awardees.map { it.pubKey })) }
            val signed = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "badge" to ref.address.toValue(), "awardees" to awardees.map { it.pubKey }))
        }
    }

    private suspend fun accept(
        dataDir: DataDir,
        rest: Array<String>,
        accept: Boolean,
    ): Int {
        val args = Args(rest)
        val awardRef = args.positional(0, "award")
        val awardId = GitSupport.resolveEventId(awardRef) ?: return Output.error("bad_args", "AWARD is a note/nevent/64-hex id")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.editing(dataDir) { ctx ->
            val me = ctx.identity.pubKeyHex
            // The current list: the profile badges event, else the legacy accepted-badge set, as the app reads it.
            val profileRead = OwnLists.read<ProfileBadgesEvent>(ctx, ProfileBadgesEvent.KIND, timeoutMs, relays = relays)
            val profile = profileRead.latest
            // The profile event wins when there is one, so the legacy set is only read without it.
            val legacyRead = if (profile == null) OwnLists.read<AcceptedBadgeSetEvent>(ctx, AcceptedBadgeSetEvent.KIND, timeoutMs, dTag = LEGACY_LIST, relays = relays) else null
            val legacy = legacyRead?.latest
            listOfNotNull(profileRead, legacyRead).firstOrNull { !it.served || (legacy == null && it.unknown) }?.let { return@editing it.refuse("list of accepted badges") }
            val current = ProfileBadges.acceptedTags(profile, legacy)
            val latest = maxOf(profile?.createdAt ?: 0L, legacy?.createdAt ?: 0L)
            val template =
                if (accept) {
                    val award = awardById(ctx, awardId, awardRef, relays, timeoutMs) ?: return@editing Output.error("not_found", "no badge award $awardRef")
                    if (me !in award.awardeeIds()) return@editing Output.error("bad_args", "that award is not to you")
                    val address = definitionOf(award) ?: return@editing Output.error("bad_args", "the award names no badge")
                    val definition = definitions(ctx, listOf(address), relays, timeoutMs)[address] ?: return@editing Output.error("not_found", "no badge definition for that award")
                    BadgeTemplates.accept(current, award, definition, latest)
                } else {
                    BadgeTemplates.unaccept(current, awardId, latest)
                } ?: return@editing Output.error("no_change", if (accept) "already on your profile" else "not on your profile")
            val targets = relays.ifEmpty { ctx.outboxRelays() }
            if (targets.isEmpty()) return@editing RawEventSupport.noRelays()
            val signed = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "badges" to signed.acceptedBadges().size, "changed" to true))
        }
    }

    private fun profileFilter(user: HexKey) = Filter(kinds = listOf(ProfileBadgesEvent.KIND, AcceptedBadgeSetEvent.KIND), authors = listOf(user))

    /** [user]'s profile badges as stored: the 10008 and the 30008 that held them before it. */
    private suspend fun profileOf(
        ctx: Context,
        user: HexKey,
    ): Pair<ProfileBadgesEvent?, AcceptedBadgeSetEvent?> {
        val lists = ctx.store.query<Event>(profileFilter(user))
        return lists.filterIsInstance<ProfileBadgesEvent>().maxByOrNull { it.createdAt } to
            lists.filterIsInstance<AcceptedBadgeSetEvent>().filter { it.isLegacyProfileBadges() }.maxByOrNull { it.createdAt }
    }

    /** An award is sent to the awardee's inbox and the issuer's outbox: ours, and the relays an nevent names. */
    private suspend fun awardById(
        ctx: Context,
        id: HexKey,
        ref: String,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): BadgeAwardEvent? {
        val filter = Filter(ids = listOf(id), limit = 1)
        ctx.store
            .query<Event>(filter)
            .firstOrNull()
            ?.let { return it as? BadgeAwardEvent }
        PrivateNotes.refuseToAsk(ctx, id)
        val parsed = EventRef.parse(ref)
        val issuer = parsed.author?.let { ctx.readRelaysOf(it) }.orEmpty()
        ctx.drain((ctx.inboxRelays() + ctx.outboxRelays() + relays + ctx.dialable(parsed.hints) + issuer).associateWith { listOf(filter) }, timeoutMs)
        return ctx.store.query<Event>(filter).firstOrNull() as? BadgeAwardEvent
    }

    private fun definitionOf(award: BadgeAwardEvent): Address? = award.awardDefinition().firstOrNull { it.kind == BadgeDefinitionEvent.KIND }

    /** The definitions at [addresses], each from its issuer's own relays: an awardee's hold none. */
    private suspend fun definitions(
        ctx: Context,
        addresses: Collection<Address>,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Map<Address, BadgeDefinitionEvent> {
        if (addresses.isEmpty()) return emptyMap()
        val wanted = addresses.toSet()
        val filters = wanted.groupBy { it.pubKeyHex }.mapValues { (issuer, badges) -> Filter(kinds = listOf(BadgeDefinitionEvent.KIND), authors = listOf(issuer), tags = mapOf("d" to badges.map { it.dTag })) }
        val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
        notes.addUsers(filters.keys, fetchMissing = true)
        val perRelay = HashMap<NormalizedRelayUrl, MutableList<Filter>>()
        filters.forEach { (issuer, filter) ->
            val theirs = ctx.dialable(notes.user(issuer).outboxRelays().orEmpty())
            (ctx.outboxRelays() + theirs + relays).forEach { perRelay.getOrPut(it) { mutableListOf() }.add(filter) }
        }
        ctx.drain(perRelay, timeoutMs)
        return filters.values
            .flatMap { ctx.store.query<BadgeDefinitionEvent>(it) }
            .filter { it.address() in wanted }
            .groupBy { it.address() }
            .mapValues { (_, versions) -> versions.maxBy { it.createdAt } }
    }

    private fun definitionFields(definition: BadgeDefinitionEvent): Map<String, Any?> =
        mapOf(
            "address" to definition.address().toValue(),
            "naddr" to ListSupport.naddr(definition.address()),
            "id" to definition.dTag(),
            "issuer" to definition.pubKey,
            "name" to definition.name(),
            "description" to definition.description(),
            "image" to definition.image(),
            "dim" to definition.imageWithDimensions()?.dimensions?.toString(),
            "thumbs" to definition.thumbs().map { it.url },
            "definition_event_id" to definition.id,
            "defined_at" to definition.createdAt,
        )

    /** A badge as an award names it: what its definition says, or only the address when none was found. */
    private fun badgeFields(
        address: Address?,
        definition: BadgeDefinitionEvent?,
    ): Map<String, Any?> = definition?.let { definitionFields(it) } ?: mapOf("address" to address?.toValue(), "issuer" to address?.pubKeyHex, "name" to null)

    private suspend fun received(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val me = ctx.identity.pubKeyHex
            val awardsToMe = Filter(kinds = listOf(BadgeAwardEvent.KIND), tags = mapOf("p" to listOf(me)))
            val served = ctx.drainResult((ctx.inboxRelays() + ctx.outboxRelays() + relays).associateWith { listOf(awardsToMe, profileFilter(me)) }, timeoutMs).anyRelayServed
            val awards = ctx.store.query<BadgeAwardEvent>(awardsToMe)
            if (awards.isEmpty() && !served) return@reading Output.error("no_relay_served", "no relay answered and nothing is stored here")
            val (profile, legacy) = profileOf(ctx, me)
            val accepted = ProfileBadges.acceptedAwardIds(profile, legacy)
            val badges = definitions(ctx, awards.mapNotNull { definitionOf(it) }, relays, timeoutMs)
            val rows =
                ProfileBadges.received(awards, me, accepted).map { award ->
                    val address = definitionOf(award)
                    mapOf("award_id" to award.id, "accepted" to (award.id in accepted), "awarded_at" to award.createdAt) + badgeFields(address, badges[address])
                }
            Output.emit(mapOf("pubkey" to me, "count" to rows.size, "accepted_count" to rows.count { it["accepted"] == true }, "awards" to rows))
            0
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val userArg = args.positionalOrNull(0)
        val worn = args.bool("worn")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val user = userArg?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val rows =
                if (worn) {
                    ListSupport.read(ctx, user, listOf(ProfileBadgesEvent.KIND, AcceptedBadgeSetEvent.KIND), relays, timeoutMs)
                    val (profile, legacy) = profileOf(ctx, user)
                    val accepted = ProfileBadges.accepted(profile, legacy)
                    val badges = definitions(ctx, accepted.map { Address(it.badgeDefinition.kind, it.badgeDefinition.pubKeyHex, it.badgeDefinition.dTag) }, relays, timeoutMs)
                    accepted.map {
                        val address = Address(it.badgeDefinition.kind, it.badgeDefinition.pubKeyHex, it.badgeDefinition.dTag)
                        mapOf("award_id" to it.badgeAward.eventId) + badgeFields(address, badges[address])
                    }
                } else {
                    ListSupport
                        .read(ctx, user, listOf(BadgeDefinitionEvent.KIND), relays, timeoutMs)
                        .filterIsInstance<BadgeDefinitionEvent>()
                        .sortedByDescending { it.createdAt }
                        .map { definitionFields(it) }
                }
            Output.emit(mapOf("pubkey" to user, "worn" to worn, "count" to rows.size, "badges" to rows))
            0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "DEFINITION")
        val relays = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val named = resolve(ctx, ref)
            val address = named.address
            val definition = ListSupport.read(ctx, address.pubKeyHex, listOf(address.kind), named.relays + relays, timeoutMs, address.dTag).firstOrNull() as? BadgeDefinitionEvent ?: return@reading Output.error("not_found", "no badge definition at ${address.toValue()}")
            // Only the issuer's own awards count: anyone can sign one that names this badge.
            val awardsOfIt = Filter(kinds = listOf(BadgeAwardEvent.KIND), authors = listOf(address.pubKeyHex), tags = mapOf("a" to listOf(address.toValue())))
            ctx.drain((ctx.readRelaysOf(address.pubKeyHex) + named.relays + relays).associateWith { listOf(awardsOfIt) }, timeoutMs)
            val awards = ctx.store.query<BadgeAwardEvent>(awardsOfIt).sortedByDescending { it.createdAt }
            Output.emit(
                definitionFields(definition) +
                    mapOf(
                        "mine" to (address.pubKeyHex == ctx.identity.pubKeyHex),
                        "awardee_count" to awards.flatMapTo(HashSet()) { it.awardeeIds() }.size,
                        "awards" to awards.map { mapOf("award_id" to it.id, "awarded_at" to it.createdAt, "awardees" to it.awardeeIds()) },
                    ),
            )
            0
        }
    }
}
