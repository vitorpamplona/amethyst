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
package com.vitorpamplona.amethyst.cli.commands.cashu

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.commands.route
import com.vitorpamplona.amethyst.commons.model.nip60Cashu.CashuMintDirectory
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpClient
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpException
import com.vitorpamplona.quartz.nip87Ecash.cashu.CashuMintEvent
import com.vitorpamplona.quartz.nip87Ecash.recommendation.MintRecommendationEvent
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * `amy cashu mint ping|info URL` are stateless NIP-60 mint /v1/info probes: no account or relays,
 * straight to the mint over HTTP. `list` is the NIP-87 directory, read off the relays.
 */
object CashuMintCommands {
    val USAGE: String =
        """
        |Cashu mints:
        |  cashu mint ping URL    /v1/info probe: name, pubkey, version, description (no account)
        |  cashu mint info URL    full /v1/info DTO, force-refreshed (no account)
        |  cashu mint list        mints announced or recommended on nostr (NIP-87), those the
        |        [--search TEXT]   people you follow recommend first
        |        [--limit N]
        """.trimMargin()

    suspend fun dispatch(tail: Array<String>): Int =
        route(
            name = "cashu mint",
            tail = tail,
            usage = "cashu mint <ping URL|info URL|list>",
            help = USAGE,
            routes =
                mapOf(
                    "ping" to { rest -> ping(rest) },
                    "info" to { rest -> info(rest) },
                ),
        )

    /** Every verb: [dispatch] for the ones that need no account, or `list` in [dataDir]'s name. */
    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = if (tail.firstOrNull() == "list") list(dataDir, tail.drop(1).toTypedArray()) else dispatch(tail)

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val search = args.flag("search").orEmpty()
        val limit = args.intFlag("limit", 50)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        require(limit > 0) { "--limit must be positive" }
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val filters = listOf(Filter(kinds = listOf(CashuMintEvent.KIND), limit = 500), Filter(kinds = listOf(MintRecommendationEvent.KIND), limit = 1000))
            val served = ctx.drainResult((ctx.bootstrapRelays() + ctx.anyRelays()).associateWith { filters }, timeoutMs).anyRelayServed
            val events = filters.flatMap { ctx.store.query<Event>(it) }
            if (!served && events.isEmpty()) return Output.error("no_relays", "no relay answered")
            val follows =
                if (ctx.anonymous) {
                    emptySet()
                } else {
                    ctx
                        .contactsOf(ctx.identity.pubKeyHex)
                        ?.verifiedFollowKeySet()
                        .orEmpty()
                }
            val matching =
                CashuMintDirectory
                    .entries(events.filterIsInstance<CashuMintEvent>(), events.filterIsInstance<MintRecommendationEvent>().filter { it.isCashuRecommendation() }, follows)
                    .filter { CashuMintDirectory.matches(it, search) }
                    .sortedWith(CashuMintDirectory.ranking)
            Output.emit(
                mapOf(
                    "total" to matching.size,
                    "mints" to
                        matching.take(limit).map {
                            mapOf(
                                "mint_url" to it.url,
                                "recommendations" to it.recommendationCount,
                                "follows_recommendations" to it.followsRecommendationCount,
                                "recommended_by_follows" to it.followsRecommenderPubkeys,
                                "announced" to (it.announcement != null),
                                "dtag" to it.announcement?.dTag(),
                                "network" to it.announcement?.network(),
                                "nuts" to it.announcement?.nuts(),
                            )
                        },
                ),
            )
            return 0
        }
    }

    private val okhttp = LocalOnly.httpClientBuilder().build()

    private suspend fun ping(rest: Array<String>): Int {
        val args = Args(rest)
        val url = args.positional(0, "mint-url")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return try {
            // userConfigured: the operator typed this URL on the command line.
            val dto = MintHttpClient(url, userConfigured = true) { okhttp }.info()
            Output.emit(
                mapOf(
                    "mint_url" to url,
                    "name" to dto.name,
                    "pubkey" to dto.pubkey,
                    "version" to dto.version,
                    "description" to dto.description,
                ),
            )
            0
        } catch (e: MintHttpException) {
            Output.error("mint_http_${e.code}", e.message)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Output.error("mint_unreachable", e.message)
        }
    }

    private suspend fun info(rest: Array<String>): Int {
        val args = Args(rest)
        val url = args.positional(0, "mint-url")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return try {
            val dto = MintHttpClient(url, userConfigured = true) { okhttp }.info(force = true)
            Output.emit(mapOf("mint_url" to url, "mint_info" to dto))
            0
        } catch (e: MintHttpException) {
            Output.error("mint_http_${e.code}", e.message)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Output.error("mint_unreachable", e.message)
        }
    }
}
