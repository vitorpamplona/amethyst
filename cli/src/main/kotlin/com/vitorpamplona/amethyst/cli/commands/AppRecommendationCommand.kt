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
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.amethyst.commons.softwareapps.actions.AppRecommendationTemplates
import com.vitorpamplona.amethyst.commons.softwareapps.matchesAppName
import com.vitorpamplona.amethyst.commons.softwareapps.rankAppHandlers
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip89AppHandlers.PlatformType
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip89AppHandlers.recommendation.AppRecommendationEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy app recommend APP` / `amy app unrecommend APP` — NIP-89 recommendations (one kind 31989 per
 * event kind the app handles) built by commons' [AppRecommendationTemplates] (the app's app pages),
 * sent to your outbox. APP is the naddr1… or `31990:<pubkey>:<d>` of its handler announcement.
 */
object AppRecommendationCommand {
    private const val READ_TIMEOUT_MS = 8_000L

    val USAGE: String =
        """
        |amy app — NIP-89 app handlers and who recommends them
        |
        |  app list [USER] [--relay URL[,URL…]]    the apps USER (default: you) recommends, with the
        |                                          event kinds each is recommended for
        |  app search [TEXT] [--kind K] [--limit N] [--relay URL[,URL…]]
        |                                          announced apps, by name and the kind they open;
        |                                          yours first, then people you follow, then newest
        |  app show APP [--relay URL[,URL…]]       one app: what it opens and its links
        |  app recommend APP [--platform web|ios|android] [--relay URL[,URL…]]
        |  app unrecommend APP [--relay URL[,URL…]]
        |
        |  APP: naddr1… or 31990:<pubkey>:<d>
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "app",
            tail,
            "app <list|search|show|recommend|unrecommend>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "search" to { rest -> search(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "recommend" to { rest -> change(dataDir, rest, add = true) },
                "unrecommend" to { rest -> change(dataDir, rest, add = false) },
            ),
            help = USAGE,
        )

    private suspend fun change(
        dataDir: DataDir,
        rest: Array<String>,
        add: Boolean,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0)?.let { ActionSupport.address(it) } ?: return Output.error("bad_args", "app recommend|unrecommend APP (naddr1… or 31990:<pubkey>:<d>)")
        if (ref.address.kind != AppDefinitionEvent.KIND) return Output.error("bad_args", "APP is a kind ${AppDefinitionEvent.KIND} handler announcement")
        val relays = RawEventSupport.relayFlag(args)
        val platform = if (add) args.flag("platform")?.lowercase() else null
        args.rejectUnknown()
        if (platform != null && PlatformType.entries.none { it.code == platform }) return Output.error("bad_args", "--platform is one of ${PlatformType.entries.joinToString("|") { it.code }}")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val kinds =
                if (add) {
                    val app = ActionSupport.load(ctx, ref, args) as? AppDefinitionEvent ?: return@use Output.error("not_found", "no app at ${ref.address.toValue()}")
                    app.supportedKinds().map { it.toString() }
                } else {
                    ActionSupport
                        .collect<AppRecommendationEvent>(ctx, args, Filter(kinds = listOf(AppRecommendationEvent.KIND), authors = listOf(me)))
                        .filter { rec -> rec.recommendations().any { it.address == ref.address } }
                        .map { it.dTag() }
                        .distinct()
                }
            if (kinds.isEmpty()) return@use Output.error("no_change", if (add) "the app declares no kinds it handles" else "you do not recommend it")
            // One read for all of them, as a read per kind waits for the slowest relay each time. Nothing
            // is written unless every one was found or is sure not to exist, so no list is replaced by the one app being added.
            val mine = Filter(kinds = listOf(AppRecommendationEvent.KIND), authors = listOf(me), tags = mapOf("d" to kinds))
            val outboxKnown = ctx.relaysOf(me) != null || ctx.refreshOwnRelayList()
            val asked = ctx.outboxRelays() + relays
            val answers = ctx.drainResult(asked.associateWith { listOf(mine) }, READ_TIMEOUT_MS)
            val held =
                ctx.store
                    .query<AppRecommendationEvent>(mine)
                    .groupBy { it.dTag() }
                    .mapValues { (_, versions) -> versions.maxBy { it.createdAt } }
            for (kind in kinds) {
                val read = OwnLists.of(held[kind], answers, ctx.dialable(asked), outboxKnown)
                if (read.unsafeToEdit) return@use read.refuse("recommendation of kind $kind handlers")
            }
            val sent = mutableListOf<String>()
            for (kind in kinds) {
                val current = held[kind]
                val createdAt = maxOf(TimeUtils.now(), (current?.createdAt ?: 0) + 1)
                val recommendations = current?.recommendations().orEmpty()
                val template =
                    if (add) {
                        AppRecommendationTemplates.recommend(kind, recommendations, ref.address, ref.relays.firstOrNull(), createdAt, platform ?: PlatformType.ANDROID.code)
                    } else {
                        AppRecommendationTemplates.unrecommend(kind, recommendations, ref.address, createdAt)
                    } ?: continue
                val signed = ctx.signer.sign(template)
                val ack = ctx.publish(signed, relays.ifEmpty { ctx.outboxRelays() })
                RawEventSupport.publishGuard(ack, signed.id)?.let { return@use it }
                sent.add(signed.id)
            }
            if (sent.isEmpty()) return@use Output.error("no_change", if (add) "already recommended" else "you do not recommend it")
            Output.emit(mapOf("app" to ref.address.toValue(), "kinds" to kinds, "event_ids" to sent))
            0
        }
    }

    /** An app as amy lists it, from its announcement. */
    internal fun row(app: AppDefinitionEvent): Map<String, Any?> {
        val about = app.appMetaData()
        return mapOf(
            "app" to app.address().toValue(),
            "naddr" to NAddress.createOrNull(app.kind, app.pubKey, app.dTag(), emptyList<NormalizedRelayUrl>()),
            "name" to about?.anyName(),
            "about" to about?.about,
            "author" to app.pubKey,
            "kinds" to app.supportedKinds(),
            "created_at" to app.createdAt,
        )
    }

    /** The announcements at [addresses] the relays or the store hold. */
    internal suspend fun definitions(
        ctx: Context,
        args: Args,
        addresses: Collection<Address>,
    ): Map<Address, AppDefinitionEvent> {
        if (addresses.isEmpty()) return emptyMap()
        val filter =
            Filter(
                kinds = listOf(AppDefinitionEvent.KIND),
                authors = addresses.map { it.pubKeyHex }.distinct(),
                tags = mapOf("d" to addresses.map { it.dTag }.distinct()),
            )
        return ActionSupport
            .collect<AppDefinitionEvent>(ctx, args, filter)
            .groupBy { it.address() }
            .mapValues { (_, versions) -> versions.maxBy { it.createdAt } }
    }

    private suspend fun recommendationsOf(
        ctx: Context,
        args: Args,
        user: HexKey,
    ): List<AppRecommendationEvent> =
        ActionSupport
            .collect<AppRecommendationEvent>(
                ctx,
                args,
                Filter(kinds = listOf(AppRecommendationEvent.KIND), authors = listOf(user)),
                ctx
                    .relaysOf(user)
                    ?.dialableWriteRelays()
                    .orEmpty()
                    .toSet(),
            ).groupBy { it.dTag() }
            .map { (_, versions) -> versions.maxBy { it.createdAt } }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val who = args.positionalOrNull(0)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return (if (who == null) Context.open(dataDir) else Context.openOrAnonymous(dataDir)).use { ctx ->
            ctx.prepare()
            val user = who?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val byApp = LinkedHashMap<Address, MutableList<Pair<String, String?>>>()
            recommendationsOf(ctx, args, user).sortedByDescending { it.createdAt }.forEach { event ->
                event.recommendations().forEach { byApp.getOrPut(it.address) { mutableListOf() }.add(event.dTag() to it.platform) }
            }
            val apps = definitions(ctx, args, byApp.keys)
            val rows =
                byApp.map { (address, uses) ->
                    mapOf(
                        "app" to address.toValue(),
                        "name" to apps[address]?.appMetaData()?.anyName(),
                        "about" to apps[address]?.appMetaData()?.about,
                        "for_kinds" to uses.mapNotNull { it.first.toIntOrNull() }.distinct(),
                        "platforms" to uses.mapNotNull { it.second }.distinct(),
                    )
                }
            Output.emit(mapOf("user" to user, "apps" to rows, "count" to rows.size))
            0
        }
    }

    private suspend fun search(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val text = args.positionalOrNull(0).orEmpty()
        val kind = args.kindFlag()
        val limit = args.intFlag("limit", 50, min = 1)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val filter = Filter(kinds = listOf(AppDefinitionEvent.KIND), tags = kind?.let { mapOf("k" to listOf(it.toString())) }, limit = 500)
            val apps =
                ActionSupport
                    .collect<AppDefinitionEvent>(ctx, args, filter)
                    .groupBy { it.address() }
                    .map { (_, versions) -> versions.maxBy { it.createdAt } }
                    .filter { it.matchesAppName(text) }
            val mine = if (ctx.anonymous) emptySet() else recommendationsOf(ctx, args, ctx.identity.pubKeyHex).flatMap { it.recommendations() }.mapTo(HashSet()) { it.address }
            val follows =
                if (ctx.anonymous) {
                    emptySet()
                } else {
                    (ctx.latestReplaceable(ctx.identity.pubKeyHex, ContactListEvent.KIND) as? ContactListEvent)?.verifiedFollowKeySet().orEmpty()
                }
            val rows = apps.rankAppHandlers(mine, follows) { it }.take(limit).map { row(it) + ("recommended" to (it.address() in mine)) }
            Output.emit(mapOf("apps" to rows, "count" to rows.size))
            0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positionalOrNull(0)?.let { ActionSupport.address(it) }?.takeIf { it.address.kind == AppDefinitionEvent.KIND } ?: return Output.error("bad_args", "app show APP (naddr1… or 31990:<pubkey>:<d>)")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val app = ActionSupport.load(ctx, ref, args) as? AppDefinitionEvent ?: return@use Output.error("not_found", "no app at ${ref.address.toValue()}")
            val about = app.appMetaData()
            Output.emit(
                row(app) +
                    mapOf(
                        "event_id" to app.id,
                        "website" to about?.website,
                        "picture" to (about?.picture ?: about?.image),
                        "nip05" to about?.nip05,
                        "lud16" to about?.lud16,
                        "categories" to app.categories(),
                        "nips" to app.supportedNips(),
                        "links" to app.platformLinks().map { mapOf("platform" to it.platform, "url" to it.uri, "entity" to it.entityType) },
                    ),
            )
            0
        }
    }
}
