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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.CollectionTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ShippingTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.limits
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingProblem
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.metadata.tags.PaymentPreference
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.ShippingService
import com.vitorpamplona.quartz.utils.TimeUtils

private fun address(event: Event): Map<String, Any?> = mapOf("address" to (event as AddressableEvent).address().toValue())

/** This account's [kind] event [ref] names, or an error already emitted. */
private suspend inline fun <reified T : Event> ownShopEvent(
    ctx: Context,
    args: Args,
    ref: String,
    kind: Int,
    what: String,
): Pair<T?, Int> {
    val event = AuthoredEvents.find(ctx, args, ref, kind) as? T ?: return null to Output.error("not_found", "no $what $ref")
    if (event.pubKey != ctx.identity.pubKeyHex) return null to Output.error("forbidden", "only the seller's account can change a $what")
    return event to 0
}

private suspend inline fun <reified T : Event> deleteShopEvent(
    dataDir: DataDir,
    rest: Array<String>,
    kind: Int,
    what: String,
): Int {
    val args = Args(rest)
    val ref = args.positional(0, what)
    val relays = RawEventSupport.relayFlag(args)
    args.rejectUnknown()
    return Context.open(dataDir).use { ctx ->
        ctx.prepare()
        val (event, code) = ownShopEvent<T>(ctx, args, ref, kind, what)
        if (event == null) return@use code
        try {
            AmyShopPublisher(ctx, relays).delete(listOf(event))
        } catch (e: IllegalStateException) {
            return@use Output.error("rejected", e.message)
        }
        Output.emit(mapOf("deleted" to listOf((event as AddressableEvent).address().toValue())))
        0
    }
}

private suspend inline fun <reified T : Event> showShopEvent(
    dataDir: DataDir,
    rest: Array<String>,
    kind: Int,
    what: String,
    crossinline describe: (T) -> Map<String, Any?>,
): Int {
    val args = Args(rest)
    val ref = args.positional(0, what)
    RawEventSupport.relayFlag(args)
    args.rejectUnknown()
    return Context.openOrAnonymous(dataDir).use { ctx ->
        ctx.prepare()
        val event = AuthoredEvents.find(ctx, args, ref, kind) as? T ?: return@use Output.error("not_found", "no $what $ref")
        Output.emit(mapOf("pubkey" to event.pubKey) + describe(event))
        0
    }
}

/** `amy classified collection …` — kind 30405, built by commons' [CollectionTemplates]. */
internal object ClassifiedCollectionCommand {
    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "classified collection",
            tail,
            "classified collection <create|edit|list|show|delete> …",
            help = ClassifiedCommand.USAGE,
            routes =
                mapOf(
                    "create" to { rest -> create(dataDir, rest) },
                    "edit" to { rest -> edit(dataDir, rest) },
                    "list" to { rest ->
                        AuthoredEvents.list(dataDir, Args(rest), ProductCollectionEvent::class.java, listOf(ProductCollectionEvent.KIND), "collections") { _, it -> describe(it) }
                    },
                    "show" to { rest -> showShopEvent<ProductCollectionEvent>(dataDir, rest, ProductCollectionEvent.KIND, "collection", ::describe) },
                    "delete" to { rest -> deleteShopEvent<ProductCollectionEvent>(dataDir, rest, ProductCollectionEvent.KIND, "collection") },
                ),
        )

    private class Flags(
        args: Args,
    ) {
        private val title = args.flag("title")?.trim()
        private val summary = args.flag("summary")
        private val description = args.flag("description")
        private val image = args.flag("image")
        private val products = args.listFlagOrNull("product")
        private val shipping = args.listFlagOrNull("shipping")

        val anyGiven = listOf(title, summary, description, image, products, shipping).any { it != null }

        fun details(me: HexKey) =
            CollectionTemplates.Details(
                title = title,
                description = description,
                summary = summary,
                image = image,
                products = products?.map { marketAddress(it, ClassifiedsEvent.KIND, me, "product") },
                shipping = shipping?.map { marketAddress(it, ShippingOptionEvent.KIND, me, "shipping") },
            )
    }

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        require(args.requireFlag("title").isNotBlank()) { "--title is empty" }
        val flags = Flags(args)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ActionSupport.broadcastLikeTheApp(ctx, CollectionTemplates.create(flags.details(ctx.identity.pubKeyHex)), relays, ::address)
        }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "collection")
        val flags = Flags(args)
        val add = args.listFlagOrNull("add")
        val remove = args.listFlagOrNull("remove")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        require(flags.anyGiven || add != null || remove != null) { "classified collection edit needs something to change" }
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val (collection, code) = ownShopEvent<ProductCollectionEvent>(ctx, args, ref, ProductCollectionEvent.KIND, "collection")
            if (collection == null) return@use code
            val details = flags.details(me)
            val products =
                if (add == null && remove == null) {
                    details.products
                } else {
                    val base = details.products ?: collection.products().map { it.normalized() }
                    (base + add.orEmpty().map { marketAddress(it, ClassifiedsEvent.KIND, me, "add") }) - remove.orEmpty().map { marketAddress(it, ClassifiedsEvent.KIND, me, "remove") }.toSet()
                }
            ActionSupport.broadcastLikeTheApp(ctx, CollectionTemplates.edit(collection, details.copy(products = products)), relays, ::address)
        }
    }

    private fun describe(collection: ProductCollectionEvent): Map<String, Any?> =
        mapOf(
            "event_id" to collection.id,
            "address" to collection.address().toValue(),
            "title" to collection.title(),
            "summary" to collection.summary(),
            "description" to collection.content,
            "image" to collection.image(),
            "products" to collection.products().map { it.toValue() },
            "shipping" to collection.shippingOptions().map { it.address.toValue() },
            "created_at" to collection.createdAt,
        )
}

/** `amy classified shipping …` — kind 30406, checked by the app's [ShippingForm] and built by commons' [ShippingTemplates]. */
internal object ClassifiedShippingCommand {
    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "classified shipping",
            tail,
            "classified shipping <create|edit|list|show|delete> …",
            help = ClassifiedCommand.USAGE,
            routes =
                mapOf(
                    "create" to { rest -> create(dataDir, rest) },
                    "edit" to { rest -> edit(dataDir, rest) },
                    "list" to { rest ->
                        AuthoredEvents.list(dataDir, Args(rest), ShippingOptionEvent::class.java, listOf(ShippingOptionEvent.KIND), "shipping_options") { _, it -> describe(it) }
                    },
                    "show" to { rest -> showShopEvent<ShippingOptionEvent>(dataDir, rest, ShippingOptionEvent.KIND, "shipping option", ::describe) },
                    "delete" to { rest -> deleteShopEvent<ShippingOptionEvent>(dataDir, rest, ShippingOptionEvent.KIND, "shipping option") },
                ),
        )

    private class Flags(
        args: Args,
    ) {
        private val title = args.flag("title")
        private val currency = args.marketCurrency()
        private val price = args.marketPrice("price", currency ?: "USD")
        private val countries = args.listFlagOrNull("country")?.map { it.uppercase() }
        private val service =
            args.flag("service")?.let { raw ->
                requireNotNull(ShippingService.of(raw.trim().lowercase())) { "--service expects ${ShippingService.entries.joinToString("|") { it.code }}, got '$raw'" }
            }
        private val carrier = args.flag("carrier")
        private val description = args.flag("description")
        private val duration =
            args.flag("duration")?.trim()?.let { raw ->
                if (raw.isEmpty()) return@let Triple("", "", "D")
                val match = requireNotNull(Regex("^([0-9.]+)(?:\\s*-\\s*([0-9.]+))?\\s*([HDWhdw])$").matchEntire(raw)) { "--duration expects MIN-MAX and H, D or W (2-5 D), got '$raw'" }
                Triple(match.groupValues[1], match.groupValues[2].ifEmpty { match.groupValues[1] }, match.groupValues[3].uppercase())
            }
        private val regions = args.flag("region")
        private val minWeight = args.measure("min-weight")
        private val clearMin = args.flag("min-weight")?.isBlank() == true
        private val maxWeight = args.measure("max-weight")
        private val clearMax = args.flag("max-weight")?.isBlank() == true
        private val rate = args.measure("price-per-weight")
        private val clearRate = args.flag("price-per-weight")?.isBlank() == true
        private val place = args.flag("place")

        init {
            // One unit covers the limits and the rate, as in the app's form.
            require(listOfNotNull(minWeight, maxWeight, rate).map { it.unit }.distinct().size <= 1) { "the weights must share one unit" }
            require(countries == null || countries.all { Regex("^[A-Z]{2}$").matches(it) }) { "--country expects two-letter codes such as PT,ES" }
        }

        val anyGiven =
            listOf(title, currency, price, countries, service, carrier, description, duration, regions, minWeight, maxWeight, rate, place).any { it != null } || clearMin || clearMax || clearRate

        fun applyTo(form: ShippingForm): ShippingForm {
            val unit = (minWeight ?: maxWeight ?: rate)?.unit
            val hasOther = (minWeight == null && form.minWeight.isNotEmpty() && !clearMin) || (maxWeight == null && form.maxWeight.isNotEmpty() && !clearMax) || (rate == null && form.pricePerWeight.isNotEmpty() && !clearRate)
            require(unit == null || !hasOther || unit == form.weightUnit) { "the option's other weights are in ${form.weightUnit}: use it here too, or give them all" }
            return form.copy(
                title = title ?: form.title,
                price = price ?: form.price,
                priceToFix = form.priceToFix.takeIf { price == null },
                currency = currency ?: form.currency,
                countries = countries ?: form.countries,
                service = service ?: form.service,
                carrier = carrier ?: form.carrier,
                description = description ?: form.description,
                durationMin = duration?.first ?: form.durationMin,
                durationMax = duration?.second ?: form.durationMax,
                durationUnit = duration?.third ?: form.durationUnit,
                regions = regions ?: form.regions,
                minWeight = if (clearMin) "" else minWeight?.value ?: form.minWeight,
                maxWeight = if (clearMax) "" else maxWeight?.value ?: form.maxWeight,
                weightUnit = unit ?: form.weightUnit,
                pricePerWeight = if (clearRate) "" else rate?.value ?: form.pricePerWeight,
                pickupPlace = place ?: form.pickupPlace,
            )
        }
    }

    private fun check(form: ShippingForm): ShippingForm {
        val problem = form.problems().firstOrNull() ?: return form
        throw IllegalArgumentException(
            when (problem) {
                ShippingProblem.NO_TITLE -> "missing required flag: --title"
                ShippingProblem.BAD_PRICE -> "--price expects a plain amount in ${form.currency}; 0 is free"
                ShippingProblem.BAD_CURRENCY -> "'${form.currency}' is not a currency code"
                ShippingProblem.NO_COUNTRY -> "missing required flag: --country"
                ShippingProblem.BAD_REGION -> "--region expects ISO 3166-2 codes such as PT-11"
                ShippingProblem.BAD_DURATION -> "--duration expects MIN-MAX and H, D or W (2-5 D)"
                ShippingProblem.BAD_WEIGHT_LIMIT -> "--min-weight is above --max-weight"
                ShippingProblem.BAD_WEIGHT_RATE -> "--price-per-weight expects a plain amount in ${form.currency}"
                ShippingProblem.NO_PICKUP_PLACE -> "a pickup needs a --place"
            },
        )
    }

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val form = Flags(args).applyTo(ShippingForm(currency = ClassifiedTemplates.SATS))
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        check(form)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ActionSupport.broadcastLikeTheApp(ctx, ShippingTemplates.create(form.toDetails()), relays, ::address)
        }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "shipping option")
        val flags = Flags(args)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        require(flags.anyGiven) { "classified shipping edit needs something to change" }
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (option, code) = ownShopEvent<ShippingOptionEvent>(ctx, args, ref, ShippingOptionEvent.KIND, "shipping option")
            if (option == null) return@use code
            val form = check(flags.applyTo(ShippingForm.of(option)))
            ActionSupport.broadcastLikeTheApp(ctx, ShippingTemplates.edit(option, form.toDetails()), relays, ::address)
        }
    }

    private fun describe(option: ShippingOptionEvent): Map<String, Any?> {
        val form = ShippingForm.of(option)
        return mapOf(
            "event_id" to option.id,
            "address" to option.address().toValue(),
            "title" to option.title(),
            "description" to option.content,
            "price" to option.price()?.amount,
            "currency" to option.price()?.currency,
            "service" to option.service(),
            "countries" to form.countries,
            "regions" to form.regionList(),
            "carrier" to option.carrier(),
            "duration" to option.duration()?.let { "${it.min}-${it.max} ${it.unit}" },
            "limits" to option.limits().associate { it.limit.tagName to it.value },
            "place" to option.location(),
            "created_at" to option.createdAt,
        )
    }
}

/** `amy classified payment …` — the `payment_preference` tag of the account's profile. */
internal object ClassifiedPaymentCommand {
    private const val TIMEOUT_MS = 8_000L

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val wanted =
            args.positionalOrNull(0)?.let { raw ->
                requireNotNull(PaymentPreference.of(raw)) { "a payment preference is ${PaymentPreference.entries.joinToString("|") { it.code }}, got '$raw'" }
            }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val read = OwnLists.read<MetadataEvent>(ctx, MetadataEvent.KIND, TIMEOUT_MS)
            val profile = read.latest
            if (wanted == null) {
                Output.emit(mapOf("payment_preference" to profile?.paymentPreferenceCode(), "effective" to (profile?.paymentPreference() ?: PaymentPreference.MANUAL).code))
                return@use 0
            }
            if (read.unsafeToEdit) return@use read.refuse("profile (kind 0)")
            if (profile == null) return@use Output.error("not_found", "you have no profile yet: make one with `amy profile edit`")
            val signed = ctx.signer.sign(MetadataEvent.updatePaymentPreference(profile, wanted, TimeUtils.nextCreatedAt(profile.createdAt)))
            val targets = NoteSupport.planner(ctx, OneShotNoteCache(NoteSupport.access(ctx))).computeEverywhereRelays() + relays
            RawEventSupport.publishAndEmit(ctx, signed, targets, mapOf("payment_preference" to wanted.code))
        }
    }
}
