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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderClassifieds
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip99Classifieds.RenderClassifiedsThumb
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.utils.EventFactory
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
import kotlin.test.assertEquals

/** The worst listings, collections, shipping options and reviews anybody can write, on screen. Pictures go to `build/open-markets-hostile/`. */
@OptIn(ExperimentalCoroutinesApi::class)
class HostileMarketRenderTest {
    private val outDir = File("build/open-markets-hostile").apply { mkdirs() }
    private val held = ArrayList<Note>()
    private val author = "a7".repeat(32)
    private var made = 0

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun resetMainDispatcher() = Dispatchers.resetMain()

    private fun put(
        kind: Int,
        d: String,
        vararg tags: Array<String>,
        content: String = "",
    ): Note {
        val event = EventFactory.create<Event>("%064x".format(0x5712E55000L + ++made), author, 1_792_000_000L + made, kind, arrayOf(arrayOf("d", d), *tags), content, "22".repeat(64))
        val note = LocalCache.getOrCreateAddressableNote((event as AddressableEvent).address())
        LocalCache.justConsume(event, null, true)
        held += note
        return note
    }

    private val long = "x".repeat(50_000)
    private val stacked = "Z" + "\u0301\u0335\u0489".repeat(2_000)
    private val rtl = "\u202Egnp.exe\u202C \u05D0\u05D1\u05D2 \u0007\u0000 \u0663\u0664"

    private fun listings(): List<Note> =
        listOf(
            put(30402, "worst-long", arrayOf("title", long), arrayOf("summary", long), arrayOf("price", "9".repeat(400), long), arrayOf("location", long), arrayOf("t", long), arrayOf("spec", long, long), content = long),
            put(30402, "worst-rtl", arrayOf("title", rtl), arrayOf("summary", rtl), arrayOf("price", "-1", rtl), arrayOf("spec", rtl, rtl), arrayOf("condition", rtl), content = rtl),
            put(30402, "worst-stacked", arrayOf("title", stacked), arrayOf("price", "NaN", "USD"), arrayOf("location", stacked), content = stacked),
            put(30402, "worst-numbers", arrayOf("title", "Numbers"), arrayOf("price", "1e999999999", "USD"), arrayOf("stock", "-9223372036854775808"), arrayOf("weight", "NaN", "kg"), arrayOf("dim", "0x-1xNaN", "cm"), arrayOf("shipping_option", "30406:$author:worst-ship", "1e99999"), arrayOf("published_at", "9223372036854775807")),
            put(30402, "worst-huge-price", arrayOf("title", "Huge"), arrayOf("price", "99999999999999999999999999999999999999", "SATS", "yearly"), arrayOf("stock", "9223372036854775807")),
            put(30402, "worst-self", arrayOf("title", "Its own parent"), arrayOf("price", "1", "USD"), arrayOf("type", "variation"), arrayOf("a", "30402:$author:worst-self"), arrayOf("a", "30405:$author:worst-loop"), arrayOf("shipping_option", "30405:$author:worst-loop"), arrayOf("location", "30405:$author:worst-loop")),
            put(30402, "worst-many", arrayOf("title", "Many"), arrayOf("price", "1", "USD"), *Array(3_000) { arrayOf("spec", "Spec $it", "Value $it") }, *Array(500) { arrayOf("image", "https://127.0.0.1:1/$it.png") }, *Array(1_000) { arrayOf("shipping_option", "30406:$author:none-$it") }),
            put(30402, "worst-empty", arrayOf("title", ""), arrayOf("price"), arrayOf("image"), arrayOf("spec"), arrayOf("shipping_option"), arrayOf("a"), arrayOf()),
        )

    private fun collections(): List<Note> =
        listOf(
            put(30405, "worst-loop", arrayOf("title", rtl), arrayOf("a", "30402:$author:worst-self"), arrayOf("a", "30405:$author:worst-loop"), arrayOf("shipping_option", "30405:$author:worst-loop"), arrayOf("location", "30405:$author:worst-loop")),
            put(30405, "worst-collection-many", arrayOf("title", long), arrayOf("description", long), *Array(5_000) { arrayOf("a", "30402:$author:none-$it") }),
        )

    private fun shipping(): List<Note> =
        listOf(
            put(30406, "worst-ship", arrayOf("title", long), arrayOf("price", "NaN", "USD"), arrayOf("country", *Array(3_000) { "C$it" }), arrayOf("duration", "-1", "1e9999", "D"), arrayOf("weight-max", "-1", "kg"), arrayOf("service", rtl), content = long),
            put(30406, "worst-ship-empty", arrayOf("title", "Nothing"), arrayOf("service", ""), arrayOf("price"), arrayOf("country")),
        )

    private fun reviews(): List<Note> =
        listOf(
            put(31555, "a:30402:$author:worst-self", arrayOf("rating", "NaN", "thumb"), arrayOf("rating", "1e999", rtl), arrayOf("rating", "-5", long), content = long),
            put(31555, "", arrayOf("rating"), content = rtl),
        )

    private val failures = ArrayList<String>()

    @Test
    fun listingsOnScreen() {
        collections()
        shipping()
        listings().forEach { note ->
            render("tile", note) { it, avm, _ -> Row(Modifier.width(180.dp)) { RenderClassifiedsThumb(it, avm, mockk(relaxed = true)) } }
            render("card", note) { it, avm, nav -> RenderClassifieds(it.event as ClassifiedsEvent, it, avm, nav) }
            render("details", note) { it, avm, nav -> ClassifiedsOpenMarketsDetails(it.event as ClassifiedsEvent, avm, nav) }
            render("page", note) { it, avm, nav -> ListingPageHeader(it.event as ClassifiedsEvent, it, avm, nav) }
        }
        assertEquals(emptyList(), failures)
    }

    @Test
    fun collectionsShippingAndReviewsOnScreen() {
        listings()
        collections().forEach { note ->
            render("card", note) { it, avm, nav -> RenderProductCollection(it, false, avm, nav) }
            render("page", note) { it, avm, nav -> RenderProductCollection(it, false, avm, nav, isPage = true) }
        }
        shipping().forEach { note -> render("card", note) { it, avm, nav -> RenderShippingOption(it, false, avm, nav) } }
        reviews().forEach { note ->
            render("card", note) { it, avm, nav ->
                val background = remember { mutableStateOf(Color.Transparent) }
                RenderProductReview(it, false, true, 3, background, avm, nav)
            }
        }
        assertEquals(emptyList(), failures)
    }

    private fun render(
        how: String,
        note: Note,
        content: @Composable (Note, AccountViewModel, INav) -> Unit,
    ) {
        val name = "${(note.event as AddressableEvent).dTag().take(24).filter { it.isLetterOrDigit() || it == '-' }}-${note.event!!.kind}-$how"
        val nav = mockk<INav>(relaxed = true)
        val start = System.nanoTime()
        try {
            val scene =
                ImageComposeScene(width = 900, height = 900, density = Density(1f)) {
                    ThemeComparisonRow { Column(Modifier.padding(12.dp).fillMaxWidth()) { content(note, mockAccountViewModel(), nav) } }
                }
            try {
                var slowest = 0L
                var image = scene.render(0)
                val first = (System.nanoTime() - start) / 1_000_000
                repeat(5) { frame ->
                    Thread.sleep(60)
                    val before = System.nanoTime()
                    image = scene.render((frame + 1) * 80_000_000L)
                    slowest = maxOf(slowest, (System.nanoTime() - before) / 1_000_000)
                }
                File(outDir, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
                println("STRESS render $name: first frame $first ms, slowest later $slowest ms")
            } finally {
                scene.close()
            }
        } catch (e: Throwable) {
            failures += "$name: $e at ${e.stackTrace.firstOrNull { "vitorpamplona" in it.className }}"
        }
    }
}
