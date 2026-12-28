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
import com.vitorpamplona.amethyst.commons.softwareapps.actions.AppRecommendationTemplates
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip89AppHandlers.recommendation.AppRecommendationEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy app recommend APP` / `amy app unrecommend APP` — NIP-89 recommendations (one kind 31989 per
 * event kind the app handles) built by commons' [AppRecommendationTemplates] (the app's app pages),
 * sent to your outbox. APP is the naddr1… or `31990:<pubkey>:<d>` of its handler announcement.
 */
object AppRecommendationCommand {
    const val USAGE = "app recommend|unrecommend APP [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "app",
            tail,
            "app <recommend|unrecommend>",
            mapOf(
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
        val ref = args.positionalOrNull(0)?.let { ActionSupport.address(it) } ?: return Output.error("bad_args", USAGE)
        if (ref.address.kind != AppDefinitionEvent.KIND) return Output.error("bad_args", "APP is a kind ${AppDefinitionEvent.KIND} handler announcement")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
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
            val sent = mutableListOf<String>()
            for (kind in kinds) {
                val list = OwnLists.read<AppRecommendationEvent>(ctx, AppRecommendationEvent.KIND, 8_000, dTag = kind, relays = relays)
                if (list.unknown) return@use list.refuse("recommendation of kind $kind handlers")
                val current = list.latest
                val createdAt = maxOf(TimeUtils.now(), (current?.createdAt ?: 0) + 1)
                val recommendations = current?.recommendations().orEmpty()
                val template =
                    if (add) {
                        AppRecommendationTemplates.recommend(kind, recommendations, ref.address, ref.relays.firstOrNull(), createdAt)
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
}
