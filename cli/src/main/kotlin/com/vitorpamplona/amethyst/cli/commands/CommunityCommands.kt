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
import com.vitorpamplona.amethyst.commons.communities.actions.CommunityTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.CommunityLoader
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.ModeratorTag
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.RelayTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesEvent
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.KindRuleTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.PubkeyRuleTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.WotTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy community …` — NIP-72 moderated communities, built by commons' [CommunityTemplates] (what
 * `Account.sendCommunityDefinition`, `sendCommunityRules` and `approveCommunityPost` publish in the
 * app) and sent where the app sends them. This object writes; reading, joining and finding
 * communities is in [CommunityReadCommands].
 */
object CommunityCommands {
    val USAGE: String =
        """
        |amy community — NIP-72 moderated communities
        |
        |  community show COMMUNITY                 name, description, guidelines, owner, moderators,
        |                                           relays, rules (34551) and whether you joined
        |  community feed COMMUNITY [--limit N]     the approved posts, newest first
        |  community queue COMMUNITY [--limit N]    posts waiting for a moderator, newest first
        |      [--include-hidden]                    also what you mute
        |      [--hide-violations | --include-violations]   without, or with, posts that break the
        |                                           rules (default: your app setting, off at first)
        |  community browse [--following | --hashtag T] [--limit N]   communities, most active first
        |  community join | leave COMMUNITY         your communities (kind 10004), privately
        |  community joined                         the communities you joined
        |
        |  community post COMMUNITY TEXT [note flags] [--force]   post to it (kind 1111), as `notes
        |                                           reply` posts; refused when it breaks the rules,
        |                                           unless --force
        |  community approve COMMUNITY EVENT        a moderator approves a post (4550)
        |  community define --d ID [--name N] [--description D] [--image URL] [--rules R]
        |      [--moderators USER,USER] [--community-relays URL[#author|#requests|#approvals],URL]
        |      [--no-join]                          define one (34550; needs --name; you join it), or
        |                                           edit yours: what you leave out stays as it is and
        |                                           an empty value clears it
        |  community rules COMMUNITY                the machine-readable rules (34551), or write them:
        |      [--kind K[:MAXBYTES[:PERDAY]],…] [--ban USER,…] [--allow USER,…]
        |      [--wot USER:DEPTH,…] [--max-size BYTES]   what you leave out stays; empty clears it
        |
        |COMMUNITY is an naddr1…, 34550:<pubkey>:<d> or the d of one of yours; EVENT a note/nevent/hex
        |id, or an naddr/coordinate. --relay URL[,URL] replaces where define, rules and approve are sent
        |and is where the others look.
        """.trimMargin()

    const val EXPECTED = "COMMUNITY is an naddr1…, 34550:<pubkey>:<d> or your community's d"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "community",
            tail,
            "community <show|feed|queue|browse|join|leave|joined|post|approve|define|rules>",
            mapOf(
                "show" to { rest -> CommunityReadCommands.show(dataDir, rest) },
                "feed" to { rest -> CommunityReadCommands.posts(dataDir, rest, queue = false) },
                "queue" to { rest -> CommunityReadCommands.posts(dataDir, rest, queue = true) },
                "browse" to { rest -> CommunityReadCommands.browse(dataDir, rest) },
                "join" to { rest -> CommunityReadCommands.membership(dataDir, rest, join = true) },
                "leave" to { rest -> CommunityReadCommands.membership(dataDir, rest, join = false) },
                "joined" to { rest -> CommunityReadCommands.joined(dataDir, rest) },
                "post" to { rest -> post(dataDir, rest) },
                "approve" to { rest -> approve(dataDir, rest) },
                "define" to { rest -> define(dataDir, rest) },
                "rules" to { rest -> rules(dataDir, rest) },
            ),
            help = USAGE,
        )

    /** A community found by its reference, with the relays that reference and `--relay` name. */
    class Found(
        val event: CommunityDefinitionEvent,
        val seenOn: Set<NormalizedRelayUrl>,
    )

    /** The community [input] names; `bad_args` when it names none, `not_found` when no relay has it. */
    suspend fun find(
        ctx: Context,
        args: Args,
        input: String,
    ): Found {
        val ref = requireNotNull(RawEventSupport.resolveAddress(input, CommunityDefinitionEvent.KIND, ctx.identity.pubKeyHex)) { EXPECTED }
        val event = ActionSupport.load(ctx, ref, args) as? CommunityDefinitionEvent ?: throw CliFailure("not_found", "no community at ${ref.address.toValue()}")
        return Found(event, ref.relays + RawEventSupport.relayFlag(args))
    }

    private fun list(value: String) = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** One `--community-relays` entry: a relay URL, with the NIP-72 marker of what it is for after a `#`. */
    private fun parseCommunityRelay(entry: String): RelayTag {
        val hash = entry.lastIndexOf('#')
        val marker = if (hash >= 0) entry.substring(hash + 1) else null
        require(marker == null || marker in RELAY_MARKERS) { "--community-relays: '$marker' is not one of ${RELAY_MARKERS.joinToString(", ")}" }
        val url = if (hash >= 0) entry.substring(0, hash) else entry
        val relay = RelayUrlNormalizer.normalizeOrNull(url) ?: throw IllegalArgumentException("--community-relays: invalid relay url: $url")
        return RelayTag(relay, marker)
    }

    private suspend fun define(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val dTag = args.flag("d")?.trim()?.ifBlank { null } ?: return Output.error("bad_args", "community define needs --d")
        val name = args.flag("name")?.trim()
        if (name != null && name.isEmpty()) return Output.error("bad_args", "a community needs a name")
        val description = args.flag("description")
        val image = args.flag("image")
        val rules = args.flag("rules")
        val moderatorsArg = args.flag("moderators")?.let(::list)
        val relays = args.flag("community-relays")?.let { list(it).map(::parseCommunityRelay) }
        val noJoin = args.bool("no-join")
        val override = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // A definition replaces the whole previous one: edit the one the relays hold, never blind.
            val current = ActionSupport.latestAddressable(ctx, args, CommunityDefinitionEvent.KIND, ctx.identity.pubKeyHex, dTag) as? CommunityDefinitionEvent
            if (current == null && name == null) return@use Output.error("bad_args", "you have no community '$dTag': a new one needs --name")
            val listed = current?.moderators().orEmpty().associateBy { it.pubKey }
            val moderators = moderatorsArg?.map { user -> ctx.requireUserHex(user).let { listed[it] ?: ModeratorTag(it, null, "moderator") } }
            val template =
                if (current == null) {
                    CommunityTemplates.definition(name.orEmpty(), description.orEmpty(), moderators.orEmpty(), image, rules, relays, dTag)
                } else {
                    CommunityTemplates.editDefinition(current, name, description, moderators, image, rules, relays)
                }
            val signed = ctx.signer.sign(template)
            ActionSupport.sendLikeTheApp(ctx, signed, override, mapOf("address" to signed.address().toValue(), "created" to (current == null)) + CommunityReadCommands.definitionFields(signed)) {
                // As the app: whoever makes a community is in it.
                if (current != null || noJoin) emptyMap() else CommunityReadCommands.joinCreated(ctx, signed, override)
            }
        }
    }

    private suspend fun rules(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val communityArg = args.positional(0, "community")
        val kinds = args.flag("kind")?.let { list(it).map(::parseKindRule) }
        val bans = args.flag("ban")?.let(::list)
        val allows = args.flag("allow")?.let(::list)
        val wot = args.flag("wot")?.let { list(it).map(::parseWot) }
        val maxSizeArg = args.flag("max-size")?.trim()
        val maxSize = maxSizeArg?.ifEmpty { null }?.let { raw -> raw.toIntOrNull()?.takeIf { it > 0 } ?: return Output.error("bad_args", "--max-size is a number of bytes, not '$raw'") }
        val override = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val writing = kinds != null || bans != null || allows != null || wot != null || maxSizeArg != null

        if (!writing) {
            return Context.openOrAnonymous(dataDir).use { ctx ->
                ctx.prepare()
                val found = find(ctx, args, communityArg)
                val current = CommunityLoader(NoteSupport.access(ctx), timeoutMs).rules(found.event, found.seenOn)
                Output.emit(mapOf("community" to found.event.addressTag(), "rules" to current?.let(::rulesJson)))
                0
            }
        }
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val found = find(ctx, args, communityArg)
            val community = found.event
            val me = ctx.identity.pubKeyHex
            if (me !in community.moderatorKeys()) return@use Output.error("not_moderator", "only the community's owner and moderators can write its rules")
            // Ours first, which fails when no relay answers; then the newest by anyone who may write them.
            val mine = Filter(kinds = listOf(CommunityRulesEvent.KIND), tags = mapOf("a" to listOf(community.addressTag())))
            val where = found.seenOn + community.relayUrls()
            ActionSupport.newestOwn(ctx, mine, where, timeoutMs)
            val current = CommunityLoader(NoteSupport.access(ctx), timeoutMs).rules(community, found.seenOn)

            val kindRules = kinds ?: current?.kindRules().orEmpty()
            // The validator refuses every kind the rules don't name.
            if (kindRules.isEmpty()) return@use Output.error("bad_args", "rules name the kinds people may post: pass --kind (1111 is a community post)")

            suspend fun people(
                users: List<String>?,
                policy: PubkeyRuleTag.Policy,
            ): List<PubkeyRuleTag> {
                val kept = current?.pubkeyRules().orEmpty().filter { it.policy == policy }
                if (users == null) return kept
                return users.map { user -> ctx.requireUserHex(user).let { hex -> kept.firstOrNull { it.pubkey == hex } ?: PubkeyRuleTag(hex, policy, null) } }
            }
            val template =
                CommunityTemplates.rules(
                    owner = community.pubKey,
                    communityDTag = community.dTag(),
                    kindRules = kindRules,
                    pubkeyRules = people(allows, PubkeyRuleTag.Policy.ALLOW) + people(bans, PubkeyRuleTag.Policy.DENY),
                    wotGates = wot?.map { (user, depth) -> WotTag(ctx.requireUserHex(user), depth) } ?: current?.wotGates().orEmpty(),
                    maxEventSize = if (maxSizeArg != null) maxSize else current?.maxEventSize(),
                    minRulesCreatedAt = current?.minRulesCreatedAt(),
                    previous = current,
                    createdAt = TimeUtils.nextCreatedAt(current?.createdAt ?: 0L),
                )
            val signed = ctx.signer.sign(template)
            ActionSupport.sendLikeTheApp(ctx, signed, override, mapOf("community" to community.addressTag(), "rules" to rulesJson(signed)), alsoTo = where)
        }
    }

    private fun parseKindRule(entry: String): KindRuleTag {
        val parts = entry.split(':')
        val numbers = parts.map { it.trim().ifEmpty { null }?.let { n -> n.toIntOrNull() ?: throw IllegalArgumentException("--kind expects K[:MAXBYTES[:PERDAY]], got '$entry'") } }
        val kind = numbers[0]
        require(kind != null && parts.size <= 3) { "--kind expects K[:MAXBYTES[:PERDAY]], got '$entry'" }
        return KindRuleTag(kind, numbers.getOrNull(1), numbers.getOrNull(2))
    }

    private fun parseWot(entry: String): Pair<String, Int> {
        val colon = entry.lastIndexOf(':')
        val depth = entry.substring(colon + 1).toIntOrNull()
        require(colon > 0 && depth != null && depth > 0) { "--wot expects USER:DEPTH, got '$entry'" }
        return entry.substring(0, colon) to depth
    }

    fun rulesJson(rules: CommunityRulesEvent): Map<String, Any?> =
        mapOf(
            "event_id" to rules.id,
            "author" to rules.pubKey,
            "created_at" to rules.createdAt,
            "kinds" to rules.kindRules().map { mapOf("kind" to it.kind, "max_bytes" to it.maxBytes, "max_per_author_per_day" to it.maxPerAuthorPerDay) },
            "banned" to rules.pubkeyRules().filter { it.policy == PubkeyRuleTag.Policy.DENY }.map { it.pubkey },
            "allowed" to rules.pubkeyRules().filter { it.policy == PubkeyRuleTag.Policy.ALLOW }.map { it.pubkey },
            "wot" to rules.wotGates().map { mapOf("root" to it.rootPubkey, "depth" to it.depth) },
            "max_event_size" to rules.maxEventSize(),
        )

    /** `community post`: the rules the composer checks, then the community's reply path (`notes reply`). */
    private suspend fun post(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val communityArg = args.positional(0, "community")
        val text = args.positional(1, "text")
        if (text.isBlank()) return Output.error("bad_args", "post text must not be blank")
        val force = args.bool("force")
        NotePostFlags.parse(args, allowPoll = false)
        args.bool("refresh")
        val timeoutMs = args.timeoutMs(8)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)

        val naddr =
            Context.open(dataDir).use { ctx ->
                ctx.prepare()
                val found = find(ctx, args, communityArg)
                val rules = CommunityLoader(NoteSupport.access(ctx), timeoutMs).rules(found.event, found.seenOn)
                val violation = rules?.let { CommunityTemplates.postViolation(it, ctx.identity.pubKeyHex, text) }
                if (violation != null && !force) {
                    return Output.error("rules_violation", "this post breaks the community's rules: $violation; --force posts it anyway, and relays or readers may drop it")
                }
                CommunityReadCommands.naddr(found.event, found.seenOn)
            }
        val at = rest.indexOf(communityArg)
        val forwarded = rest.toMutableList().also { it[at] = naddr }.filterNot { it == "--force" || it.startsWith("--force=") }
        return NoteActionCommands.reply(dataDir, forwarded.toTypedArray())
    }

    private suspend fun approve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val communityArg = args.positional(0, "community")
        val postArg = args.positional(1, "event")
        val override = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        val address = ActionSupport.address(postArg)
        val postId = GitSupport.resolveEventId(postArg)
        if (address == null && postId == null) return Output.error("bad_args", "EVENT is a note/nevent/64-hex id, or an naddr/coordinate")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val found = find(ctx, args, communityArg)
            val community = found.event
            if (ctx.identity.pubKeyHex !in community.moderatorKeys()) return@use Output.error("bad_args", "you are not a moderator of this community")
            val post = findPost(ctx, args, postArg, address, postId, community, found.seenOn) ?: return@use Output.error("not_found", "no event $postArg")
            val inbox = ActionSupport.inboxesOf(ctx, args, listOf(post.pubKey))
            val targets = override.ifEmpty { CommunityTemplates.approvalRelays(ctx.outboxRelays(), community, found.seenOn, inbox) }
            val signed = ctx.signer.sign(CommunityTemplates.approval(ActionSupport.hinted(ctx, post), ActionSupport.hinted(ctx, community)))
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("kind" to signed.kind, "community" to community.addressTag(), "post" to post.id))
        }
    }

    /** The post to approve: from the community's own relays, where its posts are, or as any event is found. */
    private suspend fun findPost(
        ctx: Context,
        args: Args,
        input: String,
        address: RawEventSupport.AddressRef?,
        id: String?,
        community: CommunityDefinitionEvent,
        seenOn: Set<NormalizedRelayUrl>,
    ): Event? {
        val filter =
            if (address != null) {
                Filter(kinds = listOf(address.address.kind), authors = listOf(address.address.pubKeyHex), tags = mapOf("d" to listOf(address.address.dTag)), limit = 1)
            } else {
                Filter(ids = listOfNotNull(id))
            }
        val relays = community.relayUrls().toSet() + seenOn + address?.relays.orEmpty()
        if (relays.isNotEmpty() && (address != null || ctx.store.query<Event>(filter).isEmpty())) ctx.drain(relays.associateWith { listOf(filter) })
        return ctx.store.query<Event>(filter).maxByOrNull { it.createdAt } ?: ActionSupport.event(ctx, args, input)
    }

    private val RELAY_MARKERS = listOf(RelayTag.MARKER_AUTHOR, RelayTag.MARKER_REQUESTS, RelayTag.MARKER_APPROVALS)
}
