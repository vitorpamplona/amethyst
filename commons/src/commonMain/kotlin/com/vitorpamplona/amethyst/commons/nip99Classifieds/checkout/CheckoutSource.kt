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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip89AppHandlers.PlatformType
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip89AppHandlers.recommendation.AppRecommendationEvent
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.ShippingOptionTag
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/** Finds what a checkout needs besides the listing. Suspends while relays answer; what they don't have is left out. */
interface CheckoutSource {
    /** [product] is the listing the seller's app should open. */
    suspend fun seller(product: ClassifiedsEvent): SellerInfo

    /** The variations of a `variable` listing, all its seller's own. Empty for any other. */
    suspend fun variationsOf(product: ClassifiedsEvent): List<ClassifiedsEvent>

    /** The `variable` listing [product] is a variation of, when the same seller has it. */
    suspend fun parentOf(product: ClassifiedsEvent): ClassifiedsEvent? = null

    suspend fun shippingFor(products: List<ClassifiedsEvent>): ShippingCatalog
}

/** From the account's cache, and from the seller's relays for what is not there. */
class AccountCheckoutSource(
    private val account: Account,
    private val timeoutMs: Long = 8_000,
    /** How long a page waits to know how the seller sells. */
    private val sellerTimeoutMs: Long = 5_000,
) : CheckoutSource {
    override suspend fun seller(product: ClassifiedsEvent): SellerInfo {
        val pubkey = product.pubKey
        val recommendation = AppRecommendationEvent.createAddress(pubkey, ClassifiedsEvent.KIND)
        val aboutThem =
            arrayOf(
                Filter(kinds = PROFILE_KINDS, authors = listOf(pubkey)),
                Filter(kinds = listOf(AppRecommendationEvent.KIND), authors = listOf(pubkey), tags = mapOf("d" to listOf(recommendation.dTag))),
            )
        // Each relay by itself: their own are known once any of the others has their relay list.
        askAndFollow(
            timeoutMs = sellerTimeoutMs,
            wanted = { (relaysOf(pubkey) + account.indexRelays()).map { it to null }.toSet() + missingApps(recommendation) },
            ask = { (relay, app) -> if (app == null) fetch(listOf(relay), *aboutThem) else fetch(listOf(relay), filterOf(app)) },
        )

        val profile = cached<MetadataEvent>(MetadataEvent.createAddress(pubkey))
        val user = account.cache.getOrCreateUser(pubkey)
        return SellerInfo(
            pubkey = pubkey,
            preference = profile?.paymentPreference() ?: SellerInfo(pubkey).preference,
            statesPreference = profile?.paymentPreferenceCode() != null,
            lightningAddress =
                user
                    .metadataOrNull()
                    ?.flow
                    ?.value
                    ?.info
                    ?.lud16
                    ?.trim()
                    ?.ifEmpty { null },
            ecashMints =
                cached<NutzapInfoEvent>(NutzapInfoEvent.createAddress(pubkey))
                    ?.mints()
                    ?.filter { mint -> mint.units.isEmpty() || mint.units.any { it.equals("sat", ignoreCase = true) } }
                    ?.map { it.mintUrl }
                    .orEmpty(),
            app = appOf(recommendation, product),
            hasMessageRelays = user.dmInboxRelaysStrict() != null,
            isLoaded = profile != null,
        )
    }

    private fun appsIn(recommendation: Address) = cached<AppRecommendationEvent>(recommendation)?.recommendedApps(PlatformType.WEB).orEmpty().take(MAX_APPS)

    /** The apps the seller recommends that aren't in the cache, and where they may be. */
    private fun missingApps(recommendation: Address): Set<Pair<NormalizedRelayUrl, Address?>> =
        appsIn(recommendation)
            .filter { cached<AppDefinitionEvent>(it.address.normalized()) == null }
            .flatMapTo(HashSet()) { app ->
                (relaysOf(recommendation.pubKeyHex) + relaysOf(app.address.pubKeyHex) + listOfNotNull(app.relay)).map { it to app.address }
            }

    /** The first app the seller recommends that has a web page for a listing. */
    private fun appOf(
        recommendation: Address,
        product: ClassifiedsEvent,
    ): SellerApp? =
        appsIn(recommendation).firstNotNullOfOrNull { app ->
            val definition = cached<AppDefinitionEvent>(app.address.normalized()) ?: return@firstNotNullOfOrNull null
            val url = definition.linkTo(product.address(), PlatformType.WEB, relaysOf(product.pubKey).firstOrNull()) ?: return@firstNotNullOfOrNull null
            // It opens in a browser with a page that asks for money: never over plain http.
            if (!url.startsWith("https://", ignoreCase = true)) return@firstNotNullOfOrNull null
            SellerApp(definition.appMetaData()?.let { it.displayName?.ifBlank { null } ?: it.name?.ifBlank { null } }, url)
        }

    override suspend fun variationsOf(product: ClassifiedsEvent): List<ClassifiedsEvent> {
        if (product.productType()?.isVariable() != true) return emptyList()
        val self = product.address()
        val fetched = fetch(relaysOf(product.pubKey), Filter(kinds = listOf(ClassifiedsEvent.KIND), authors = listOf(product.pubKey), tags = mapOf("a" to listOf(self.toValue())), limit = MAX_VARIATIONS))
        val known =
            account.cache.addressables
                .filterIntoSet(ClassifiedsEvent.KIND, product.pubKey) { _, note -> note.event is ClassifiedsEvent }
                .map { it.event }
        return (known + fetched.map { account.cache.getAddressableNoteIfExists((it as? ClassifiedsEvent)?.address() ?: return@map null)?.event })
            .filterIsInstance<ClassifiedsEvent>()
            .filter { it.pubKey == product.pubKey && it.parentProduct()?.normalized() == self }
            .distinctBy { it.address() }
            .sortedWith(compareBy({ it.title() ?: "" }, { it.dTag() }))
    }

    override suspend fun parentOf(product: ClassifiedsEvent): ClassifiedsEvent? {
        val address = product.parentProduct()?.normalized()?.takeIf { it.pubKeyHex == product.pubKey } ?: return null
        return load<ClassifiedsEvent>(listOf(address))[address]?.takeIf { it.productType()?.isVariable() == true }
    }

    override suspend fun shippingFor(products: List<ClassifiedsEvent>): ShippingCatalog {
        val direct =
            products
                .flatMap { it.shippingOptions() }
                .map { it.address.normalized() }
                .distinct()
                .take(MAX_OPTIONS)
        val collections = load<ProductCollectionEvent>(direct.filter { it.kind == ProductCollectionEvent.KIND })
        val shared =
            collections.values
                .flatMap { it.shippingOptions() }
                .map(ShippingOptionTag::address)
                .map { it.normalized() }
        val options = load<ShippingOptionEvent>((direct + shared).filter { it.kind == ShippingOptionEvent.KIND }.distinct().take(MAX_OPTIONS))
        return ShippingCatalog(options, collections)
    }

    /** Asks for every one, cached or not: a price that changed since would be a wrong total. */
    private suspend inline fun <reified T> load(addresses: List<Address>): Map<Address, T> {
        addresses.groupBy { it.pubKeyHex }.forEach { (author, theirs) ->
            fetch(relaysOf(author), *theirs.groupBy { it.kind }.map { (kind, some) -> Filter(kinds = listOf(kind), authors = listOf(author), tags = mapOf("d" to some.map { it.dTag })) }.toTypedArray())
        }
        return addresses.mapNotNull { address -> cached<T>(address)?.let { address to it } }.toMap()
    }

    private inline fun <reified T> cached(address: Address): T? = account.cache.getAddressableNoteIfExists(address)?.event as? T

    private fun filterOf(address: Address) = Filter(kinds = listOf(address.kind), authors = listOf(address.pubKeyHex), tags = mapOf("d" to listOf(address.dTag)))

    private fun relaysOf(pubkey: HexKey): Set<NormalizedRelayUrl> {
        val user = account.cache.getUserIfExists(pubkey)
        return (user?.outboxRelays().orEmpty().take(MAX_RELAYS) + listOfNotNull(user?.bestRelayHint())).toSet().ifEmpty { account.indexRelays() }
    }

    /** Into the cache, which checks the signatures and keeps the newest version of each. */
    private suspend fun fetch(
        relays: Collection<NormalizedRelayUrl>,
        vararg filters: Filter,
    ) = runCatchingCancellable {
        account.client
            .fetchAll(filters = relays.toSet().associateWith { filters.toList() }, idleTimeoutMs = timeoutMs)
            .onEach { account.cache.justConsume(it, null, false) }
    }.getOrDefault(emptyList())

    companion object {
        private val PROFILE_KINDS = listOf(MetadataEvent.KIND, AdvertisedRelayListEvent.KIND, DmRelayListEvent.KIND, NutzapInfoEvent.KIND)
        private const val MAX_RELAYS = 5
        private const val MAX_APPS = 5
        private const val MAX_OPTIONS = 100
        private const val MAX_VARIATIONS = 200
    }
}
