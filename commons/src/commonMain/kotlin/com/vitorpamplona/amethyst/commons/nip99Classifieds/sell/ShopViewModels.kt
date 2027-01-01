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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.sell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.composer.EditedEvent
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.CollectionTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ShippingTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.metadata.tags.PaymentPreference
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.InactiveClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Everything the account sells, live. Holds the events: the cache alone would let them go. */
class MyShopViewModel(
    val account: Account,
) : ViewModel() {
    private val seller = account.signer.pubKey

    val listings: StateFlow<List<ClassifiedsEvent>> = own(ClassifiedsEvent.KIND)
    private val inactive: StateFlow<List<InactiveClassifiedsEvent>> = own(InactiveClassifiedsEvent.KIND)
    val products: StateFlow<List<ShopProduct>> = combine(listings, inactive, ShopCatalog::products).flowOn(Dispatchers.Default).state()
    val collections: StateFlow<List<ProductCollectionEvent>> = own(ProductCollectionEvent.KIND)
    val shippingOptions: StateFlow<List<ShippingOptionEvent>> = own(ShippingOptionEvent.KIND)

    /** Null while the profile isn't known, and then it can't be written either. */
    val paymentPreference: StateFlow<PaymentPreference?> =
        account.userMetadata
            .getUserMetadataFlow()
            .map { account.userMetadata.getUserMetadataEvent()?.paymentPreference() }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** True until the relays answered, or none did. */
    var isLoading by mutableStateOf(true)
        private set

    /** True when no relay could be read, so what is shown may not be everything. */
    var isOffline by mutableStateOf(false)
        private set

    init {
        reload()
    }

    fun reload() {
        isLoading = true
        viewModelScope.launch(Dispatchers.Default) {
            val answered = runCatchingCancellable { ShopCatalog.load(account) }.getOrDefault(false)
            isOffline = !answered
            isLoading = false
        }
    }

    /**
     * Writes the preference into the newest profile, asked of the relays first: a stale copy would
     * undo a change made on another device. False when no relay answered or there is no profile.
     */
    suspend fun setPaymentPreference(preference: PaymentPreference): Boolean {
        val latest = ShopCatalog.loadProfile(account) ?: return false
        if (latest.paymentPreferenceCode() == preference.code) return true
        account.sendLiterallyEverywhere(account.signer.sign(MetadataEvent.updatePaymentPreference(latest, preference, TimeUtils.nextCreatedAt(latest.createdAt))))
        return true
    }

    private fun <T : Event> own(kind: Int): StateFlow<List<T>> =
        LocalCache
            .observeEvents<T>(Filter(kinds = listOf(kind), authors = listOf(seller)))
            .flowOn(Dispatchers.Default)
            .state()

    private fun <T> Flow<List<T>>.state(): StateFlow<List<T>> = stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
}

/** The shipping option editor: a new one, or an edit that keeps what the form doesn't show. */
class ShippingEditorViewModel(
    private val account: Account,
) : ViewModel() {
    var form by mutableStateOf(ShippingForm())
    var isPublishing by mutableStateOf(false)
        private set

    /** The form as it was filled: an edit writes what differs from it. */
    private var before = form
    private val edited = EditedEvent({ it as? ShippingOptionEvent })

    val isEditing: Boolean get() = edited.isEditing

    /** The option as it stands, for the delete button. */
    fun current(): ShippingOptionEvent? = edited.newest()

    fun open(dTag: String) {
        edited.open(Address(ShippingOptionEvent.KIND, account.signer.pubKey, dTag))?.let {
            form = ShippingForm.of(it)
            before = form
        }
    }

    fun canPublish() = !isPublishing && !edited.isMissing && form.problems().isEmpty()

    suspend fun publish(): ShippingOptionEvent? {
        if (!canPublish()) return null
        isPublishing = true
        try {
            val now = edited.newest()
            val template = if (now == null) ShippingTemplates.create(form.toDetails()) else ShippingTemplates.edit(now, form.toDetails(), before = before.toDetails())
            return runCatchingCancellable { account.signAndComputeBroadcast(template) }.getOrNull()
        } finally {
            isPublishing = false
        }
    }
}

/** A collection as its seller types it. */
data class CollectionForm(
    val title: String = "",
    val summary: String = "",
    val description: String = "",
    val image: String = "",
    val products: List<Address> = emptyList(),
    val shipping: List<Address> = emptyList(),
) {
    /**
     * What changed since [before], for an edit that goes over [now]: products and shipping options
     * another device added or took out meanwhile stay that way.
     */
    fun toDetails(
        before: CollectionForm? = null,
        now: CollectionForm? = before,
    ) = CollectionTemplates.Details(
        title = title,
        description = description.takeIf { it != before?.description },
        summary = summary.takeIf { it != before?.summary },
        image = image.takeIf { it != before?.image },
        products = products.takeIf { it != before?.products }?.changedOver(before?.products, now?.products),
        shipping = shipping.takeIf { it != before?.shipping }?.changedOver(before?.shipping, now?.shipping),
    )

    /** What was added to [before] and taken out of it to make this list, done to [now]. */
    private fun List<Address>.changedOver(
        before: List<Address>?,
        now: List<Address>?,
    ): List<Address> {
        if (before == null || now == null || before == now) return this
        return (now.filter { it !in before || it in this } + filter { it !in before }).distinct()
    }

    companion object {
        fun of(collection: ProductCollectionEvent) =
            CollectionForm(
                title = collection.title().orEmpty(),
                summary = collection.summary().orEmpty(),
                description = collection.content,
                image = collection.image().orEmpty(),
                products = collection.products().map { it.normalized() }.distinct(),
                shipping =
                    collection
                        .shippingOptions()
                        .map { it.address.normalized() }
                        .filter { it.kind == ShippingOptionEvent.KIND }
                        .distinct(),
            )
    }
}

class CollectionEditorViewModel(
    val account: Account,
) : ViewModel() {
    var form by mutableStateOf(CollectionForm())
    var isPublishing by mutableStateOf(false)
        private set

    /** A picture is on its way: saving now would publish the collection without it. */
    var isUploading by mutableStateOf(false)

    private var before: CollectionForm? = null
    private val edited = EditedEvent({ it as? ProductCollectionEvent })

    val isEditing: Boolean get() = edited.isEditing

    fun current(): ProductCollectionEvent? = edited.newest()

    fun open(dTag: String) {
        edited.open(Address(ProductCollectionEvent.KIND, account.signer.pubKey, dTag))?.let {
            form = CollectionForm.of(it)
            before = form
        }
    }

    fun toggleProduct(address: Address) {
        form = form.copy(products = if (address in form.products) form.products - address else form.products + address)
    }

    fun toggleShipping(address: Address) {
        form = form.copy(shipping = if (address in form.shipping) form.shipping - address else form.shipping + address)
    }

    fun canPublish() = !isPublishing && !isUploading && !edited.isMissing && form.title.isNotBlank()

    suspend fun publish(): ProductCollectionEvent? {
        if (!canPublish()) return null
        isPublishing = true
        try {
            val now = edited.newest()
            val template = if (now == null) CollectionTemplates.create(form.toDetails()) else CollectionTemplates.edit(now, form.toDetails(before, CollectionForm.of(now)))
            return runCatchingCancellable { account.signAndComputeBroadcast(template) }.getOrNull()
        } finally {
            isPublishing = false
        }
    }
}
