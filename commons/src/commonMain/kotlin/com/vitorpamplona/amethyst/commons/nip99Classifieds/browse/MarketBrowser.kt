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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.browse

import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.feeds.FeedState
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.relayClient.event.loaders.filterMissingAddressables
import com.vitorpamplona.amethyst.commons.relayClient.event.loaders.potentialRelaysToFindAddress
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.mapOfSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

/** Who the reader trusts, for [MarketContext]. */
class MarketTrust(
    val rankOf: (HexKey) -> Int?,
    val isTrusted: (HexKey) -> Boolean,
)

/** Followed, or let through by the reader's Web of Trust when there is one. */
fun Account.marketTrust(): Flow<MarketTrust> =
    combine(trustVerdicts, kind3FollowList.flow) { verdicts, _ ->
        MarketTrust(rankOf = verdicts::rankOf, isTrusted = { verdicts.explain(it).isKnown ?: isFollowing(it) })
    }

/** Where [MarketBrowser] gets everything that isn't a listing already loaded. */
interface MarketSource {
    /** Every listing loaded for the chosen list, sold ones included. */
    val listings: Flow<List<Note>>
    val trust: Flow<MarketTrust>

    /** Emits when the relays to ask change. */
    val relays: Flow<Any?>

    fun parentNote(address: Address): Note?

    /** What to ask the relays for older listings that fit [filters]. */
    fun history(filters: MarketFilters): List<RelayBasedFilter>

    /** Finds the shipping events [products] point at, keeping what [known] already has. */
    suspend fun shipping(
        products: List<ClassifiedsEvent>,
        known: ShippingCatalog,
    ): ShippingCatalog
}

/**
 * The marketplace as one shopper left it: the filters, the grid they make of what is loaded, and
 * the pages still to fetch. It lives as long as the account's feeds, so leaving the screen and
 * coming back keeps the filters; closing the app doesn't.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MarketBrowser(
    private val source: MarketSource,
    private val pager: MarketPager,
    private val scope: CoroutineScope,
) {
    private val mutableFilters = MutableStateFlow(MarketFilters())
    val filters: StateFlow<MarketFilters> = mutableFilters.asStateFlow()

    private val shipping = MutableStateFlow(ShippingCatalog())

    /** Bumps when a listing already shown has a new version: the list of notes is the same one. */
    private val versions = MutableStateFlow(0)

    /** The tiles the shopper scrolled past, which stay put while more are loaded. */
    @Volatile
    private var scrolledPast = 0

    @Volatile
    private var lastView = MarketView.EMPTY

    val paging: StateFlow<MarketPager.State> = pager.state

    val view: StateFlow<MarketView> =
        combine(source.listings, mutableFilters, source.trust, shipping, versions) { items, filters, trust, catalog, _ ->
            Input(items, filters, trust, catalog)
        }.map { input ->
            val before = lastView
            val keep = if (before.filters == input.filters) before.tiles.take(scrolledPast).map { it.note } else emptyList()
            MarketView.of(input.items, input.filters, MarketContext(source::parentNote, input.trust.rankOf, input.trust.isTrusted, input.shipping), keep).also { lastView = it }
        }.flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), MarketView.EMPTY)

    private class Input(
        val items: List<Note>,
        val filters: MarketFilters,
        val trust: MarketTrust,
        val shipping: ShippingCatalog,
    )

    fun update(change: (MarketFilters) -> MarketFilters) = mutableFilters.update(change)

    fun clear() = update { it.cleared() }

    /** The first tile on screen: nothing before it moves, and at the top everything may. */
    fun scrolledTo(firstVisible: Int) {
        scrolledPast = firstVisible
    }

    /** Some of [notes] may be a new version of a listing on the grid. */
    fun onNewNotes(notes: Set<Note>) {
        if (notes.any { it.event is ClassifiedsEvent }) versions.update { it + 1 }
    }

    /** What was loaded was let go, so it has to be asked for again. */
    fun forgetPages() = pager.reset()

    /**
     * While the screen is open: looks further back until the filters have something to show, so a
     * narrow filter doesn't pass for an empty market. It stops after [MAX_ROUNDS] pages and leaves
     * the rest to [lookFurther], since a rare thing could mean reading every relay to its end.
     */
    suspend fun keepFilled() {
        combine(mutableFilters, source.relays) { filters, _ -> filters }.debounce(SETTLE_MS).collectLatest { now ->
            fill(now, ENOUGH)
        }
    }

    /** While the screen is open: finds the shipping the listings point at, when a country is asked for. */
    suspend fun keepShippingKnown() {
        combine(mutableFilters.map { it.shipsTo != null }, source.listings) { wanted, items -> if (wanted) items else null }
            .debounce(SETTLE_MS)
            .collectLatest { items ->
                if (items == null) return@collectLatest
                val products = items.mapNotNull { it.event as? ClassifiedsEvent }.filter { it.shippingOptions().isNotEmpty() }
                if (products.isNotEmpty()) shipping.value = source.shipping(products, shipping.value)
            }
    }

    private val furtherLock = Mutex()

    /** The next pages, for a shopper near the end of the grid or who asked to look further. */
    fun lookFurther() {
        scope.launch(Dispatchers.Default) {
            // Asked again at every frame of a scroll: one at a time is plenty.
            if (!furtherLock.tryLock()) return@launch
            try {
                fill(mutableFilters.value, lastView.tiles.size + MORE)
            } finally {
                furtherLock.unlock()
            }
        }
    }

    private suspend fun fill(
        filters: MarketFilters,
        wanted: Int,
    ) {
        repeat(MAX_ROUNDS) {
            if (view.first { it.filters == filters }.tiles.size >= wanted || mutableFilters.value != filters) return
            if (!pager.loadMore(source.history(filters))) return
            // The listings reach the feed in bundles.
            delay(SETTLE_MS)
        }
    }

    companion object {
        /** About two screens of a wide window. */
        private const val ENOUGH = 24
        private const val MORE = 12
        private const val MAX_ROUNDS = 6
        private const val SETTLE_MS = 700L

        fun of(
            account: Account,
            feed: FeedContentState,
            scope: CoroutineScope,
        ) = MarketBrowser(
            source = AccountMarketSource(account, feed),
            pager = MarketPager(account.client) { event, relay -> account.cache.justConsume(event, relay, false) },
            scope = scope,
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class AccountMarketSource(
    private val account: Account,
    feed: FeedContentState,
) : MarketSource {
    override val listings: Flow<List<Note>> =
        feed.feedContent.flatMapLatest { state -> if (state is FeedState.Loaded) state.feed.map { it.list } else flowOf(emptyList()) }

    override val trust: Flow<MarketTrust> = account.marketTrust()

    override val relays: Flow<Any?> = combine(account.liveProductsFollowListsPerRelay, account.marketStore.flow.map { it.relays }) { selection, choice -> selection to choice }

    override fun parentNote(address: Address): Note? = account.cache.getAddressableNoteIfExists(address)

    override fun history(filters: MarketFilters): List<RelayBasedFilter> =
        makeMarketHistoryFilters(
            selection = account.liveProductsFollowListsPerRelay.value,
            filters = filters,
            marketRelays =
                account.marketStore.flow.value.relays
                    .relays(),
            searchRelays = account.searchOnlyRelays(),
        )

    private val asking = Mutex()
    private val asked = HashSet<Address>()

    override suspend fun shipping(
        products: List<ClassifiedsEvent>,
        known: ShippingCatalog,
    ): ShippingCatalog =
        asking.withLock {
            val collections = HashMap(known.collections)
            val options = HashMap(known.options)

            fun read(addresses: Set<Address>) =
                addresses.forEach { address ->
                    when (val event = account.cache.getAddressableNoteIfExists(address)?.event) {
                        is ProductCollectionEvent -> collections[address] = event
                        is ShippingOptionEvent -> options[address] = event
                    }
                }

            val named = products.flatMapTo(LinkedHashSet()) { product -> product.shippingOptions().map { it.address.normalized() } }
            val namedNotes = find(named)
            read(named)
            // A product may take the options of a collection instead of naming its own.
            val shared = named.mapNotNull { collections[it] }.flatMapTo(LinkedHashSet()) { collection -> collection.shippingOptions().map { it.address.normalized() } }
            val sharedNotes = find(shared)
            read(shared)
            Log.d("MarketBrowser") { "Looked for ${namedNotes.size + sharedNotes.size} shipping events, have ${options.size}" }
            ShippingCatalog(options, collections)
        }

    /**
     * Asks once for each: an option nobody has is not looked for at every new listing. The notes
     * are returned to be held, since the cache alone would let them go before they are read.
     */
    private suspend fun find(addresses: Set<Address>): List<AddressableNote> {
        val missing = addresses.filter { it !in asked && account.cache.getAddressableNoteIfExists(it)?.event == null }.take(MAX_LOOKUPS)
        if (missing.isEmpty()) return emptyList()
        asked.addAll(missing)
        val notes = missing.map { account.cache.getOrCreateAddressableNote(it) }
        val default = account.followPlusAllMineWithSearch.flow.value
        val byRelay = mapOfSet { notes.forEach { note -> potentialRelaysToFindAddress(account.cache, note).ifEmpty { default }.forEach { add(it, note.address) } } }
        val filters = filterMissingAddressables(byRelay).groupBy({ it.relay }, { it.filter })
        account.client.fetchAllWithHooks(filters, idleTimeoutMs = 6_000) { relay, event ->
            account.cache.justConsume(event, relay, false)
            true
        }
        return notes
    }

    private companion object {
        const val MAX_LOOKUPS = 300
    }
}
