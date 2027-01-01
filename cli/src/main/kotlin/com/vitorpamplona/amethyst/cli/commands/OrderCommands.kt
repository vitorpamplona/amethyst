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

import com.vitorpamplona.amethyst.cli.AmyNwcStore
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.CliNwcTransport
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.amethyst.cli.commands.cashu.CashuSpendLock
import com.vitorpamplona.amethyst.cli.invoiceResolver
import com.vitorpamplona.amethyst.cli.lnurlTransport
import com.vitorpamplona.amethyst.commons.chats.privateDM.history.DmInboxReader
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.model.payments.describe
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.AccountCheckoutSource
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CartLine
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutQuote
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.DeliveryNeed
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.Destination
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ExchangeRate
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ExchangeRateLookup
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.MempoolExchangeRates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCharge
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingQuote
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.DeliveryDetails
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceStore
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketOrder
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderBook
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentOutcome
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentRecord
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPayments
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderSent
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderWallet
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PaymentRequestCheck
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.ReceiptCheck
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.RequestWarning
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.outcomeOf
import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.InvoicePaymentNotice
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.notices.describe
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.amethyst.commons.service.nwc.NwcResult
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderStatusEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.ShippingUpdateEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import java.nio.file.Files

/**
 * `amy order …`: Open Markets orders over the app's own code. The orders are read out of the DM
 * inbox into the same [OrderBook], and each move is the same [OrderActions] or [OrderPayments] call
 * the app makes, sent like a direct message ([DmCommands.CliSender]).
 */
object OrderCommands {
    private val STATUSES = OrderStatus.entries.joinToString("|") { it.code }
    private val SHIPPING = ShippingStatus.entries.joinToString("|") { it.code }

    val USAGE: String =
        """
        |Open Markets orders (private: gift-wrapped like DMs). ORDER is an order id, or buyer:seller:id.
        |  order quote LISTING[=QTY]… [address flags]  what it would cost: lines, ways to ship, total in
        |        [--ship OPTION]                         sats (a price in a currency asks mempool.space)
        |  order place LISTING[=QTY]… [--ship OPTION]  order from one seller. --amount SATS replaces the
        |        [--amount SATS] [--note TEXT]           total worked out from the listings. Addresses and
        |        [--name N] [--line1 A] [--line2 A]      contacts go only inside the encrypted order
        |        [--city C] [--region R] [--postal P]
        |        [--country CC] [--address-note T]
        |        [--email E] [--phone P]
        |  order list [--as buyer|seller] [--with U]   your orders, newest first
        |        [--limit N]
        |  order show ORDER                            one order: every message, what can be paid and
        |                                              what each receipt proves
        |  order request ORDER --amount SATS           (seller) ask for payment; each option is one way
        |        [--lightning BOLT11|LNADDRESS]…         to pay. An invoice must be for that amount
        |        [--bitcoin ADDRESS] [--ecash CREQ]
        |        [--expire WHEN] [--message T]
        |  order pay ORDER [--request ID]              (buyer) pay with your NWC wallet and send the
        |        [--option N] [--wallet W]             receipt. --yes accepts a changed total, and needs
        |        [--amount SATS] [--yes] [--again]       --request or --amount; --again pays a second time.
        |        [--receipt-only]                        --receipt-only sends one that failed. Exit 124
        |        [--wallet-checked]                    when it may have paid: it never pays twice.
        |                                              --wallet-checked pays an order whose saved
        |                                              payments were damaged: look in your wallet first
        |  order receipt ORDER --amount SATS           (buyer) say you paid some other way
        |        --medium M --reference R [--proof P]    (medium: lightning, bitcoin, ecash, fiat…)
        |        [--message T]
        |  order status ORDER $STATUSES
        |        [--message T]                         (seller) `confirmed` says you checked the payment
        |  order choose ORDER VERSION                  (seller) follow one of the versions a buyer sent
        |                                              under the same order id (`versions` in show)
        |  order ship ORDER $SHIPPING
        |        [--tracking T] [--carrier C]          (seller)
        |        [--eta WHEN] [--message T]
        |  order cancel ORDER [--message T]            either side; moves no money
        |  All take [--timeout SECS]; those that send take [--strict] (see `amy dm --help`).
        """.trimMargin()

    private val BOOLEANS = setOf("strict", "yes", "again", "receipt-only", "wallet-checked")

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "order",
            tail,
            "order <quote|place|list|show|request|pay|receipt|status|ship|cancel|choose> …",
            help = USAGE,
            routes =
                mapOf(
                    "quote" to { rest -> quote(dataDir, rest) },
                    "place" to { rest -> alone(dataDir) { place(dataDir, rest) } },
                    "list" to { rest -> list(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
                    "request" to { rest -> alone(dataDir) { request(dataDir, rest) } },
                    "pay" to { rest -> alone(dataDir) { pay(dataDir, rest) } },
                    "receipt" to { rest -> alone(dataDir) { receipt(dataDir, rest) } },
                    "status" to { rest -> alone(dataDir) { status(dataDir, rest) } },
                    "ship" to { rest -> alone(dataDir) { ship(dataDir, rest) } },
                    "cancel" to { rest -> alone(dataDir) { cancel(dataDir, rest) } },
                    "choose" to { rest -> alone(dataDir) { choose(dataDir, rest) } },
                ),
        )

    /**
     * One run at a time per account for all that write `market.json`: two payments of one order started
     * together would both find it unpaid, and either could write over what the other noted.
     */
    private suspend fun alone(
        dataDir: DataDir,
        block: suspend () -> Int,
    ): Int = CashuSpendLock.withLock(File(dataDir.root, "market.lock"), block)

    // ── Reading ──────────────────────────────────────────────────────────

    private class Loaded(
        val book: OrderBook,
        val stale: Boolean,
    )

    /** Every order in the inbox, after asking its relays what is new. */
    private suspend fun load(
        ctx: Context,
        dataDir: DataDir,
        timeoutMs: Long,
    ): Loaded {
        val sync = DmInbox.sync(ctx, DmInbox.relays(ctx), timeoutMs)
        sync.warnIfStale()
        val book = OrderBook(ctx.signer.pubKey)
        // The inbox is on disk already: list all of it.
        book.isKnown = { true }
        book.settle(store(dataDir).versions())
        book.addAll(DmInboxReader(ctx.signer).newest(DmInbox.storedWraps(ctx)) { it is OrderMessageEvent }.mapNotNull { it.rumor as? OrderMessageEvent })
        return Loaded(book, sync.stale)
    }

    private fun find(
        book: OrderBook,
        input: String,
    ): MarketOrder {
        OrderKey.parse(input)?.let { key -> book[key]?.let { return it } }
        val found =
            book.orders.value.values
                .filter { it.key.orderId == input }
        if (found.size > 1) throw CliFailure("ambiguous", "several orders are called $input: name one in full", mapOf("orders" to found.map { it.key.toValue() }))
        return found.singleOrNull() ?: throw CliFailure("not_found", "no order $input in your inbox")
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val role =
            when (val wanted = args.flag("as")?.lowercase()) {
                null -> null
                "buyer" -> OrderRole.BUYER
                "seller", "merchant" -> OrderRole.MERCHANT
                else -> return Output.error("bad_args", "--as is buyer or seller, got '$wanted'")
            }
        val with = args.flag("with")
        val limit = args.intFlag("limit", 50, min = 1)
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val other = with?.let { ctx.requireUserHex(it) }
            val loaded = load(ctx, dataDir, timeoutMs)
            val orders =
                loaded.book
                    .newestFirst()
                    .first()
                    .filter { (role == null || it.myRole == role) && (other == null || it.counterpart == other) }
            Output.emit(mapOf("count" to orders.size, "stale" to loaded.stale, "orders" to orders.take(limit).map(::describe)))
            return 0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val which = args.positional(0, "order")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val loaded = load(ctx, dataDir, timeoutMs)
            val order = find(loaded.book, which)
            Output.emit(
                describe(order) +
                    mapOf(
                        "stale" to loaded.stale,
                        "shipping_option" to order.creation?.shippingOption()?.toValue(),
                        "address" to (order.creation?.address()?.toOneLine() ?: order.creation?.freeFormAddress()),
                        "email" to order.creation?.email(),
                        "phone" to order.creation?.phone(),
                        "note" to order.creation?.content?.ifBlank { null },
                        "problems" to order.creationProblems.map { it.toString() },
                        "requests" to order.requests.map { describe(PaymentRequestCheck.of(it, order)) },
                        "receipts" to order.receipts.map { describe(ReceiptCheck.of(it, order, { identity -> loaded.book.otherUsesOf(identity, it.id) })) },
                        "payment" to store(dataDir).paymentOf(order.key)?.let(::describe),
                        "timeline" to
                            order.timeline.map { entry ->
                                describe(entry.message) + mapOf("ignored" to entry.ignored?.name?.lowercase())
                            },
                    ),
            )
            return 0
        }
    }

    private fun describe(order: MarketOrder): Map<String, Any?> =
        mapOf(
            "order" to order.key.toValue(),
            "order_id" to order.key.orderId,
            "role" to if (order.myRole == OrderRole.MERCHANT) "seller" else "buyer",
            "buyer" to order.key.buyer,
            "seller" to order.key.merchant,
            "items" to order.items.map { mapOf("listing" to it.address.toValue(), "quantity" to it.quantity) },
            "proposed_sats" to order.proposedSats,
            "requested_sats" to order.requestedSats,
            "status" to order.status?.code,
            "unsupported_status" to order.unsupportedStatus,
            "cancelled_by" to order.cancellation?.let { if (it.by == OrderRole.MERCHANT) "seller" else "buyer" },
            "cancelled_after_payment" to order.cancellation?.afterPayment,
            "shipping" to order.shipping?.let { mapOf("status" to it.statusCode(), "tracking" to it.tracking(), "carrier" to it.carrier(), "eta" to it.eta()) },
            "versions" to
                order.versions.map { version ->
                    mapOf(
                        "id" to version.id,
                        "items" to version.items().map { mapOf("listing" to it.address.toValue(), "quantity" to it.quantity) },
                        "proposed_sats" to version.amountInSats(),
                        "address" to (version.address()?.toOneLine() ?: version.freeFormAddress()),
                        "note" to version.content.ifBlank { null },
                    )
                },
            "next_step" to order.nextStep().name.lowercase(),
            "actions" to order.actions().map { it.name.lowercase() },
            "created_at" to order.createdAt,
            "last_activity_at" to order.lastActivityAt,
        )

    private fun describe(message: OrderMessageEvent): Map<String, Any?> =
        mapOf(
            "event_id" to message.id,
            "type" to
                when (message) {
                    is OrderCreationEvent -> "order"
                    is PaymentRequestEvent -> "request"
                    is OrderStatusEvent -> "status"
                    is ShippingUpdateEvent -> "shipping"
                    is PaymentReceiptEvent -> "receipt"
                    else -> "unknown"
                },
            "from" to message.pubKey,
            "status" to ((message as? OrderStatusEvent)?.statusCode() ?: (message as? ShippingUpdateEvent)?.statusCode()),
            "message" to message.content.ifBlank { null },
            "created_at" to message.createdAt,
        )

    private fun describe(check: PaymentRequestCheck): Map<String, Any?> =
        mapOf(
            "event_id" to check.request.id,
            "amount_sats" to check.amountInSats,
            "payable" to check.isPayable,
            "blockers" to check.blockers.map { it.name.lowercase() },
            "warnings" to check.warnings.map { it.name.lowercase() },
            "options" to
                check.options.map {
                    mapOf("medium" to it.option.mediumCode, "request" to it.option.request, "payable" to it.isPayable, "problems" to it.problems.map { problem -> problem.name.lowercase() }, "expires_at" to it.expiresAt)
                },
        )

    private fun describe(check: ReceiptCheck): Map<String, Any?> =
        mapOf(
            "event_id" to check.receipt.id,
            "amount_sats" to check.amountInSats,
            "verdict" to check.best.name.lowercase(),
            "proofs" to
                check.proofs.map {
                    mapOf(
                        "medium" to it.proof.mediumCode,
                        "reference" to it.proof.reference,
                        "proof" to it.proof.proof,
                        "verdict" to it.verdict.name.lowercase(),
                        "problems" to it.problems.map { problem -> problem.name.lowercase() },
                        "doubts" to it.doubts.map { doubt -> doubt.name.lowercase() },
                    )
                },
        )

    /** Without the proof: ecash is money. */
    private fun describe(record: OrderPaymentRecord): Map<String, Any?> = mapOf("state" to record.state.name.lowercase(), "medium" to record.medium, "reference" to record.reference, "amount_sats" to record.amountInSats, "started_at" to record.startedAt)

    // ── Ordering ─────────────────────────────────────────────────────────

    private class Cart(
        val delivery: DeliveryDetails,
        val shipping: ShippingQuote,
        val quote: CheckoutQuote,
    )

    private fun delivery(args: Args) =
        DeliveryDetails(
            name = args.flag("name").orEmpty(),
            line1 = args.flag("line1").orEmpty(),
            line2 = args.flag("line2").orEmpty(),
            city = args.flag("city").orEmpty(),
            region = args.flag("region").orEmpty(),
            postal = args.flag("postal").orEmpty(),
            country = args.flag("country").orEmpty(),
            note = args.flag("address-note").orEmpty(),
            email = args.flag("email").orEmpty(),
            phone = args.flag("phone").orEmpty(),
        )

    /** The listings `LISTING[=QTY]…` name, priced as the app's checkout does. [needsRates] false when --amount says the total. */
    private suspend fun cart(
        ctx: Context,
        args: Args,
        items: List<String>,
        delivery: DeliveryDetails,
        ship: String?,
        needsRates: Boolean,
    ): Cart {
        val lines =
            items.map { item ->
                val quantity = item.substringAfterLast('=', "").toLongOrNull()
                val ref = if (quantity == null) item else item.substringBeforeLast('=')
                val listing = AuthoredEvents.find(ctx, args, ref, ClassifiedsEvent.KIND) as? ClassifiedsEvent ?: throw CliFailure("not_found", "no listing $ref")
                CartLine(listing, quantity ?: 1)
            }
        val seller = lines.first().product.pubKey
        if (lines.any { it.product.pubKey != seller }) throw CliFailure("bad_args", "an order goes to one seller: these listings have several")
        val account = ctx.account()
        lines.forEach { account.cache.justConsume(it.product, null, true) }
        // The seller's relay lists, where their shipping options are looked for.
        val people = DmCommands.roomCache(ctx, listOf(seller, ctx.signer.pubKey).distinct())
        people.cache
            .getUserIfExists(seller)
            ?.authorRelayList()
            ?.let { account.cache.justConsume(it, null, true) }
        val catalog = AccountCheckoutSource(account, alsoAsk = RawEventSupport.relayFlag(args).ifEmpty { ctx.outboxRelays() }).shippingFor(lines.map { it.product })
        val shipping = ShippingQuote.of(lines, Destination(delivery.country, delivery.region), catalog)
        val wanted = ship?.let { given -> shipping.choices.firstOrNull { it.address.toValue() == given || it.address.dTag == given } ?: throw CliFailure("no_shipping", "$given is not a way this order can be sent", mapOf("shipping" to describe(shipping))) }
        val rates = HashMap<String, ExchangeRate>()
        if (needsRates) {
            val source = MempoolExchangeRates(ctx.lnurlTransport())
            CheckoutQuote.currenciesToConvert(lines, shipping).forEach { currency -> (source.rateOf(currency) as? ExchangeRateLookup.Found)?.let { rates[currency] = it.rate } }
        }
        return Cart(delivery, shipping, CheckoutQuote.of(seller, lines, shipping, wanted ?: shipping.onlyChoice, rates))
    }

    private fun describe(shipping: ShippingQuote): Map<String, Any?> =
        mapOf(
            "need" to shipping.need.name.lowercase(),
            "choices" to
                shipping.choices.map { choice ->
                    mapOf(
                        "option" to choice.address.toValue(),
                        "title" to choice.title,
                        "pickup" to choice.isPickup,
                        "cost" to (choice.charge as? ShippingCharge.Known)?.amounts?.map { it.toExactString() },
                        "set_by_seller" to (choice.charge as? ShippingCharge.SetBySeller)?.reason?.name?.lowercase(),
                        "unchecked" to choice.unchecked.map { it.name.lowercase() },
                    )
                },
            "refused" to shipping.refused.map { mapOf("option" to it.address.toValue(), "reason" to it.reason.name.lowercase()) },
        )

    private fun describe(quote: CheckoutQuote): Map<String, Any?> =
        mapOf(
            "seller" to quote.seller,
            "lines" to
                quote.lines.map { line ->
                    mapOf(
                        "listing" to line.product.address().toValue(),
                        "title" to line.product.title(),
                        "quantity" to line.quantity,
                        "price" to line.unitPrice?.toExactString(),
                        "total" to line.total?.toExactString(),
                        "every" to line.recurrence?.let { "${it.count} ${it.period.code}" },
                        "problems" to line.problems.map { it.name.lowercase() },
                    )
                },
            "shipping" to describe(quote.shipping),
            "ship_with" to quote.shippingChoice?.address?.toValue(),
            "totals" to quote.totals.map { it.toExactString() },
            "rates" to quote.rates.values.map { mapOf("currency" to it.currency, "price_per_btc" to it.pricePerBtc.toString(), "source" to it.source, "time" to it.time) },
            "total_sats" to quote.totalInSats,
            "shipping_set_by_seller" to quote.isShippingSetBySeller,
            "shipping_not_loaded" to quote.isShippingNotLoaded,
        )

    private suspend fun quote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val items = items(args)
        val delivery = delivery(args)
        val ship = args.flag("ship")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            Output.emit(describe(cart(ctx, args, items, delivery, ship, needsRates = true).quote))
            return 0
        }
    }

    private fun items(args: Args): List<String> = args.allPositionals(atLeast = 1, "name at least one listing: order place LISTING[=QTY]…")

    private suspend fun place(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val items = items(args)
        val delivery = delivery(args)
        val ship = args.flag("ship")
        val amount = args.longFlagOrNull("amount", min = 0)
        val note = args.flag("note").orEmpty()
        val strict = args.bool("strict")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val cart = cart(ctx, args, items, delivery, ship, needsRates = amount == null)
            val quote = cart.quote
            if (quote.hasLineProblems) return Output.error("not_orderable", "these listings can't be ordered like this", describe(quote))
            if (cart.shipping.need == DeliveryNeed.SHIPPED && quote.shippingChoice == null && cart.shipping.choices.isNotEmpty()) {
                return Output.error("no_shipping", "choose one of the ways to ship with --ship", describe(quote))
            }
            if (amount == null && quote.isShippingNotLoaded) {
                return Output.error("shipping_not_loaded", "what the seller charges for shipping was not found, so the total would leave it out; try again or pass --amount SATS", describe(quote))
            }
            val total = amount ?: quote.totalInSats ?: return Output.error("no_rate", "no bitcoin price for ${quote.withoutRate.joinToString()}; pass --amount SATS", describe(quote))
            val draft =
                OrderDraft(
                    merchant = quote.seller,
                    items = quote.lines.map { OrderItemTag(it.product.address(), it.quantity) },
                    amountInSats = total,
                    shippingOption = quote.shippingChoice?.address,
                    address = delivery.toOrderAddress(),
                    email = delivery.email,
                    phone = delivery.phone,
                    notes = note,
                )
            val key = OrderKey(ctx.signer.pubKey, draft.merchant, draft.orderId)
            return send(ctx, dataDir, OrderBook(ctx.signer.pubKey), key, strict, mapOf("amount_sats" to total)) { it.place(draft) }
        }
    }

    // ── Moves ────────────────────────────────────────────────────────────

    /** Runs [move] on the order the first word names, over an up-to-date book. */
    private suspend fun move(
        dataDir: DataDir,
        args: Args,
        extra: Map<String, Any?> = emptyMap(),
        move: suspend (OrderActions, OrderKey) -> OrderSent,
    ): Int {
        val which = args.positional(0, "order")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        val strict = args.bool("strict")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val book = load(ctx, dataDir, timeoutMs).book
            val key = find(book, which).key
            return send(ctx, dataDir, book, key, strict, extra) { move(it, key) }
        }
    }

    private suspend fun send(
        ctx: Context,
        dataDir: DataDir,
        book: OrderBook,
        key: OrderKey,
        strict: Boolean,
        extra: Map<String, Any?>,
        move: suspend (OrderActions) -> OrderSent,
    ): Int {
        val sender = sender(ctx, key, strict)
        return try {
            sender.run(mapOf("order" to key.toValue(), "order_id" to key.orderId) + extra) { port ->
                val sent = move(OrderActions(ctx.signer.pubKey, book, Nip17DmSender(port), store(dataDir)::keepVersion))
                NIP17Factory.Result(sent.message, sent.wraps)
            }
        } catch (e: UserNoticeException) {
            refused(e.notice, book[key])
        }
    }

    private suspend fun sender(
        ctx: Context,
        key: OrderKey,
        strict: Boolean,
    ): DmCommands.CliSender {
        val notes = DmCommands.roomCache(ctx, listOf(key.buyer, key.merchant).distinct())
        return DmCommands.CliSender(ctx, NoteSupport.planner(ctx, notes, everywhere = false), strict, pow = null)
    }

    private fun refused(
        notice: UserNotice,
        order: MarketOrder?,
    ): Int =
        when (notice) {
            MarketNotice.OwnListing -> Output.error("bad_args", "that listing is yours")
            MarketNotice.OrderNotFound -> Output.error("not_found", "that is not an order of yours")
            MarketNotice.NotPossibleNow -> Output.error("not_possible", "the order doesn't allow that now", mapOf("status" to order?.status?.code, "actions" to order?.actions()?.map { it.name.lowercase() }))
            is MarketNotice.InvoiceDoesNotFit -> Output.error("bad_invoice", "the invoice can't be used: ${notice.problems.joinToString { it.name.lowercase() }}")
            MarketNotice.ProofDoesNotMatch -> Output.error("bad_args", "the proof is not that invoice's preimage")
            else -> Output.error("runtime", describe(notice))
        }

    private suspend fun request(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val amount = args.longFlagOrNull("amount", min = 0) ?: return Output.error("bad_args", "missing required flag: --amount SATS")
        val options =
            args.flagAll("lightning").map { PaymentOptionTag(PaymentMedium.LIGHTNING, it.trim()) } +
                args.flagAll("bitcoin").map { PaymentOptionTag(PaymentMedium.BITCOIN, it.trim()) } +
                args.flagAll("ecash").map { PaymentOptionTag(PaymentMedium.ECASH, it.trim()) }
        val expiresAt = args.futureFlag("expire")
        val message = args.flag("message").orEmpty()
        if (options.isEmpty()) return Output.error("bad_args", "give a way to pay: --lightning, --bitcoin or --ecash")
        return move(dataDir, args, mapOf("amount_sats" to amount)) { actions, key -> actions.requestPayment(key, amount, options, expiresAt, message) }
    }

    private suspend fun receipt(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val amount = args.longFlagOrNull("amount", min = 0) ?: return Output.error("bad_args", "missing required flag: --amount SATS")
        val proof = PaymentProofTag(args.requireFlag("medium").trim(), args.requireFlag("reference").trim(), args.flag("proof")?.trim()?.ifEmpty { null })
        val message = args.flag("message").orEmpty()
        return move(dataDir, args, mapOf("amount_sats" to amount)) { actions, key -> actions.sendReceipt(key, amount, listOf(proof), message) }
    }

    private suspend fun status(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val wanted = args.positional(1, "status").lowercase()
        val status = OrderStatus.entries.firstOrNull { it.code == wanted } ?: return Output.error("bad_args", "a status is $STATUSES, got '$wanted'")
        val message = args.flag("message").orEmpty()
        return move(dataDir, args, mapOf("status" to status.code)) { actions, key -> actions.setStatus(key, status, message) }
    }

    private suspend fun ship(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val wanted = args.positional(1, "status").lowercase()
        val status = ShippingStatus.entries.firstOrNull { it.code == wanted } ?: return Output.error("bad_args", "a shipping status is $SHIPPING, got '$wanted'")
        val tracking = args.flag("tracking")
        val carrier = args.flag("carrier")
        val eta = args.futureFlag("eta")
        val message = args.flag("message").orEmpty()
        return move(dataDir, args, mapOf("status" to status.code)) { actions, key -> actions.updateShipping(key, status, tracking, carrier, eta, message) }
    }

    /** The seller settles an order the buyer sent in two versions. Sends nothing. */
    private suspend fun choose(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val which = args.positional(0, "order")
        val version = args.positional(1, "version")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val book = load(ctx, dataDir, timeoutMs).book
            val order = find(book, which)
            val sender = sender(ctx, order.key, strict = false)
            try {
                OrderActions(ctx.signer.pubKey, book, Nip17DmSender(sender.port()), store(dataDir)::keepVersion).chooseVersion(order.key, version)
            } catch (e: UserNoticeException) {
                return refused(e.notice, order)
            }
            Output.emit(describe(book[order.key] ?: order))
            return 0
        }
    }

    private suspend fun cancel(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val message = args.flag("message").orEmpty()
        return move(dataDir, args, mapOf("status" to OrderStatus.CANCELLED.code)) { actions, key -> actions.cancel(key, message) }
    }

    // ── Paying ───────────────────────────────────────────────────────────

    /** What this machine paid, in `<account>/market.json`: written before the money moves. */
    private fun store(dataDir: DataDir): MarketDeviceStore = marketStore(File(dataDir.root, "market.json"))

    /**
     * A file that can't be read may hold a payment under way, so it is renamed, never written over, and
     * the new one says that payments were lost: older orders are then paid only with `--wallet-checked`.
     */
    internal fun marketStore(file: File): MarketDeviceStore {
        val saved = MarketDeviceState.restore(if (file.exists()) file.readText() else null)
        if (file.exists() && MarketDeviceState.decode(file.readText()) == null) {
            val aside = generateSequence(1) { it + 1 }.map { File(file.path + ".damaged$it") }.first { !it.exists() }
            Files.move(file.toPath(), aside.toPath())
            SecureFileIO.writeTextAtomic(file, saved.encode())
            System.err.println("[order] can't read the order payments saved here; the file is now ${aside.path}. Orders placed before may already be paid: check your wallet before paying one")
        }
        val state = MutableStateFlow(saved)
        return MarketDeviceStore(state) { SecureFileIO.writeTextAtomic(file, state.value.encode()) }
    }

    private suspend fun pay(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = BOOLEANS)
        val which = args.positional(0, "order")
        val requestId = args.flag("request")
        val optionIndex = args.intFlagOrNull("option", min = 0)
        val walletName = args.flag("wallet")
        val yes = args.bool("yes")
        val amount = args.longFlagOrNull("amount", min = 1)
        val again = args.bool("again")
        val receiptOnly = args.bool("receipt-only")
        val walletChecked = args.bool("wallet-checked")
        val strict = args.bool("strict")
        val timeoutMs = args.timeoutMs(WALLET_TIMEOUT_SECS)
        args.rejectUnknown()
        if (yes && requestId == null && amount == null) return Output.error("bad_args", "--yes needs what you say yes to: --request ID or --amount SATS")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val book = load(ctx, dataDir, DEFAULT_TIMEOUT_SECS * 1000).book
            val order = find(book, which)
            val sender = sender(ctx, order.key, strict)
            val port = sender.port()
            if (!port.nip17Enabled()) return sender.nip17Off()
            val payments = OrderPayments(book, OrderActions(ctx.signer.pubKey, book, Nip17DmSender(port)), store(dataDir), NwcOrderWallet(ctx, dataDir, walletName, timeoutMs))
            val outcome =
                try {
                    if (receiptOnly) {
                        payments.sendReceipt(order.key) ?: return Output.error("not_found", "no payment of this order is waiting for its receipt")
                    } else {
                        // An unclear one that isn't what was asked for here is looked up, and never paid.
                        val isMeant = { record: OrderPaymentRecord -> (requestId == null || record.requestId == requestId) && (amount == null || record.amountInSats == amount) }
                        payments.checkAgain(order.key, isMeant)?.let { return report(order.key, it) }
                        val request = (if (requestId != null) order.requests.firstOrNull { it.id == requestId } else order.liveRequests().firstOrNull() ?: order.requests.firstOrNull()) ?: return Output.error("not_found", "the seller has not asked for a payment yet")
                        val check = payments.check(order.key, request)
                        if (amount != null && check.amountInSats != amount) return Output.error("amount_differs", "the seller asks for ${check.amountInSats} sats, not $amount", describe(check))
                        val option =
                            if (optionIndex != null) {
                                check.options.getOrNull(optionIndex) ?: return Output.error("bad_args", "the request has ${check.options.size} options, numbered from 0")
                            } else {
                                check.options.firstOrNull { it.isPayable && it.medium == PaymentMedium.LIGHTNING } ?: check.options.firstOrNull() ?: return Output.error("not_payable", "the request names no way to pay", describe(check))
                            }
                        val accepted =
                            buildSet {
                                if (yes) addAll(check.warnings - OWN_FLAG)
                                if (again) add(RequestWarning.PAID_BEFORE)
                                if (walletChecked) add(RequestWarning.SAVED_PAYMENTS_LOST)
                            }
                        payments.pay(order.key, request, option.option, accepted = accepted)
                    }
                } catch (e: UserNoticeException) {
                    return refused(e.notice, order)
                }
            return report(order.key, outcome)
        }
    }

    private fun report(
        key: OrderKey,
        outcome: OrderPaymentOutcome,
    ): Int {
        val fields = mapOf("order" to key.toValue(), "order_id" to key.orderId)
        return when (outcome) {
            is OrderPaymentOutcome.Paid -> {
                val paid = fields + mapOf("paid" to true, "amount_sats" to outcome.record.amountInSats, "reference" to outcome.record.reference, "proof" to outcome.record.proof, "receipt_sent" to outcome.receiptSent, "warning" to outcome.notice?.let(::describe))
                if (outcome.receiptSent) {
                    Output.emit(paid)
                    0
                } else {
                    Output.error("receipt_not_sent", "paid, but the seller was not told; run `amy order pay ${key.orderId} --receipt-only`, which pays nothing", paid)
                }
            }

            is OrderPaymentOutcome.Unclear -> {
                PayOutcome.unconfirmed("${describe(outcome.notice)}; look in your wallet, and don't pay this order again", fields + describe(outcome.record))
            }

            is OrderPaymentOutcome.NotPaid -> {
                Output.error("not_paid", describe(outcome.notice), fields)
            }

            is OrderPaymentOutcome.PayElsewhere -> {
                Output.error("no_wallet", "amy can't pay this one: pay it yourself, then `amy order receipt`", fields + mapOf("medium" to outcome.payment.medium, "reference" to outcome.payment.reference, "amount_sats" to outcome.payment.amountInSats, "uri" to outcome.payment.uri))
            }

            is OrderPaymentOutcome.NeedsConfirmation -> {
                val problem =
                    if (RequestWarning.SAVED_PAYMENTS_LOST in outcome.check.warnings) {
                        "the payments saved here were damaged, so this order may already be paid; check your wallet and pass --wallet-checked"
                    } else if (RequestWarning.PAID_BEFORE in outcome.check.warnings) {
                        "you already paid this order once; to pay this request too, pass --again"
                    } else {
                        "the request differs from the order; check it and pass --yes with --request ID or --amount SATS"
                    }
                Output.error("needs_confirmation", problem, fields + describe(outcome.check))
            }

            is OrderPaymentOutcome.Blocked -> {
                Output.error("not_payable", "this request can't be paid", fields + describe(outcome.check))
            }
        }
    }

    private fun describe(notice: UserNotice): String =
        when (notice) {
            is InvoicePaymentNotice.NotPaid -> notice.failure?.describe() ?: "no wallet paid it"
            is InvoicePaymentNotice.Unclear -> notice.failure.describe()
            is InvoicePaymentNotice.PaidWithNotice -> notice.failure.describe()
            is InvoiceNotice -> notice.describe()
            MarketNotice.PaymentUnclear -> "an earlier payment of this order may have gone through"
            else -> notice.toString()
        }

    /** The wallet `amy nwc` pays with. No ecash: amy's Cashu wallet has its own verbs. */
    private class NwcOrderWallet(
        private val ctx: Context,
        private val dataDir: DataDir,
        private val name: String?,
        timeoutMs: Long,
    ) : OrderWallet {
        private val service = NwcWalletService(CliNwcTransport(ctx, timeoutMs))

        override fun canPayInvoices() = AmyNwcStore(dataDir).find(name) != null

        override suspend fun payInvoice(
            bolt11: String,
            payer: String?,
            onTry: suspend (payer: String) -> Unit,
        ): InvoiceOutcome {
            val entry = NwcCommands.entry(dataDir, payer ?: name)
            onTry(entry.id)
            return pay(entry.uri, bolt11)
        }

        private suspend fun pay(
            wallet: Nip47WalletConnect.Nip47URINorm,
            bolt11: String,
        ): InvoiceOutcome {
            val result = service.pay(wallet, bolt11)
            return when {
                result is NwcResult.Ok -> InvoiceOutcome.Paid(result.value.preimage)
                result.isUnconfirmedPayment -> InvoiceOutcome.Unclear(PayerFailure.Unexpected(NwcCommands.describeFailure(result)))
                else -> InvoiceOutcome.Refused(PayerFailure.Unexpected(NwcCommands.describeFailure(result)))
            }
        }

        override suspend fun checkInvoice(
            bolt11: String,
            payer: String,
            mayPay: () -> Boolean,
        ): InvoiceOutcome? {
            AmyNwcStore(dataDir).find(payer) ?: return null
            val entry = NwcCommands.entry(dataDir, payer)
            return service.outcomeOf(entry.uri, bolt11) { if (mayPay()) pay(entry.uri, bolt11) else null }
        }

        override suspend fun invoiceFor(
            lightningAddress: String,
            sats: Long,
        ): String = ctx.invoiceResolver().lnAddressInvoice(lnAddress = lightningAddress, milliSats = sats * 1000, message = "", onProgress = {})

        override suspend fun ecashMint(
            mints: List<String>,
            sats: Long,
        ): String = noEcash()

        override suspend fun takeEcash(
            mint: String,
            sats: Long,
            keep: suspend (String) -> Unit,
        ): String = noEcash()

        override suspend fun returnEcash(token: String) = noEcash()

        private fun noEcash(): Nothing = throw UserNoticeException(MarketNotice.EcashRequestUnsupported(MarketNotice.EcashRequestUnsupported.Reason.NO_WALLET))
    }

    /** What `--yes` never accepts: each has a flag that names it. */
    private val OWN_FLAG = setOf(RequestWarning.PAID_BEFORE, RequestWarning.SAVED_PAYMENTS_LOST)

    private const val DEFAULT_TIMEOUT_SECS = 8L

    /** A Lightning payment may take a while to find its route. */
    private const val WALLET_TIMEOUT_SECS = 60L
}
