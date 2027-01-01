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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTemplates
import com.vitorpamplona.amethyst.commons.ui.components.LocalRemoteMediaGate
import com.vitorpamplona.amethyst.commons.ui.components.RemoteMediaGate
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Which pictures an order card asks for: whoever hosts one learns the reader's address. */
@OptIn(ExperimentalCoroutinesApi::class, DelicateCoilApi::class)
class OrderCardPictureTest {
    private val stranger = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"

    /** Who [mockAccountViewModel] is. */
    private val me = "989c3734c46abac7ce3ce229971581a5a6ee39cdd6aa7261a55823fa7f8c4799"
    private val asked = CopyOnWriteArraySet<String>()
    private val held = ArrayList<Any>()

    @BeforeTest
    fun start() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val record =
            Interceptor { chain ->
                asked += chain.request.data.toString()
                ErrorResult(null, chain.request, IllegalStateException("no network in this test"))
            }
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(PlatformContext.INSTANCE).components { add(record) }.build())
    }

    @AfterTest
    fun stop() {
        SingletonImageLoader.reset()
        Dispatchers.resetMain()
    }

    @Test
    fun myOwnListingShowsItsPicture() {
        assertEquals(setOf("https://mine.example/a.png"), picturesOf(me, "https://mine.example/a.png", RemoteMediaGate.OPEN))
    }

    @Test
    fun aMessageRequestLoadsNothing() {
        assertEquals(emptySet(), picturesOf(me, "https://mine.example/b.png", RemoteMediaGate.HELD))
    }

    @Test
    fun aPictureOnTheReadersOwnMachineIsNotAskedFor() {
        assertEquals(emptySet(), picturesOf(me, "http://localhost:4173/d.png", RemoteMediaGate.OPEN))
    }

    @Test
    fun aListingOfSomebodyElseLoadsNothing() {
        assertEquals(emptySet(), picturesOf(stranger, "https://stranger.example/c.png", RemoteMediaGate.OPEN))
    }

    @Test
    fun onlyMyOwnListingIsLookedUp() {
        // Looking an address up starts with its note, which the relays are then asked for.
        val mine = Address(ClassifiedsEvent.KIND, me, "looked-up")
        show(orderOf(mine)) { assertNotNull(LocalCache.getAddressableNoteIfExists(mine)) }
        val theirs = Address(ClassifiedsEvent.KIND, stranger, "looked-up")
        show(orderOf(theirs)) { assertNull(LocalCache.getAddressableNoteIfExists(theirs)) }
    }

    /** What the card of a stranger's order to me fetches, when it names a listing of [lister]. */
    private fun picturesOf(
        lister: String,
        image: String,
        gate: RemoteMediaGate,
    ): Set<String> {
        val address = Address(ClassifiedsEvent.KIND, lister, "picture-${image.hashCode()}")
        held += LocalCache.getOrCreateAddressableNote(address)
        val tags = arrayOf(arrayOf("d", address.dTag), arrayOf("title", "Lamp"), arrayOf("image", image), arrayOf("price", "21000", "SATS"))
        val id = image.hashCode().toUInt().toString(16)
        LocalCache.justConsume(ClassifiedsEvent(id.padStart(64, '0'), lister, TimeUtils.now(), tags, "", "22".repeat(64)), null, true)
        show(orderOf(address), gate)
        return asked.filterTo(HashSet()) { it == image }
    }

    /** A stranger's order to me for the listing at [address]. */
    private fun orderOf(address: Address): OrderCreationEvent {
        // Quartz writes no order for somebody else's product, but nothing stops a stranger from sending one.
        val honest = OrderTemplates.order(OrderDraft(me, listOf(OrderItemTag(Address(address.kind, me, address.dTag), 1)), 21_000, orderId = "p1"), TimeUtils.now())
        val forged = honest.tags.map { tag -> tag.map { it.replace(":$me:", ":${address.pubKeyHex}:") }.toTypedArray() }.toTypedArray()
        val order = RumorAssembler.assembleRumor<OrderCreationEvent>(stranger, honest.createdAt, honest.kind, forged, honest.content)

        assertEquals(address, order.items().single().address)
        return order
    }

    /** Draws the card of [order] for a while, then runs [check] while it still shows. */
    private fun show(
        order: OrderCreationEvent,
        gate: RemoteMediaGate = RemoteMediaGate.OPEN,
        check: () -> Unit = {},
    ) {
        val nav = mockk<INav>(relaxed = true)
        val scene =
            ImageComposeScene(width = 800, height = 400, density = Density(1f)) {
                ThemeComparisonRow {
                    CompositionLocalProvider(LocalRemoteMediaGate provides gate) { OrderMessageCard(order, false, mockAccountViewModel(), nav) }
                }
            }
        try {
            repeat(10) { frame ->
                scene.render(frame * 60_000_000L)
                Thread.sleep(60)
            }
            check()
        } finally {
            scene.close()
        }
    }
}
