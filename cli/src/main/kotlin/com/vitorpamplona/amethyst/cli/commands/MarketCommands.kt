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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip15Marketplace.auction.AuctionEvent
import com.vitorpamplona.quartz.nip15Marketplace.bid.BidEvent
import com.vitorpamplona.quartz.nip15Marketplace.bidConfirmation.BidConfirmationEvent
import com.vitorpamplona.quartz.nip15Marketplace.marketplace.MarketplaceEvent
import com.vitorpamplona.quartz.nip15Marketplace.product.ProductEvent
import com.vitorpamplona.quartz.nip15Marketplace.stall.StallEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.P2POrderEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.tags.OrderStatus
import com.vitorpamplona.quartz.nip69P2pOrderEvents.tags.OrderType
import com.vitorpamplona.quartz.utils.TimeUtils

/** Reads of the two market protocols the app shows and never writes: NIP-15 stalls and NIP-69 peer-to-peer orders. */
object MarketCommands {
    val USAGE: String =
        """
        |NIP-15 marketplaces (read only, as in the app):
        |  market list [USER] [--limit N]              stalls, products, auctions and marketplaces, of
        |        [--type stall|product|auction|market]   USER or of everyone on the query relays
        |  market bids AUCTION                         the bids on an auction and what its seller said
        """.trimMargin()

    const val P2P_USAGE = "p2p list [--side buy|sell] [--currency CODE] [--status pending|in-progress|success|canceled|expired|any] [--limit N] [--relay URL[,URL…]]"

    private val TYPES =
        mapOf(
            "stall" to StallEvent.KIND,
            "product" to ProductEvent.KIND,
            "auction" to AuctionEvent.KIND,
            "market" to MarketplaceEvent.KIND,
        )

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "market",
            tail,
            "market <list|bids> …",
            help = USAGE,
            routes =
                mapOf(
                    "list" to { rest -> list(dataDir, rest) },
                    "bids" to { rest -> bids(dataDir, rest) },
                ),
        )

    suspend fun p2p(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = route("p2p", tail, "p2p <list>", mapOf("list" to { rest -> orders(dataDir, rest) }), help = P2P_USAGE)

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val user = args.positionalOrNull(0)
        val kinds = args.commaListOrNull("type")?.map { type -> requireNotNull(TYPES[type]) { "--type expects ${TYPES.keys.joinToString("|")}, got '$type'" } } ?: TYPES.values.toList()
        val limit = args.wholeInt("limit", 1) ?: 50
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val author = user?.let { ctx.requireUserHex(it) }
            val filter = Filter(kinds = kinds, authors = author?.let(::listOf), limit = limit)
            val events = if (author == null) ActionSupport.collect<Event>(ctx, args, filter) else ActionSupport.collectFrom(ctx, args, author, filter)
            val items = events.sortedByDescending { it.createdAt }.mapNotNull(::describe).take(limit)
            Output.emit(mapOf("pubkey" to author, "count" to items.size, "items" to items))
            0
        }
    }

    /** What the app's card shows; null for one without a name, which the app doesn't show either. */
    private fun describe(event: Event): Map<String, Any?>? {
        val body: Map<String, Any?> =
            when (event) {
                is StallEvent -> {
                    val stall = event.stallData()?.takeIf { event.isWellFormed() } ?: return null
                    mapOf(
                        "type" to "stall",
                        "name" to stall.name,
                        "description" to stall.description,
                        "currency" to stall.currency,
                        "shipping" to stall.shipping.map { mapOf("id" to it.id, "name" to it.name, "cost" to it.cost, "to" to it.destinations()) },
                    )
                }

                is ProductEvent -> {
                    val product = event.productData()?.takeIf { event.isWellFormed() } ?: return null
                    mapOf(
                        "type" to "product",
                        "name" to product.name,
                        "description" to product.description,
                        "price" to product.price,
                        "currency" to product.currency,
                        "quantity" to product.quantity,
                        "sold_out" to product.isSoldOut(),
                        "images" to product.images,
                        "categories" to event.categories(),
                        "stall" to event.stallAddress()?.toValue(),
                    )
                }

                is AuctionEvent -> {
                    val auction = event.auctionData()?.takeIf { event.isWellFormed() } ?: return null
                    val start = auction.startDate
                    val duration = auction.duration
                    mapOf(
                        "type" to "auction",
                        "name" to auction.name,
                        "description" to auction.description,
                        "currency" to auction.currency,
                        "starting_bid" to auction.startingBid,
                        "starts_at" to start,
                        "ends_at" to if (start != null && duration != null) start + duration else null,
                        "images" to auction.images,
                        "categories" to event.categories(),
                        "stall" to event.stallAddress()?.toValue(),
                    )
                }

                is MarketplaceEvent -> {
                    val market = event.marketplaceData()?.takeIf { event.isWellFormed() } ?: return null
                    mapOf("type" to "market", "name" to market.name, "description" to market.about, "merchants" to event.merchants())
                }

                else -> {
                    return null
                }
            }
        return mapOf("event_id" to event.id, "pubkey" to event.pubKey, "address" to "${event.kind}:${event.pubKey}:${StaticSiteManifests.dTag(event)}", "created_at" to event.createdAt) + body
    }

    private suspend fun bids(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "auction")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val auction = ActionSupport.event(ctx, args, ref) as? AuctionEvent ?: return@use Output.error("not_found", "no auction $ref")
            val filter = Filter(kinds = listOf(BidEvent.KIND, BidConfirmationEvent.KIND), tags = mapOf("e" to listOf(auction.id)))
            val events = ActionSupport.collect<Event>(ctx, args, filter, if (auction.pubKey == ctx.identity.pubKeyHex) emptySet() else StaticSiteManifests.relaysFor(ctx, auction.pubKey))
            // Only the seller can accept or turn down a bid.
            val answers = events.filterIsInstance<BidConfirmationEvent>().filter { it.pubKey == auction.pubKey && it.auctionId() == auction.id }.groupBy { it.bidId() }
            val bids = events.filterIsInstance<BidEvent>().filter { it.isWellFormed() && it.auctionId() == auction.id }.sortedByDescending { it.amount() }
            Output.emit(
                (describe(auction) ?: mapOf("event_id" to auction.id)) +
                    mapOf(
                        "bid_count" to bids.size,
                        "bids" to
                            bids.map { bid ->
                                mapOf(
                                    "event_id" to bid.id,
                                    "pubkey" to bid.pubKey,
                                    "amount" to bid.amount(),
                                    "status" to answers[bid.id]?.maxByOrNull { it.createdAt }?.status(),
                                    "created_at" to bid.createdAt,
                                )
                            },
                    ),
            )
            0
        }
    }

    private suspend fun orders(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val side = args.flag("side")?.let { raw -> requireNotNull(OrderType.entries.firstOrNull { it.code == raw.lowercase() }) { "--side expects buy|sell, got '$raw'" } }
        val currency =
            args
                .flag("currency")
                ?.trim()
                ?.uppercase()
                ?.ifEmpty { null }
        val status =
            when (val raw = args.flag("status")?.lowercase()) {
                null -> OrderStatus.PENDING
                "any" -> null
                else -> requireNotNull(OrderStatus.entries.firstOrNull { it.code == raw }) { "--status expects ${OrderStatus.entries.joinToString("|") { it.code }}|any, got '$raw'" }
            }
        val limit = args.wholeInt("limit", 1) ?: 50
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val tags =
                buildMap {
                    side?.let { put("k", listOf(it.code)) }
                    currency?.let { put("f", listOf(it)) }
                    status?.let { put("s", listOf(it.code)) }
                }
            val now = TimeUtils.now()
            val orders =
                ActionSupport
                    .collect<Event>(ctx, args, Filter(kinds = listOf(P2POrderEvent.KIND), tags = tags.ifEmpty { null }, limit = limit))
                    .filterIsInstance<P2POrderEvent>()
                    // An order left pending past its end is nobody's to take.
                    .filter { status != OrderStatus.PENDING || (it.expiresAt() ?: Long.MAX_VALUE) > now }
                    .sortedByDescending { it.createdAt }
                    .take(limit)
            Output.emit(
                mapOf(
                    "count" to orders.size,
                    "orders" to
                        orders.map {
                            mapOf(
                                "event_id" to it.id,
                                "address" to it.address().toValue(),
                                "side" to it.orderType()?.code,
                                "status" to it.status()?.code,
                                "sats" to it.amount(),
                                "currency" to it.currency(),
                                "fiat_min" to it.fiatAmount()?.min,
                                "fiat_max" to it.fiatAmount()?.max,
                                "payment_methods" to it.paymentMethods(),
                                "premium" to it.premium(),
                                "platform" to it.platform(),
                                "network" to it.network(),
                                "layer" to it.layer(),
                                "link" to it.source(),
                                "expires_at" to it.expiresAt(),
                                "created_at" to it.createdAt,
                            )
                        },
                ),
            )
            0
        }
    }
}
