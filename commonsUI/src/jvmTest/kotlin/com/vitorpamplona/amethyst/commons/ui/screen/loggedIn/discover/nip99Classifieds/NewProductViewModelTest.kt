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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip99Classifieds

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingPlanner
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopSnapshot
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantOption
import com.vitorpamplona.amethyst.commons.viewmodels.previewAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.rules.ExternalResource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** An edit of a published product keeps its variations, whatever the seller, the relays and the clock do. */
@OptIn(ExperimentalCoroutinesApi::class)
class NewProductViewModelTest {
    @get:Rule
    val mainDispatcher =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() {
                scope.cancel()
                Dispatchers.resetMain()
            }
        }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val accountViewModel = previewAccountViewModel(KeyPair(), scope)
    private val account = accountViewModel.account
    private val me = account.signer.pubKey

    /** The cache holds notes weakly. */
    private val held = ArrayList<Any>()

    private suspend fun until(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(10) }

    private fun keep(event: Event) {
        LocalCache.justConsume(event, null, true)
        held.add(LocalCache.getOrCreateAddressableNote((event as ClassifiedsEvent).address()))
    }

    private var relaysAnswer = true

    private fun composer() =
        NewProductViewModel().also {
            it.init(accountViewModel)
            it.askRelays = { if (relaysAnswer) ShopSnapshot(ShopCatalog.listings(me)) else null }
        }

    /** A shirt in two sizes, published. */
    private suspend fun shirt(): Address {
        val vm = composer()
        vm.edit { copy(title = "Shirt", price = "20", currency = "USD") }
        vm.editOptions(listOf(VariantOption("Size", listOf("S", "M"))))
        vm.form.variants.forEachIndexed { index, row -> vm.editVariant(row.dTag) { copy(stock = "${index + 3}") } }
        val plan = ListingPlanner.plan(vm.form, me)
        keep(account.signer.sign(plan.listing!!))
        plan.variations.forEach { keep(account.signer.sign(it.template)) }
        return plan.address
    }

    private suspend fun opened(address: Address) =
        composer().also { vm ->
            vm.open(address, duplicate = false)
            until { !vm.isLoading && vm.form.title.isNotEmpty() }
        }

    private fun listing(address: Address) = LocalCache.addressables.get(address)?.event as? ClassifiedsEvent

    @Test
    fun renamingAnOptionKeepsEveryVariation() =
        runBlocking {
            val vm = opened(shirt())
            val before = vm.form.variants
            assertEquals(listOf("3", "4"), before.map { it.stock })
            listOf("Siz", "", "S", "Sizes").forEach { typed -> vm.editOptions(vm.form.options.map { it.copy(name = typed) }) }
            assertEquals(before.map { it.dTag to it.stock }, vm.form.variants.map { it.dTag to it.stock })
            assertEquals(listOf("Sizes", "Sizes"), vm.form.variants.map { it.choices.single().key })
        }

    @Test
    fun aCombinationCanBeTakenOut() =
        runBlocking {
            val vm = opened(shirt())
            vm.removeVariant(vm.form.variants.first())
            assertEquals(listOf("M"), vm.form.variants.map { it.label() })
            assertEquals(1, assertNotNull(vm.publish()).removed)
        }

    @Test
    fun leavingWhilePublishingSendsWhatWasOnScreen() =
        runBlocking {
            val address = shirt()
            val vm = opened(address)
            vm.edit { copy(title = "Linen shirt") }
            val gate = CompletableDeferred<String?>()
            vm.iMetaDescription.prepareLinkedImages(listOf("https://example.com/picture"), scope, accountViewModel.mediaUploader, accountViewModel.httpClientBuilder) { gate.await() }
            val publishing = scope.async { vm.publish() }
            until { vm.isPublishing }
            delay(100)
            vm.cancel()
            gate.complete(null)
            val result = assertNotNull(publishing.await())
            assertEquals("Linen shirt", result.listing?.title())
            assertEquals(0, result.removed)
            assertEquals(ListingForm().title, vm.form.title)
        }

    @Test
    fun aDraftOfAnEditWaitsForTheRelays() =
        runBlocking {
            val vm = opened(shirt())
            vm.edit { copy(title = "Linen shirt") }
            vm.sendDraftSync()
            val draft = account.getOrCreateDraftNote(vm.draftTag.current)
            assertNotNull(draft.event)

            relaysAnswer = false
            val again = composer()
            again.editFromDraft(draft)
            until { again.isOffline }
            assertEquals("Linen shirt", again.form.title)
            assertTrue(again.isEditing)
            assertFalse(again.canPost(), "no relay answered: it may miss variations")
            assertEquals(null, again.publish())

            relaysAnswer = true
            again.tryAgain()
            until { !again.isOffline }
            assertTrue(again.canPost())
            assertFalse(again.hasChangedSince)
            assertEquals(2, assertNotNull(again.publish()).published.size)

            // The draft is as it was, and the product is not.
            val stale = composer()
            stale.editFromDraft(draft)
            until { stale.hasChangedSince }
        }

    @Test
    fun aProductIsDeletedWhileNoRelayAnswers() =
        runBlocking {
            val address = shirt()
            val variations = ShopCatalog.variationsOf(assertNotNull(listing(address))).map { it.address() }
            assertEquals(2, variations.size)
            accountViewModel.deleteProduct(assertNotNull(listing(address)))
            // The relays are waited for first.
            withTimeout(30_000) { while ((variations + address).any { listing(it) != null }) delay(20) }
            assertEquals(null, accountViewModel.toastManager.toasts.value)
        }

    @Test
    fun comingBackToTheScreenKeepsWhatWasTyped() =
        runBlocking {
            val first = composer()
            first.edit { copy(title = "Mug", price = "5") }
            first.sendDraftSync()
            val draft = account.getOrCreateDraftNote(first.draftTag.current)
            assertNotNull(draft.event)

            val vm = composer()
            assertTrue(vm.start(draft, null, null))
            until { vm.form.title == "Mug" }
            delay(100)
            vm.edit { copy(title = "Big mug") }
            vm.message.setTextAndPlaceCursorAtEnd("For tea")
            // The screen of a new shipping option closed.
            assertFalse(vm.start(draft, null, "shared text"))
            delay(300)
            assertEquals("Big mug", vm.form.title)
            assertEquals("For tea", vm.message.text.toString())
        }
}
