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
package com.vitorpamplona.amethyst.commons.ui.map

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.amethyst.commons.ui.note.rememberGeocachePalette
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.map.GeocacheMapMark
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.map.geocacheMapMarks
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.map.geocachePin
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHash
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import okhttp3.OkHttpClient
import org.jetbrains.skia.EncodedImageFormat
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import java.awt.Color as AwtColor

/**
 * The geocaches map tab's pins on the desktop map (:commonsUI's TileMap), split out of
 * `TileLocationPreviewMapRenderTest` with the tab. Tiles come from a local server, one solid
 * colour. Set AMETHYST_MAP_LIVE=1 to render against the real OSM tiles into
 * `feature/geocachesUI/build/desktop-map/` for a human to look at.
 */
@OptIn(DelicateCoilApi::class)
class GeocacheMapPinsRenderTest {
    private lateinit var server: HttpServer
    private val outDir = File("build/desktop-map").apply { check(mkdirs() || isDirectory) { "could not create $this" } }

    private val tile: ByteArray =
        ByteArrayOutputStream()
            .also { out ->
                val image = BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                g.color = AwtColor(0x2E, 0x7D, 0x32)
                g.fillRect(0, 0, 256, 256)
                g.dispose()
                ImageIO.write(image, "png", out)
            }.toByteArray()

    @BeforeTest
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, tile.size.toLong())
            exchange.responseBody.use { it.write(tile) }
        }
        server.start()
        SingletonImageLoader.setUnsafe { ctx: PlatformContext ->
            ImageLoader
                .Builder(ctx)
                // Coil keeps a shared disk cache by default: a tile cached by another run would be served instead.
                .diskCache(null)
                .components { add(OkHttpNetworkFetcherFactory(callFactory = { OkHttpClient() })) }
                .build()
        }
    }

    /**
     * OSM serves its "Access blocked" tile to a client that doesn't say who it is (OkHttp's default
     * User-Agent included), so the live renders identify themselves, as the app's image client does.
     */
    private fun useIdentifiedLoader() {
        // The setup's loader may already be built; a new factory alone would not replace it.
        SingletonImageLoader.reset()
        SingletonImageLoader.setUnsafe { ctx: PlatformContext ->
            ImageLoader
                .Builder(ctx)
                .diskCache(null)
                .components {
                    add(
                        OkHttpNetworkFetcherFactory(
                            callFactory = {
                                OkHttpClient
                                    .Builder()
                                    .addInterceptor {
                                        it.proceed(
                                            it
                                                .request()
                                                .newBuilder()
                                                .header("User-Agent", "Amethyst-Desktop/test")
                                                .build(),
                                        )
                                    }.build()
                            },
                        ),
                    )
                }.build()
        }
    }

    @AfterTest
    fun stop() {
        SingletonImageLoader.reset()
        server.stop(0)
    }

    private fun cache(
        n: Int,
        lat: Double,
        lon: Double,
    ) = GeocacheListingEvent(
        id = n.toString().padStart(64, '0'),
        pubKey = "a".repeat(64),
        createdAt = 1L,
        tags = arrayOf(arrayOf("d", "cache-$n"), arrayOf("g", GeoHash.encode(lat, lon, 9).toString())),
        content = "",
        sig = "b".repeat(128),
    )

    /**
     * The geocache tab's pins (shared marks and colours, `geocacheMapMarks` and `geocachePin`)
     * on the desktop map: a busy cluster drawn as a count, and the caches around it as their own pins.
     */
    @Test
    fun geocachePinsAndClusters() {
        val city = (0 until 60).map { cache(it, 41.07 + (it % 6) * 0.0008, -85.21 + (it / 6) * 0.0008) }
        val loners = listOf(cache(100, 41.10, -85.30), cache(101, 41.04, -85.12))
        val listings = city + loners
        var live = Color.Unspecified
        val liveTiles = System.getenv("AMETHYST_MAP_LIVE") != null
        if (liveTiles) useIdentifiedLoader()
        val tileUrl = { z: Int, x: Int, y: Int -> if (liveTiles) osmTileUrl(z, x, y) else "http://127.0.0.1:${server.address.port}/$z/$x/$y.png" }

        val density = 2f
        val scene =
            ImageComposeScene(width = (600 * density).toInt(), height = (400 * density).toInt(), density = Density(density)) {
                AmethystPreviewTheme(dark = false) {
                    val palette = rememberGeocachePalette()
                    live = palette.live
                    val state = remember { TileMapState(41.07, -85.21, 12) }
                    val markers =
                        geocacheMapMarks(listings, state.zoom.toDouble()).map { mark ->
                            when (mark) {
                                is GeocacheMapMark.Cache -> {
                                    val pin = geocachePin(mark.listing, emptySet(), palette)
                                    MapMarker(mark.listing.address(), mark.lat, mark.lon, pin.color, pin.emoji, pin.alpha)
                                }

                                is GeocacheMapMark.Cluster -> {
                                    MapMarker("c", mark.lat, mark.lon, palette.live, mark.size.toString(), centered = true)
                                }
                            }
                        }
                    TileMap(state, markers, Modifier.fillMaxSize(), wheelZoom = true, controlsAlignment = Alignment.TopEnd, tileUrl = tileUrl)
                }
            }
        try {
            var image = scene.render(0)
            repeat(if (liveTiles) 80 else 25) {
                Thread.sleep(80)
                image = scene.render((it + 1) * 80_000_000L)
            }
            File(outDir, "geocache-pins.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)

            // The cluster sits on the view's centre: its head is the palette's amber.
            val pixels = image.peekPixels()!!
            var amber = 0
            val cx = image.width / 2
            val cy = image.height / 2
            for (y in cy - 40 until cy + 40 step 2) {
                for (x in cx - 40 until cx + 40 step 2) {
                    val c = Color(pixels.getColor(x, y))
                    if (abs(c.red - live.red) < 0.05f && abs(c.green - live.green) < 0.05f && abs(c.blue - live.blue) < 0.05f) amber++
                }
            }
            assertTrue(amber > 50, "no amber cluster pin at the centre ($amber pixels)")
        } finally {
            scene.close()
        }
    }
}
