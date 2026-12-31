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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isInCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isListable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag

/** `amy classified …` — NIP-99 listings built by commons' [ClassifiedTemplates] (the app's new-listing screen). */
object ClassifiedCommand {
    private val CONDITIONS = ConditionTag.CONDITION.entries.joinToString("|") { it.code }

    val USAGE: String =
        """
        |Classified listings (NIP-99 kind:30402):
        |  classified publish --title T --price N      put something up for sale
        |        [DESCRIPTION|-|--file PATH]             (price in sats unless --currency; --frequency
        |        [--currency C]                          for a recurring one)
        |        [--frequency month|week|…]
        |        [--summary S] [--stock N]               --condition: $CONDITIONS
        |        [--location L] [--condition C]
        |        [--category C] [--image URL,URL]
        |        [--geohash HASH] [--cw REASON]
        |        [--expire WHEN] [--zapraiser SATS]
        |        [--zap-split USER[:W],…] [--tag NAME=VALUE]…
        |        [--created-at WHEN] [--relay URL]
        |  classified edit LISTING [--title …]         change a listing of yours: any of publish's flags up
        |        [--description TEXT|-]                  to --image. What you leave out is kept; "" clears
        |  classified status LISTING active|sold       mark a listing sold, or for sale again
        |  classified list [USER] [--limit N]          a user's listings (default: yours)
        |        [--status active|sold]
        |  classified show LISTING                     one listing in full
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "classified",
            tail,
            "classified <publish|edit|status|list|show> …",
            help = USAGE,
            routes =
                mapOf(
                    "publish" to { rest -> publish(dataDir, rest) },
                    "edit" to { rest -> edit(dataDir, rest) },
                    "status" to { rest -> status(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
                ),
        )

    private fun condition(args: Args): ConditionTag.CONDITION? =
        args.flag("condition")?.let { raw ->
            requireNotNull(ConditionTag.CONDITION.entries.firstOrNull { it.code == raw.lowercase() }) { "--condition expects $CONDITIONS, got '$raw'" }
        }

    private fun price(args: Args): String? =
        args.flag("price")?.trim()?.also { raw ->
            require(raw.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } != null) { "--price expects a number, got '$raw'" }
        }

    private fun images(args: Args): List<ProductImageMeta>? = args.urlListFlag("image").takeIf { args.given("image") }?.map { ProductImageMeta(url = it) }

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
        val title = requireNotNull(args.requireFlag("title").trim().ifBlank { null }) { "--title is empty" }
        val price = requireNotNull(price(args)) { "missing required flag: --price" }
        val currency =
            args
                .flag("currency")
                ?.trim()
                ?.uppercase()
                ?.ifEmpty { null }
        val frequency = args.flag("frequency")?.trim()?.ifEmpty { null }
        val summary = args.flag("summary")
        val stock = args.wholeNumber("stock")
        val text = TextArg.at(args, 0)
        val condition = condition(args)
        val location = args.flag("location")
        val category = args.flag("category")
        val images = images(args).orEmpty()
        val flags = NotePostFlags.parse(args, allowPoll = false, forNote = false, delivered = false)
        require(flags.pow == null) { "a listing takes no --pow" }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val description = text.orNull().orEmpty()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            val tagged = notes.tag(description)
            val extras = flags.applyTo(NotePostOptions(tagged.message), ctx, notes)
            val template =
                ClassifiedTemplates.listing(
                    ClassifiedTemplates.Listing(
                        title = title,
                        priceSats = price,
                        description = tagged.message,
                        location = location,
                        condition = condition,
                        category = category,
                        pictures = images,
                        geohash = extras.geohash,
                        zapRaiserAmount = extras.zapRaiser,
                        zapSplits = extras.zapSplits,
                        contentWarning = extras.contentWarning,
                        expiration = extras.expiration,
                        emojis = flags.emojiTags(tagged.message),
                        imetas = extras.attachments.filter { it.url in tagged.message },
                        currency = currency ?: ClassifiedTemplates.SATS,
                        frequency = frequency,
                        summary = summary,
                        stock = stock,
                    ),
                )
            ActionSupport.broadcastLikeTheApp(ctx, flags.finish(template), relays, ::outcome, notes)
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
        val title = args.flag("title")?.trim()
        require(title == null || title.isNotEmpty()) { "a listing needs a title" }
        val price = price(args)
        val currency = args.flag("currency")?.trim()?.uppercase()
        val frequency = args.flag("frequency")?.trim()
        val descriptionArg = args.flag("description")
        val changes =
            ClassifiedTemplates.Changes(
                title = title,
                location = args.flag("location"),
                condition = condition(args),
                category = args.flag("category"),
                pictures = images(args),
                summary = args.flag("summary"),
                stock = args.wholeNumber("stock"),
            )
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        require(changes != ClassifiedTemplates.Changes() || price != null || currency != null || frequency != null || descriptionArg != null) { "classified edit needs something to change" }
        val description = if (descriptionArg == "-") Stdin.readText().trimEnd() else descriptionArg
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (listing, code) = own(ctx, args, ref)
            if (listing == null) return@use code
            val current = listing.price()
            val newPrice =
                if (price == null && currency == null && frequency == null) {
                    null
                } else {
                    val amount = price ?: current?.amount ?: return@use Output.error("bad_args", "the listing has no price yet: give --price")
                    PriceTag(amount, currency?.ifEmpty { null } ?: current?.currency ?: ClassifiedTemplates.SATS, if (frequency != null) frequency.ifEmpty { null } else current?.frequency)
                }
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            val text = description?.let { notes.tag(it).message }
            ActionSupport.broadcastLikeTheApp(ctx, ClassifiedTemplates.edit(listing, changes.copy(price = newPrice, description = text)), relays, ::outcome, notes)
        }
    }

    private suspend fun status(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "listing")
        val status =
            when (val raw = args.positional(1, "active|sold").lowercase()) {
                "active" -> StatusTag.STATUS.ACTIVE
                "sold" -> StatusTag.STATUS.SOLD
                else -> return Output.error("bad_args", "status is active or sold, got '$raw'")
            }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (listing, code) = own(ctx, args, ref)
            if (listing == null) return@use code
            ActionSupport.broadcastLikeTheApp(ctx, ClassifiedTemplates.edit(listing, ClassifiedTemplates.Changes(status = status)), relays, { outcome(it) + mapOf("status" to status.value) })
        }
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
                    ),
            )
            0
        }
    }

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
            "shown_in_marketplace" to (listing.isListable() && listing.isInCatalog()),
            "published_at" to listing.publishedAt(),
            "created_at" to listing.createdAt,
        )
    }
}
