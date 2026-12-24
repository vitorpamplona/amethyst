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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.NoteCompose
import com.vitorpamplona.amethyst.commons.ui.note.platform.LocalNotePlatform
import com.vitorpamplona.amethyst.commons.ui.note.platform.NotePlatform
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.ui.theme.replyModifier
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.openfumes.priceReport.FuelPriceReportEvent
import com.vitorpamplona.quartz.openfumes.priceReport.PumpMismatch
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Renders every OpenFumes card offscreen, in a feed row and quoted, light (the two main cards
 * also dark), into `commonsUI/build/openfumes/<case>-<theme>.png`, from events shaped as the OpenFumes v1 spec's
 * examples. It fails only if a case draws nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OpenFumesRenderTest {
    private val outDir = File("build/openfumes").apply { mkdirs() }

    private val reporter = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val pledger = "7fa56f5d6962ab1e3cd424e758c3002b8665f7b0d8dcee9fe9e288d7751ac194"
    private val scorer = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
    private val reportId = idOf('1')
    private val pledgeId = idOf('4')
    private val now = TimeUtils.now()

    /** LocalCache holds notes weakly: the fixtures are kept here so they outlive a collection. */
    private val held = ArrayList<Note>()

    private fun event(
        idSeed: Char,
        pubKey: String,
        kind: Int,
        tags: Array<Array<String>>,
        content: String = "",
        createdAt: Long = now - 3_600,
    ): Event = event(idSeed.toString(), pubKey, kind, tags, content, createdAt)

    private fun event(
        idSeed: String,
        pubKey: String,
        kind: Int,
        tags: Array<Array<String>>,
        content: String = "",
        createdAt: Long = now - 3_600,
    ): Event = EventFactory.create(idOf(idSeed), pubKey, createdAt, kind, tags, content, "0".repeat(128))

    /** Ids no other test in this JVM uses: LocalCache is shared, and a taken id keeps the other test's event. */
    private fun idOf(seed: Char) = idOf(seed.toString())

    private fun idOf(seed: String) = "0f5e" + seed.repeat(60 / seed.length)

    private fun consume(event: Event): Note {
        LocalCache.getNoteIfExists(event.id)?.takeIf { it.event != null }?.let { return it.also { held += it } }
        val note = LocalCache.getOrCreateNote(event.id)
        held += note
        LocalCache.justConsume(event, null, wasVerified = true)
        assertTrue(note.event != null, "the cache refused ${event.kind}:${event.id}")
        return note
    }

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @BeforeTest
    fun fill() {
        consume(event('7', reporter, 0, emptyArray(), """{"name":"gasfinder","display_name":"Gas Finder"}"""))
        consume(event('8', pledger, 0, emptyArray(), """{"name":"commuter","display_name":"Daily Commuter"}"""))
        consume(event('0', scorer, 0, emptyArray(), """{"name":"openfumes","display_name":"OpenFumes"}"""))
        // The award and the claim find the station's place through the report they name.
        consume(priceReport())
    }

    private fun priceReport() =
        event(
            '1',
            reporter,
            1573,
            arrayOf(
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dr5ru7"),
                arrayOf("observed_at", (now - 3_600).toString()),
                arrayOf("price", "regular", "2.899"),
                arrayOf("price", "premium", "3.599"),
                arrayOf("price", "diesel", "3.799"),
                arrayOf("price", "regular", "2.799", "cash"),
                arrayOf("currency", "USD"),
                arrayOf("unit", "gal"),
                arrayOf("evidence", "receipt", "regular"),
                arrayOf("evidence", "sign", "premium", "diesel"),
                arrayOf("pump", "regular", "2.999"),
                arrayOf("alt", "Fuel prices at Corner Market: Regular \$2.89\u2079, Premium \$3.59\u2079, Diesel \$3.79\u2079, Regular \$2.79\u2079 cash"),
            ),
        )

    private fun stationPrice() =
        event(
            '2',
            scorer,
            31573,
            arrayOf(
                arrayOf("d", "osm:node/123456789"),
                arrayOf("g", "dr5ru7"),
                arrayOf("price", "regular", "2.899", "credit", "confirmed", (now - 3_600).toString(), reportId, "receipt"),
                arrayOf("price", "regular", "2.799", "cash", "reported", (now - 7_200).toString(), reportId),
                arrayOf("price", "premium", "3.599", "credit", "reported", (now - 5 * 86_400).toString(), reportId, "sign"),
                arrayOf("price", "diesel", "3.799", "credit", "reported", (now - 20 * 86_400).toString(), reportId),
                // The pump of the report above: it showed 2.999 and charged 2.899.
                arrayOf("pump", "regular", "2.999", "credit", "2.899", (now - 86_400).toString(), "2"),
                arrayOf("pump", "diesel", "3.799", "cash", "3.899", (now - 2 * 86_400).toString(), "1"),
                arrayOf("rules", "v1"),
            ),
        )

    private fun points() =
        event(
            '3',
            scorer,
            1574,
            arrayOf(
                arrayOf("p", reporter),
                arrayOf("e", reportId),
                arrayOf("station", "osm:node/123456789"),
                arrayOf("fuel", "regular"),
                arrayOf("points", "10"),
                arrayOf("reason", "price_change"),
                arrayOf("rules", "v1"),
            ),
        )

    private fun pledge() =
        event(
            '4',
            pledger,
            1575,
            arrayOf(
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dr5ru7"),
                arrayOf("amount", "500"),
                arrayOf("fuel", "diesel"),
                arrayOf("expires_at", (now + 3 * 86_400).toString()),
                arrayOf("alt", "500 sats for the first diesel price at Corner Market"),
            ),
            "Diesel there is never on the map, would love a fresh price.",
        )

    private fun claim() =
        event(
            '5',
            scorer,
            1576,
            arrayOf(
                arrayOf("e", pledgeId, "", "pledge"),
                arrayOf("e", reportId, "", "report"),
                arrayOf("p", pledger, "", "pledger"),
                arrayOf("p", reporter, "", "reporter"),
                arrayOf("station", "osm:node/123456789"),
                arrayOf("amount", "500"),
                arrayOf("rules", "v1"),
            ),
            createdAt = now - 20 * 86_400,
        )

    private fun stationName() =
        event(
            '6',
            reporter,
            1577,
            arrayOf(
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dr5ru7"),
                arrayOf("name", "Corner Fuel & Market"),
                arrayOf("evidence", "sign"),
                arrayOf("evidence", "link", "https://cornerfuel.example.com/locations"),
                arrayOf("alt", "The gas station here is called Corner Fuel & Market"),
            ),
        )

    private fun keyMove() =
        event(
            '9',
            reporter,
            1578,
            arrayOf(
                arrayOf("p", pledger, "", "to"),
                arrayOf("alt", "Moving my OpenFumes account to another key"),
            ),
        )

    private fun charging() =
        event(
            'c',
            reporter,
            1579,
            arrayOf(
                arrayOf("charger", "afdc:123456"),
                arrayOf("g", "dr5ru7"),
                arrayOf("observed_at", (now - 7_200).toString()),
                arrayOf("speed", "fast"),
                arrayOf("cost", "kwh", "0.480"),
                arrayOf("cost", "session", "1.000"),
                arrayOf("currency", "USD"),
                arrayOf("alt", "Fast charging at City Garage: \$0.48 per kWh plus \$1.00 to start"),
            ),
        )

    /** A report this app can't read the prices of: only its alt text says what it reported. */
    private fun unreadableReport() =
        event(
            'd',
            reporter,
            1573,
            arrayOf(
                arrayOf("station", "osm:way/55555"),
                arrayOf("g", "dr5ru7"),
                arrayOf("observed_at", (now - 5 * 3_600).toString()),
                arrayOf("price", "regular", "2,899"),
                arrayOf("currency", "USD"),
                arrayOf("unit", "gal"),
                arrayOf("evidence", "none"),
                arrayOf("alt", "Fuel prices at Corner Market: Regular \$2.89\u2079"),
            ),
            createdAt = now - 3_600,
        )

    /** A price too large for a Long (it wraps negative when read naively) and a fuel code no pump uses. */
    private fun brokenReport() =
        event(
            "a1",
            reporter,
            1573,
            arrayOf(
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dr5ru7"),
                arrayOf("observed_at", (now - 3_600).toString()),
                arrayOf("price", "regular", "10000000000000000"),
                arrayOf("price", "premium", "3.599"),
                arrayOf("price", "super-unleaded-ethanol-free-racing-blend-plus-one-hundred-octane", "4.199"),
                arrayOf("currency", "USD"),
                arrayOf("unit", "gal"),
                arrayOf("evidence", "none"),
            ),
        )

    private fun pointsAward(
        seed: String,
        points: String,
    ) = event(
        seed,
        scorer,
        1574,
        arrayOf(
            arrayOf("p", reporter),
            arrayOf("e", reportId),
            arrayOf("station", "osm:node/123456789"),
            arrayOf("fuel", "regular"),
            arrayOf("points", points),
            arrayOf("reason", "price_change"),
            arrayOf("rules", "v1"),
        ),
    )

    /**
     * Pump readings the scorer would not count: regular's pump is within a cent of its receipt,
     * and premium's price came off a sign, not a receipt. Diesel's receipt and pump disagree.
     */
    private fun pumpReadingsReport() =
        event(
            "b2",
            reporter,
            1573,
            arrayOf(
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dr5ru7"),
                arrayOf("observed_at", (now - 3_600).toString()),
                arrayOf("price", "regular", "2.899"),
                arrayOf("price", "premium", "3.599"),
                arrayOf("price", "diesel", "3.799"),
                arrayOf("currency", "USD"),
                arrayOf("unit", "gal"),
                arrayOf("evidence", "receipt", "regular", "diesel"),
                arrayOf("evidence", "sign", "premium"),
                arrayOf("pump", "regular", "2.909"),
                arrayOf("pump", "premium", "3.999"),
                arrayOf("pump", "diesel", "3.999"),
            ),
        )

    /** A move whose `p` says neither `to` nor `from`. */
    private fun unmarkedKeyMove() =
        event(
            "a4",
            reporter,
            1578,
            arrayOf(arrayOf("p", pledger)),
        )

    /** An end a hundred thousand years out: no pledge lives past 30 days. */
    private fun absurdPledge() =
        event(
            "a5",
            pledger,
            1575,
            arrayOf(
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dr5ru7"),
                arrayOf("amount", "500"),
                arrayOf("expires_at", "99999999999999"),
                arrayOf("alt", "500 sats for the next price at Corner Market"),
            ),
        )

    private fun claimFor(
        seed: String,
        sats: String,
        createdAt: Long,
    ) = event(
        seed,
        scorer,
        1576,
        arrayOf(
            arrayOf("e", pledgeId, "", "pledge"),
            arrayOf("e", reportId, "", "report"),
            arrayOf("p", pledger, "", "pledger"),
            arrayOf("p", reporter, "", "reporter"),
            arrayOf("station", "osm:node/123456789"),
            arrayOf("amount", sats),
            arrayOf("rules", "v1"),
        ),
        createdAt = createdAt,
    )

    /** The pledger's zap of the claim to the reporter, and the receipt their wallet's server signed (1,000 sats). */
    private fun payClaim(claimId: String) {
        val request =
            event(
                "a7",
                pledger,
                9734,
                arrayOf(
                    arrayOf("e", claimId),
                    arrayOf("p", reporter),
                    arrayOf("amount", "1000000"),
                    arrayOf("relays", "wss://relay.openfumes.org"),
                ),
                createdAt = now - 3 * 86_400,
            )
        consume(request)
        consume(
            event(
                "a8",
                scorer,
                9735,
                arrayOf(
                    arrayOf("p", reporter),
                    arrayOf("e", claimId),
                    arrayOf("bolt11", INVOICE_1000_SATS),
                    arrayOf("description", request.toJson()),
                ),
                createdAt = now - 3 * 86_400,
            ),
        )
    }

    /** Evidence pages: one that hides another host behind `user@`, one with no real host, and a good one. */
    private fun stationNameWithLinks() =
        event(
            "b1",
            reporter,
            1577,
            arrayOf(
                arrayOf("station", "osm:node/123456789"),
                arrayOf("g", "dr5ru7"),
                arrayOf("name", "Corner Fuel & Market"),
                arrayOf("evidence", "link", "https://cornerfuel.example.com@evil.example.net/locations"),
                arrayOf("evidence", "link", "https://localhost/locations"),
                arrayOf("evidence", "link", "https://www.cornerfuel.example.com/locations"),
            ),
        )

    @Test fun priceReportCase() = render("1-price-report", priceReport(), 900, themes = BOTH_THEMES)

    @Test fun stationPriceCase() = render("2-station-price", stationPrice(), 900, themes = BOTH_THEMES)

    @Test fun pointsCase() = render("3-points", points(), 500)

    @Test fun pledgeCase() = render("4-pledge", pledge(), 600)

    @Test fun claimCase() = render("5-claim", claim(), 500)

    @Test fun stationNameCase() = render("6-station-name", stationName(), 450)

    @Test fun keyMoveCase() = render("7-key-move", keyMove(), 400)

    @Test fun chargingCase() = render("8-charging", charging(), 700)

    @Test fun unreadableReportCase() = render("9-alt-fallback", unreadableReport(), 600)

    @Test fun brokenReportCase() = render("10-broken-price", brokenReport(), 700)

    @Test fun negativePointsCase() = render("11-points-negative", pointsAward("a2", "-5"), 500)

    @Test fun zeroPointsCase() = render("12-points-zero", pointsAward("a3", "0"), 500)

    @Test fun unmarkedKeyMoveCase() = render("13-key-move-unmarked", unmarkedKeyMove(), 300)

    @Test fun absurdExpiryCase() = render("14-pledge-absurd-expiry", absurdPledge(), 600)

    @Test fun paidClaimCase() {
        val claim = claimFor("a6", "1000", now - 20 * 86_400)
        val note = consume(claim)
        payClaim(claim.id)
        assertTrue(isClaimPaid(note, reporter, 1000), "the receipt did not land on the claim")
        assertFalse(isClaimPaid(note, reporter, 500), "a receipt for another amount paid the claim")
        assertFalse(isClaimPaid(note, pledger, 1000), "a receipt to someone else paid the claim")
        render("15-claim-paid", claim, 500)
    }

    @Test fun freshClaimCase() = render("16-claim-fresh", claimFor("a9", "500", now - 2 * 86_400), 500)

    @Test fun stationNameLinksCase() = render("17-station-name-links", stationNameWithLinks(), 450)

    @Test fun pumpReadingsCase() {
        val report = pumpReadingsReport() as FuelPriceReportEvent
        assertEquals(listOf(PumpMismatch("diesel", 3_999, 3_799)), report.pumpMismatches())
        render("18-pump-readings", report, 900)
    }

    private fun render(
        name: String,
        event: Event,
        heightDp: Int,
        themes: List<Boolean> = LIGHT_ONLY,
    ) {
        val note = consume(event)
        val nav = mockk<INav>(relaxed = true)
        val density = 2f
        for (dark in themes) {
            val scene =
                ImageComposeScene(width = (1000 * density).toInt(), height = (heightDp * density).toInt(), density = Density(density)) {
                    AmethystPreviewTheme(dark = dark) {
                        CompositionLocalProvider(LocalNotePlatform provides NoServicesPlatform) {
                            Surface(color = MaterialTheme.colorScheme.background) {
                                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Labeled("In a feed") {
                                            NoteCompose(baseNote = note, quotesLeft = 2, accountViewModel = mockAccountViewModel(), nav = nav)
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Labeled("Quoted") {
                                            NoteCompose(
                                                baseNote = note,
                                                modifier = MaterialTheme.colorScheme.replyModifier,
                                                isQuotedNote = true,
                                                unPackReply = ReplyRenderType.NONE,
                                                makeItShort = true,
                                                quotesLeft = 0,
                                                accountViewModel = mockAccountViewModel(),
                                                nav = nav,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            try {
                var image = scene.render(0)
                repeat(SETTLE_FRAMES) { frame ->
                    Thread.sleep(FRAME_MILLIS)
                    image = scene.render((frame + 1) * FRAME_MILLIS * 1_000_000L)
                }
                val png = image.encodeToData(EncodedImageFormat.PNG) ?: error("could not encode")
                File(outDir, "$name-${if (dark) "dark" else "light"}.png").writeBytes(png.bytes)

                val pixels = image.peekPixels() ?: error("no pixels")
                val distinct = HashSet<Int>()
                for (y in 0 until image.height step 7) for (x in 0 until image.width step 7) distinct += pixels.getColor(x, y)
                assertTrue(distinct.size > 20, "$name rendered almost nothing (${distinct.size} colours)")
            } finally {
                scene.close()
            }
        }
    }

    /**
     * The row's location line asks the app's services for a city name; here it shows the geohash.
     * The map is a flat stand-in with its pin, so the render needs no tile server.
     */
    private object NoServicesPlatform : NotePlatform {
        @Composable
        override fun LocationPreviewMap(
            latitude: Double,
            longitude: Double,
            aspectRatio: Float,
            pinColor: Color?,
            pinEmoji: String?,
            pinAlpha: Float,
            modifier: Modifier,
            zoom: Double?,
            interactive: Boolean,
        ) {
            Box(
                modifier.fillMaxWidth().aspectRatio(aspectRatio).background(Color(0xFFCFE3C8)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(pinEmoji ?: "", style = MaterialTheme.typography.headlineSmall)
                    // What the real map would do: how close it zooms, and whether it takes a drag.
                    Text("zoom ${zoom?.toInt()} · ${if (interactive) "pans" else "still"}", style = MaterialTheme.typography.labelSmall, color = Color.DarkGray)
                }
            }
        }

        @Composable
        override fun LoadCityName(
            geohashStr: String,
            onLoading: (@Composable () -> Unit)?,
            content: @Composable (String) -> Unit,
        ) = content(geohashStr)
    }

    @Composable
    private fun Labeled(
        label: String,
        content: @Composable () -> Unit,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        HorizontalDivider(Modifier.fillMaxWidth().padding(vertical = 6.dp))
        content()
    }

    private companion object {
        const val SETTLE_FRAMES = 12
        const val FRAME_MILLIS = 80L
        val LIGHT_ONLY = listOf(false)
        val BOTH_THEMES = listOf(false, true)

        /** A checksum-valid mainnet invoice for 10 µBTC (1,000 sats). */
        const val INVOICE_1000_SATS =
            "lnbc10u1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsq2w6s45"
    }
}
