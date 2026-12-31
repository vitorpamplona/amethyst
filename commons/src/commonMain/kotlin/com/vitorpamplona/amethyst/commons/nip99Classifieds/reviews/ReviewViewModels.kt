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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.marketTrust
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.AccountShopPublisher
import com.vitorpamplona.amethyst.commons.relayClient.event.loaders.potentialRelaysToFindAddress
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ProductReviewEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ReviewSubject
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Fetching reviews (kind 31555) into the cache. */
object ReviewLoader {
    private const val MAX_REVIEWS = 200
    private const val TIMEOUT_MS = 6_000L

    fun filter(subjects: List<ReviewSubject>) = Filter(kinds = listOf(ProductReviewEvent.KIND), tags = mapOf("d" to subjects.map { it.toDTag() }), limit = MAX_REVIEWS)

    /**
     * One each, so none takes the others' room: a busy seller has more reviews than fit, and the
     * product's own few would be left out.
     */
    fun filters(
        subject: ReviewSubject,
        earlier: List<ReviewSubject>,
        merchant: ReviewSubject,
    ): List<Filter> = listOf(listOf(subject), earlier, listOf(merchant)).filter { it.isNotEmpty() }.distinct().map(::filter)

    /**
     * Reviews are looked for where a reviewer sends them: the seller's inbox, the relays the
     * product was found on, and the reader's own. False when none of them answered.
     */
    suspend fun load(
        account: Account,
        subject: ReviewSubject,
        earlier: List<ReviewSubject>,
        merchant: ReviewSubject,
    ): Boolean {
        val seller = LocalCache.getOrCreateUser(subject.seller())
        val product = (subject as? ReviewSubject.Product)?.address?.let { LocalCache.getOrCreateAddressableNote(it) }
        val relays: Set<NormalizedRelayUrl> =
            account.followPlusAllMineWithSearch.flow.value + seller.inboxRelays().orEmpty() + seller.outboxRelays().orEmpty() +
                product?.let { potentialRelaysToFindAddress(LocalCache, it) + it.relays }.orEmpty()
        val questions = filters(subject, earlier, merchant)
        val found =
            account.client.fetchAllWithHooks(relays.associateWith { questions }, idleTimeoutMs = TIMEOUT_MS) { relay, event ->
                LocalCache.justConsume(event, relay, false)
                true
            }
        return found.anyRelayServed
    }

    /** The account's own review of [subject], from its own relays. */
    suspend fun loadOwn(
        account: Account,
        subject: ReviewSubject,
    ) {
        val filter = Filter(kinds = listOf(ProductReviewEvent.KIND), authors = listOf(account.signer.pubKey), tags = mapOf("d" to listOf(subject.toDTag())), limit = 1)
        account.client.fetchAllWithHooks(
            account.outboxRelays.flow.value
                .associateWith { listOf(filter) },
            idleTimeoutMs = TIMEOUT_MS,
        ) { relay, event ->
            LocalCache.justConsume(event, relay, false)
            true
        }
    }
}

/** The reviews of a product and of its seller, for the product page. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReviewsViewModel(
    private val account: Account,
    private val subject: ReviewSubject,
) : ViewModel() {
    /** The product's older listings, once the listing is loaded. */
    private val earlier = MutableStateFlow<List<Address>>(emptyList())

    val isMine: Boolean = subject.seller() == account.signer.pubKey

    val merchant = ReviewSubject.Merchant(subject.seller())

    val board: StateFlow<ReviewBoard> = boardOf(subject, earlier)

    val merchantBoard: StateFlow<ReviewBoard> = boardOf(merchant, MutableStateFlow(emptyList()))

    /** True until the relays answered, or none did. */
    var isLoading by mutableStateOf(true)
        private set

    /** True when no relay answered, so there may be reviews that are not shown. */
    var isOffline by mutableStateOf(false)
        private set

    init {
        reload()
    }

    fun reload() {
        isLoading = true
        viewModelScope.launch(Dispatchers.Default) {
            findEarlier()
            isOffline = !runCatchingCancellable { ReviewLoader.load(account, subject, earlier.value.map { ReviewSubject.Product(it) }, merchant) }.getOrDefault(false)
            isLoading = false
        }
    }

    private fun findEarlier() {
        val product = (subject as? ReviewSubject.Product)?.address?.let { listing(it) } ?: return
        earlier.value = ReviewBoard.earlierVersions(product, ::listing)
    }

    private fun listing(address: Address): ClassifiedsEvent? = LocalCache.getAddressableNoteIfExists(address)?.event as? ClassifiedsEvent

    private fun observe(subjects: List<ReviewSubject>): Flow<List<ProductReviewEvent>> = if (subjects.isEmpty()) flowOf(emptyList()) else LocalCache.observeEvents(ReviewLoader.filter(subjects))

    private fun boardOf(
        about: ReviewSubject,
        older: StateFlow<List<Address>>,
    ): StateFlow<ReviewBoard> =
        older
            .flatMapLatest { versions ->
                combine(
                    observe(listOf(about)),
                    observe(versions.map { ReviewSubject.Product(it) }),
                    account.marketTrust(),
                    account.hiddenUsers.flow,
                ) { current, earlier, trust, hidden ->
                    val me: HexKey = account.signer.pubKey
                    ReviewBoard.of(current + earlier, about, versions, isTrusted = trust.isTrusted, isHidden = hidden::isUserHidden, reader = me)
                }
            }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReviewBoard.EMPTY)
}

/** The review form: a new review, or the account's own one opened again. */
class WriteReviewViewModel(
    private val account: Account,
    val subject: ReviewSubject,
) : ViewModel() {
    var draft by mutableStateOf(ReviewDraft())

    var previous by mutableStateOf<ProductReviewEvent?>(null)
        private set

    /** True while an earlier review of the same thing is looked for: publishing would replace it unseen. */
    var isLoading by mutableStateOf(true)
        private set

    var isPublishing by mutableStateOf(false)
        private set

    private val actions = ReviewActions(AccountShopPublisher(account), account.signer.pubKey)

    private var isTouched = false

    val problem: ReviewProblem? get() = actions.problemOf(subject, draft)

    init {
        viewModelScope.launch(Dispatchers.Default) {
            open()
            runCatchingCancellable { ReviewLoader.loadOwn(account, subject) }
            open()
            isLoading = false
        }
    }

    fun edit(change: (ReviewDraft) -> ReviewDraft) {
        isTouched = true
        draft = change(draft)
    }

    private fun open() {
        val address = Address(ProductReviewEvent.KIND, account.signer.pubKey, subject.toDTag())
        val found = LocalCache.getAddressableNoteIfExists(address)?.event as? ProductReviewEvent ?: return
        if (found.id == previous?.id) return
        previous = found
        if (!isTouched) draft = ReviewDraft.of(found)
    }

    /** Null when it was published. */
    suspend fun publish(): Throwable? = running { actions.publish(subject, draft, previous) }

    suspend fun delete(): Throwable? = running { previous?.let { actions.delete(it) } }

    private suspend fun running(action: suspend () -> Unit): Throwable? {
        isPublishing = true
        return try {
            runCatchingCancellable { action() }.exceptionOrNull()
        } finally {
            isPublishing = false
        }
    }
}
