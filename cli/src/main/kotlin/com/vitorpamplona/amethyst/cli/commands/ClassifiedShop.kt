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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.DeletionActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isInCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isListable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PublishResult
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopPublisher
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantMatrix
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.InactiveClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent

/** `amy`'s side of commons' `SellerActions`: an event counts as sent once a relay took it. */
internal class AmyShopPublisher(
    private val ctx: Context,
    private val extra: Set<NormalizedRelayUrl>,
) : ShopPublisher {
    /** Relays that took each event, by its id. */
    val acceptedBy = HashMap<HexKey, List<String>>()

    override suspend fun <T : Event> send(template: EventTemplate<T>): T {
        PrivateNotes.refuseCitations(ctx, template.tags, template.content)
        val signed = ctx.signer.sign(template)
        deliver(signed, ActionSupport.relaysLikeTheApp(ctx, signed) + extra)
        return signed
    }

    override suspend fun delete(events: List<Event>) {
        val notes = OneShotNoteCache(NoteSupport.access(ctx))
        val held = events.mapNotNull { notes.add(it) }
        val targets = NoteSupport.route(ctx, notes) { it.computeDeletionRelays(held) } + extra
        DeletionActions.delete(events, ctx.signer).forEach { deliver(it, targets) }
    }

    private suspend fun deliver(
        event: Event,
        relays: Set<NormalizedRelayUrl>,
    ) {
        check(relays.isNotEmpty()) { "no relay to publish to" }
        // Stored only once it is out: the next run reads what is published from the store, and would
        // take a refused event for one that needs nothing more.
        val ack = ctx.publish(event, relays, store = false)
        val accepted = ack.filterValues { it.accepted }.keys.map { it.url }
        check(accepted.isNotEmpty()) { "no relay accepted event ${event.id}" }
        ctx.verifyAndStore(event)
        acceptedBy[event.id] = accepted
    }
}

internal object ClassifiedShop {
    /**
     * What this account has under [filter], for a change that must not miss any of it: fails when no
     * relay answered, and when nothing was found although [isExpected] and some relay didn't answer.
     */
    private suspend fun own(
        ctx: Context,
        args: Args,
        filter: Filter,
        what: String,
        isExpected: Boolean = false,
    ): List<Event> {
        val relays = ctx.outboxRelays() + RawEventSupport.relayFlag(args)
        val result = ctx.drainResult(relays.associateWith { listOf(filter) })
        val events = ctx.store.query<Event>(filter)
        val read = OwnLists.of(events.firstOrNull(), result, ctx.dialable(relays))
        if (!read.served) throw CliFailure("fetch_failed", "no relay answered for your $what: nothing was changed. Run it again", read.errorFields())
        if (isExpected && read.unknown) throw CliFailure("fetch_failed", "your $what were not found, and not every relay answered (${read.whoDidNotAnswer()}): nothing was changed. Run it again", read.errorFields())
        return events
    }

    private fun variationFilter(product: ClassifiedsEvent) = Filter(kinds = listOf(ClassifiedsEvent.KIND), authors = listOf(product.pubKey), tags = mapOf("a" to listOf(product.address().toValue())))

    /** The variations of this account's [product], all of which a change has to reach. */
    suspend fun ownVariationsOf(
        ctx: Context,
        args: Args,
        product: ClassifiedsEvent,
    ): List<ClassifiedsEvent> =
        own(ctx, args, variationFilter(product), "product's variations", isExpected = product.productType()?.isVariable() == true)
            .filterIsInstance<ClassifiedsEvent>()
            .filter { VariantMatrix.isVariationOf(it, product) }

    /** The variations of anybody's [product], from its seller's relays. */
    suspend fun variationsOf(
        ctx: Context,
        args: Args,
        product: ClassifiedsEvent,
    ): List<ClassifiedsEvent> =
        ActionSupport
            .collectFrom<Event>(ctx, args, product.pubKey, variationFilter(product))
            .filterIsInstance<ClassifiedsEvent>()
            .filter { VariantMatrix.isVariationOf(it, product) }

    /** This account's inactive copies (kind 30403). */
    suspend fun inactiveOf(
        ctx: Context,
        args: Args,
    ): List<InactiveClassifiedsEvent> =
        own(ctx, args, Filter(kinds = listOf(InactiveClassifiedsEvent.KIND), authors = listOf(ctx.identity.pubKeyHex)), "inactive listings")
            .filterIsInstance<InactiveClassifiedsEvent>()

    suspend fun collectionsOf(
        ctx: Context,
        args: Args,
    ): List<ProductCollectionEvent> =
        own(ctx, args, Filter(kinds = listOf(ProductCollectionEvent.KIND), authors = listOf(ctx.identity.pubKeyHex)), "collections")
            .filterIsInstance<ProductCollectionEvent>()

    /** What came of publishing a product: `partial` (exit 1) when only some of it went out, and [retry] sends the rest. */
    fun emit(
        result: PublishResult,
        publisher: AmyShopPublisher,
        fields: Map<String, Any?> = emptyMap(),
        retry: (ClassifiedsEvent) -> String = { "run it again" },
    ): Int {
        val listing = result.listing ?: return Output.error("rejected", "no relay accepted the listing: nothing else was published")
        val report =
            fields +
                mapOf(
                    "address" to listing.address().toValue(),
                    "event_id" to listing.id,
                    "created_at" to listing.createdAt,
                    "shown_in_marketplace" to (listing.isListable() && listing.isInCatalog()),
                    "accepted_by" to publisher.acceptedBy[listing.id].orEmpty(),
                    "variations" to
                        result.events
                            .filterIsInstance<ClassifiedsEvent>()
                            .filter { it.address() != listing.address() }
                            .map { mapOf("address" to it.address().toValue(), "title" to it.title(), "event_id" to it.id) },
                    "removed" to result.removed,
                    "collections" to result.events.filterIsInstance<ProductCollectionEvent>().map { it.address().normalized().toValue() },
                )
        if (result.isComplete) {
            Output.emit(report)
            return 0
        }
        return Output.error("partial", "not all of the listing, its variations, removals and collections went out: ${retry(listing)}", extra = report + mapOf("failed" to result.failed, "collections_failed" to result.collectionsFailed))
    }
}
