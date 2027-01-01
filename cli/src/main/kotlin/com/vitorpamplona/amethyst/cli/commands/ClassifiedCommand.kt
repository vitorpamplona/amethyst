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
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.CollectionTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isInCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isListable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.DescriptionExtras
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingPlan
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingPlanner
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PublishedListing
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.SaleResult
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.SellerActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantMatrix
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.isOffSale
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.InactiveClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag

/** `amy classified …` — NIP-99 listings built by commons' [ClassifiedTemplates] (the app's new-listing screen). */
object ClassifiedCommand {
    val USAGE: String =
        """
        |Classified listings (NIP-99 kind:30402):
        |  classified publish --title T --price N      put something up for sale
        |        [DESCRIPTION|-|--file PATH]             (price in sats unless --currency; --frequency
        |        [--currency C]                          for a recurring one)
        |        [--frequency month|week|…]
        |        [--summary S] [--stock N]               --condition: ${ClassifiedFlags.CONDITIONS}
        |        [--location L] [--condition C]
        |        [--category C] [--image URL,URL]
        |        [--geohash HASH] [--cw REASON]
        |        [--expire WHEN] [--zapraiser SATS]
        |        [--zap-split USER[:W],…] [--tag NAME=VALUE]…
        |        [--created-at WHEN] [--relay URL]
        |        [--type physical|digital]               physical unless told otherwise
        |        [--visibility on-sale|hidden|pre-order]
        |        [--weight "200 g"] [--dim "10x20x5 cm"]
        |        [--topic A,B] [--spec NAME=VALUE]…
        |        [--shipping OPTION[=EXTRA]]…            your shipping options and what this product adds
        |        [--collection C,C]                      file it under your collections
        |        [--option NAME=VALUE,VALUE]…            sells one variation per combination of the options
        |        [--variant S/Red=PRICE,STOCK,IMAGE]…    what one of them says itself; leave a slot empty
        |                                                for the product's own
        |  classified edit LISTING [--title …]         change a listing of yours: any of publish's flags up
        |        [--description TEXT|-]                  to --variant. What you leave out is kept; "" clears
        |  classified status LISTING active|sold       mark a listing sold, or for sale again, with its variations
        |                          |inactive          take it off sale and keep it (kind:30403) until it is active again
        |        [--from-copy]                          active: when only that copy is found, sell it as it was
        |  classified delete LISTING                   delete a listing and its variations
        |  classified list [USER] [--limit N]          a user's listings (default: yours)
        |        [--status active|sold]
        |  classified show LISTING                     one listing in full
        |  classified collection create --title T      a collection (kind:30405) of your listings
        |        [--summary S] [--description D] [--image URL] [--product LISTING,…] [--shipping OPTION,…]
        |  classified collection edit C [--title …]    change it; --add/--remove LISTING,… for one product
        |  classified collection list [USER] | show C | delete C
        |  classified shipping create --title T        a shipping option (kind:30406)
        |        --price N [--currency C] --country PT,ES [--service standard|express|overnight|pickup]
        |        [--carrier C] [--duration "2-5 D"] [--region PT-11,…] [--min-weight "0.1 kg"]
        |        [--max-weight "2 kg"] [--price-per-weight "0.75 kg"] [--place L] [--description D]
        |  classified shipping edit S [--price …]      change it; "" clears an optional one
        |  classified shipping list [USER] | show S | delete S
        |  classified payment [manual|lud16|ecash]     how you want to be paid (your profile's tag)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "classified",
            tail,
            "classified <publish|edit|status|delete|list|show|collection|shipping|payment> …",
            help = USAGE,
            routes =
                mapOf(
                    "publish" to { rest -> publish(dataDir, rest) },
                    "edit" to { rest -> edit(dataDir, rest) },
                    "status" to { rest -> status(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
                    "delete" to { rest -> delete(dataDir, rest) },
                    "collection" to { rest -> ClassifiedCollectionCommand.dispatch(dataDir, rest) },
                    "shipping" to { rest -> ClassifiedShippingCommand.dispatch(dataDir, rest) },
                    "payment" to { rest -> ClassifiedPaymentCommand.run(dataDir, rest) },
                ),
        )

    /** The app's marketplace screens skip a listing without the fields it needs, so say so. */
    private fun warnWhenHidden(event: Event) {
        if (event is ClassifiedsEvent && !event.isListable()) {
            System.err.println("[classified] the marketplace screens only show listings with a title and a price: add them with `classified edit ${event.address().toValue()} --title T --price N`")
        }
    }

    private fun outcome(event: Event): Map<String, Any?> {
        warnWhenHidden(event)
        event as ClassifiedsEvent
        return mapOf("address" to event.address().toValue(), "shown_in_marketplace" to (event.isListable() && event.isInCatalog()))
    }

    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val listing = ClassifiedFlags(args, ClassifiedTemplates.SATS)
        require(!args.requireFlag("title").isBlank()) { "--title is empty" }
        requireNotNull(listing.price) { "missing required flag: --price" }
        val text = TextArg.at(args, 0)
        val flags = NotePostFlags.parse(args, allowPoll = false, forNote = false, delivered = false)
        require(flags.pow == null) { "a listing takes no --pow" }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val description = text.orNull().orEmpty()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            val tagged = notes.tag(description)
            val extras = flags.applyTo(NotePostOptions(tagged.message), ctx, notes)
            val form = listing.applyTo(ListingForm(description = tagged.message), me)
            ClassifiedFlags.check(form)
            val plan =
                ListingPlanner.plan(
                    form = form,
                    seller = me,
                    extras = ClassifiedTemplates.Extras(extras.geohash, extras.zapRaiser, extras.zapSplits, extras.contentWarning, extras.expiration),
                    description = DescriptionExtras(flags.emojiTags(tagged.message), extras.attachments.filter { it.url in tagged.message }),
                    myCollections = if (form.collections.isEmpty()) emptyList() else ClassifiedShop.collectionsOf(ctx, args),
                )
            val product = flags.finish(plan.listing!!)
            if (plan.variations.isEmpty() && plan.collections.isEmpty()) {
                return@use ActionSupport.broadcastLikeTheApp(ctx, product, relays, ::outcome, notes)
            }
            val publisher = AmyShopPublisher(ctx, relays)
            val result = SellerActions(publisher).publish(ListingPlan(plan.address, product, plan.variations, plan.removed, plan.collections))
            result.listing?.let(::warnWhenHidden)
            // Running it again would publish a second product.
            ClassifiedShop.emit(result, publisher, retry = { "don't publish it again: `classified edit ${it.address().toValue()}` with the same --option, --variant and --collection sends the rest" })
        }
    }

    /** One of this account's listings, or an error already emitted. */
    private suspend fun own(
        ctx: Context,
        args: Args,
        ref: String,
    ): Pair<ClassifiedsEvent?, Int> {
        val listing = AuthoredEvents.find(ctx, args, ref, ClassifiedsEvent.KIND) as? ClassifiedsEvent ?: return null to Output.error("not_found", "no listing $ref")
        if (listing.pubKey != ctx.identity.pubKeyHex) return null to Output.error("forbidden", "only the seller's account can change a listing")
        return listing to 0
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "listing")
        val flags = ClassifiedFlags(args)
        require(flags.title == null || flags.title.isNotEmpty()) { "a listing needs a title" }
        val descriptionArg = args.flag("description")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        require(flags.anyGiven || descriptionArg != null) { "classified edit needs something to change" }
        val description = if (descriptionArg == "-") Stdin.readText().trimEnd() else descriptionArg
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (listing, code) = own(ctx, args, ref)
            if (listing == null) return@use code
            val me = ctx.identity.pubKeyHex
            val text = description?.let { OneShotNoteCache(NoteSupport.access(ctx)).tag(it).message }
            val published = PublishedListing(listing, ClassifiedShop.ownVariationsOf(ctx, args, listing))
            val form = flags.applyTo(published.form, me).let { if (text == null) it else it.copy(description = text) }
            ClassifiedFlags.check(form)
            val collections = if (flags.givesCollections) collectionEdits(ClassifiedShop.collectionsOf(ctx, args), published.form.collections, form.collections, listing.address()) else emptyList()
            val plan = ListingPlanner.plan(form, me, published).let { ListingPlan(it.address, it.listing, it.variations, it.removed, collections) }
            if (plan.isEmpty()) {
                Output.emit(outcome(listing) + mapOf("event_id" to listing.id, "changed" to false))
                return@use 0
            }
            val publisher = AmyShopPublisher(ctx, relays)
            val result = SellerActions(publisher).publish(plan, listing)
            result.listing?.let(::warnWhenHidden)
            ClassifiedShop.emit(result, publisher, mapOf("changed" to true))
        }
    }

    /** [product] filed under [wanted] alone. A collection that missed an earlier edit gets it now. */
    private fun collectionEdits(
        mine: List<ProductCollectionEvent>,
        before: List<Address>,
        wanted: List<Address>,
        product: Address,
    ) = mine.mapNotNull { collection ->
        when (collection.address().normalized()) {
            in wanted -> CollectionTemplates.withProduct(collection, product)
            in before -> CollectionTemplates.withoutProduct(collection, product)
            else -> null
        }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "listing")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (listing, code) = own(ctx, args, ref)
            if (listing == null) return@use code
            val variations = ClassifiedShop.ownVariationsOf(ctx, args, listing)
            val collections = ShopCatalog.holding(ClassifiedShop.collectionsOf(ctx, args), listing.address().normalized())
            val left =
                try {
                    SellerActions(AmyShopPublisher(ctx, relays)).delete(listing, variations, collections, ClassifiedShop.inactiveOf(ctx, args))
                } catch (e: IllegalStateException) {
                    return@use Output.error("rejected", e.message)
                }
            val report = mapOf("deleted" to (listOf(listing) + variations).map { it.address().toValue() }, "collections" to (collections - left.toSet()).map { it.address().toValue() })
            if (left.isNotEmpty()) {
                return@use Output.error(
                    "partial",
                    "the listing is deleted, but some collections still name it: `classified collection edit COLLECTION --remove ${listing.address().toValue()}`",
                    extra = report + mapOf("collections_failed" to left.map { it.address().toValue() }),
                )
            }
            Output.emit(report)
            0
        }
    }

    private suspend fun status(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "listing")
        val wanted = args.positional(1, "active|sold|inactive").lowercase()
        val status = if (wanted == "active") StatusTag.STATUS.ACTIVE else StatusTag.STATUS.SOLD
        if (wanted !in listOf("active", "sold", "inactive")) return Output.error("bad_args", "status is active, sold or inactive, got '$wanted'")
        val fromCopy = args.bool("from-copy")
        require(!fromCopy || wanted == "active") { "--from-copy goes with active" }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val inactive = if (wanted == "sold") emptyList() else ClassifiedShop.inactiveOf(ctx, args)
            val address = RawEventSupport.resolveAddress(ref, ClassifiedsEvent.KIND, me)?.address?.normalized()
            // One that only exists as inactive has no listing to find.
            val shelved = address?.takeIf { wanted == "active" && it.pubKeyHex == me }?.let { product -> inactive.firstOrNull { it.dTag() == product.dTag } }
            val found = if (shelved == null) null else AuthoredEvents.find(ctx, args, ref, ClassifiedsEvent.KIND) as? ClassifiedsEvent
            if (shelved != null && (found == null || found.isOffSale())) return@use sell(ctx, args, shelved, found, inactive, relays, fromCopy)
            val (listing, code) = own(ctx, args, ref)
            if (listing == null) return@use code
            val variations = ClassifiedShop.ownVariationsOf(ctx, args, listing)
            if (wanted == "inactive") {
                val result = SellerActions(AmyShopPublisher(ctx, relays)).deactivate(listOf(listing) + variations, inactive)
                return@use emit(result, listing.address(), wanted)
            }
            if (variations.isEmpty()) {
                return@use ActionSupport.broadcastLikeTheApp(ctx, ClassifiedTemplates.edit(listing, ClassifiedTemplates.Changes(status = status)), relays, { outcome(it) + mapOf("status" to status.value) })
            }
            val publisher = AmyShopPublisher(ctx, relays)
            ClassifiedShop.emit(SellerActions(publisher).setStatus(listing, variations, status), publisher, mapOf("status" to status.value))
        }
    }

    /** Puts a deactivated product back on sale, with the variations that went off with it. */
    private suspend fun sell(
        ctx: Context,
        args: Args,
        shelved: InactiveClassifiedsEvent,
        listing: ClassifiedsEvent?,
        inactive: List<InactiveClassifiedsEvent>,
        relays: Set<NormalizedRelayUrl>,
        fromCopy: Boolean,
    ): Int {
        val product = listing ?: shelved.listing()
        val variations = ClassifiedShop.ownVariationsOf(ctx, args, product)
        val copies = inactive.filter { it.dTag() == shelved.dTag() || VariantMatrix.isVariationOf(it.listing(), product) }
        return emit(SellerActions(AmyShopPublisher(ctx, relays)).activate(listOfNotNull(listing) + variations, copies, fromCopies = fromCopy), product.address(), "active")
    }

    private fun emit(
        result: SaleResult,
        address: Address,
        status: String,
    ): Int {
        val report = mapOf("address" to address.toValue(), "status" to status)
        if (result.isComplete) {
            Output.emit(report)
            return 0
        }
        if (result.notFound.isNotEmpty()) {
            return Output.error(
                "not_found",
                "only the copy kept when it went off sale was found (kind:30403), and it may be older than your last edit: try again, or put that copy on sale with --from-copy",
                extra = report + mapOf("not_found" to result.notFound, "failed" to result.failed, "inactive_left" to result.copiesLeft),
            )
        }
        return Output.error("partial", "not every listing changed: run it again", extra = report + mapOf("failed" to result.failed, "inactive_left" to result.copiesLeft))
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val wanted = args.flag("status")?.lowercase()
        require(wanted == null || wanted == "active" || wanted == "sold") { "--status is active or sold, got '$wanted'" }
        return AuthoredEvents.list(
            dataDir,
            args,
            ClassifiedsEvent::class.java,
            listOf(ClassifiedsEvent.KIND),
            "listings",
            keep = { wanted == null || (it.listingStatus()?.gone == true) == (wanted == "sold") },
        ) { _, it -> describe(it) }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "listing")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val listing = AuthoredEvents.find(ctx, args, ref, ClassifiedsEvent.KIND) as? ClassifiedsEvent ?: return@use Output.error("not_found", "no listing $ref")
            Output.emit(
                describe(listing) +
                    mapOf(
                        "pubkey" to listing.pubKey,
                        "description" to listing.content,
                        "geohash" to listing.geohash(),
                        "specs" to listing.specs().map { mapOf("name" to it.key, "value" to it.value) },
                        "weight" to measure(listing, ClassifiedTemplates.WEIGHT),
                        "dimensions" to measure(listing, ClassifiedTemplates.DIMENSIONS),
                        "shipping" to listing.shippingOptions().map { mapOf("address" to it.address.toValue(), "extra_cost" to it.extraCost) },
                        "collections" to listing.collections().map { it.toValue() },
                        "parent" to listing.parentProduct()?.toValue(),
                        "variations" to ClassifiedShop.variationsOf(ctx, args, listing).map(::describe),
                    ),
            )
            0
        }
    }

    private fun measure(
        listing: ClassifiedsEvent,
        name: String,
    ) = listing.tags
        .firstOrNull { it.size > 1 && it[0] == name }
        ?.drop(1)
        ?.joinToString(" ")

    private fun describe(listing: ClassifiedsEvent): Map<String, Any?> {
        val price = listing.price()
        return mapOf(
            "event_id" to listing.id,
            "address" to listing.address().toValue(),
            "title" to listing.title(),
            "summary" to listing.summary(),
            "price" to price?.amount,
            "currency" to price?.currency,
            "frequency" to price?.frequency,
            // The badge the app shows; it shows none on a listing on sale.
            "status" to (listing.listingStatus()?.name?.lowercase() ?: "active"),
            "condition" to listing.condition(),
            "location" to listing.location(),
            "stock" to listing.stock(),
            "categories" to listing.categories(),
            "images" to listing.images(),
            "type" to
                listing
                    .productType()
                    ?.type
                    ?.name
                    ?.lowercase(),
            "format" to
                listing
                    .productType()
                    ?.format
                    ?.name
                    ?.lowercase(),
            "visibility" to listing.visibility()?.code,
            "shown_in_marketplace" to (listing.isListable() && listing.isInCatalog()),
            "published_at" to listing.publishedAt(),
            "created_at" to listing.createdAt,
        )
    }
}
