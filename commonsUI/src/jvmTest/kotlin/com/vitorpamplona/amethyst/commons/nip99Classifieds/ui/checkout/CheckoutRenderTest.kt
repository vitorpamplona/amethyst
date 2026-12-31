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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ProductViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingPageHeader
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders.pay.PayOrderContent
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.layouts.NavigationStyle
import com.vitorpamplona.amethyst.commons.ui.layouts.ScreenLayoutSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** Draws the ways to buy into `commonsUI/build/open-markets/`: on a phone and on a wide window, dark and light. */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckoutRenderTest {
    private val outDir = File("build/open-markets").apply { mkdirs() }
    private val kit = CheckoutUiKit()
    private val nav = mockk<INav>(relaxed = true)

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @Test
    fun productPages() {
        val page = kit.page(kit.shirt).apply { pick("Color", "Orange") }
        renderAll("buy-product") { avm -> Product(page, kit.shirt, avm) }
        renderAll("buy-product-digital-ios") { avm ->
            val file = kit.listing("file", "Field recordings", arrayOf("price", "21000", "SATS"), arrayOf("type", "simple", "digital"))
            Product(kit.page(file, sellsDigitalGoods = false), file, avm)
        }
    }

    @Composable
    private fun Product(
        page: ProductViewModel,
        listing: ClassifiedsEvent,
        accountViewModel: AccountViewModel,
    ) {
        LocalCache.justConsume(listing, null, true)
        val note = LocalCache.getOrCreateAddressableNote(listing.address())
        // As the note's screen hosts it: the bar only on a phone.
        CompositionLocalProvider(LocalProductPage provides page) {
            Column {
                Box(Modifier.weight(1f)) { ListingPageHeader(page, note, accountViewModel, nav) }
                if (!LocalScreenLayout.current.isLargeScreen) ProductBottomBar(page, note, accountViewModel, nav)
            }
        }
    }

    @Test
    fun checkouts() {
        renderAll("buy-checkout") { avm -> CheckoutScreen(kit.checkout(kit.mug), avm, nav) }
        val placed =
            kit.checkout(kit.mug).apply {
                setDelivery(state.value.delivery.copy(name = "Ann", line1 = "1 Main St", city = "Miami", country = "US"))
                submit()
            }
        assertTrue(placed.state.value.order != null, "the order was not placed: ${placed.state.value.missing}")
        renderAll("buy-placed") { avm -> CheckoutScreen(placed, avm, nav) }
    }

    @Test
    fun payments() {
        kit.askForPayment(asked = 45_000)
        val payment = kit.payment()
        renderAll("buy-pay") { avm ->
            val state by payment.state.collectAsState()
            PayOrderContent(state, payment, avm, nav, {})
        }
    }

    private fun renderAll(
        name: String,
        content: @Composable (AccountViewModel) -> Unit,
    ) {
        for ((size, width, height) in listOf(Triple("phone", 480, 1400), Triple("wide", 1200, 1000))) {
            for (dark in listOf(true, false)) render("$name-$size-${if (dark) "dark" else "light"}", width, height, dark, content)
        }
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        dark: Boolean,
        content: @Composable (AccountViewModel) -> Unit,
    ) {
        val layout = if (width < 600) ScreenLayoutSpec.Phone else ScreenLayoutSpec(NavigationStyle.PERMANENT_DRAWER, hasRoomForNotificationPanel = false)
        val scene =
            ImageComposeScene(width = width, height = height, density = Density(1f)) {
                AmethystPreviewTheme(dark = dark) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        CompositionLocalProvider(LocalScreenLayout provides layout) { content(mockAccountViewModel()) }
                    }
                }
            }
        try {
            var image = scene.render(0)
            repeat(SETTLE_FRAMES) { frame ->
                Thread.sleep(FRAME_MILLIS)
                image = scene.render((frame + 1) * FRAME_MILLIS * 1_000_000L)
            }
            File(outDir, "$name.png").writeBytes((image.encodeToData(EncodedImageFormat.PNG) ?: error("could not encode")).bytes)
            val pixels = image.peekPixels() ?: error("no pixels")
            val distinct = HashSet<Int>()
            for (y in 0 until image.height step 7) for (x in 0 until image.width step 7) distinct += pixels.getColor(x, y)
            assertTrue(distinct.size > 12, "$name rendered almost nothing (${distinct.size} colours)")
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val SETTLE_FRAMES = 6
        const val FRAME_MILLIS = 80L
    }
}
