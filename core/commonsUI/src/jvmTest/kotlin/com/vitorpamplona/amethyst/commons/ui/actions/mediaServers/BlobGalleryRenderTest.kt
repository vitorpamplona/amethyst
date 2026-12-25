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
package com.vitorpamplona.amethyst.commons.ui.actions.mediaServers

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.annotation.ExperimentalCoilApi
import com.vitorpamplona.amethyst.commons.mediaServers.BlobRow
import com.vitorpamplona.amethyst.commons.mediaServers.PresenceState
import com.vitorpamplona.amethyst.commons.mediaServers.ServerPresence
import com.vitorpamplona.amethyst.commons.service.image.buildAmethystImageLoader
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomSyncState
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import okhttp3.OkHttpClient
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import org.jetbrains.skia.Surface as SkSurface

/**
 * Renders the Blossom files gallery with fixture files, at a desktop pane and a phone width,
 * in each state of its sync card (gaps, a sweep running, a sweep finished with failures), to
 * `core/commonsUI/build/blob-gallery/`.
 */
class BlobGalleryRenderTest {
    private val out = File("build/blob-gallery").apply { mkdirs() }
    private val servers = listOf("https://blossom.band/", "https://cdn.satellite.earth/", "https://nostr.download/")

    @OptIn(DelicateCoilApi::class, ExperimentalCoilApi::class)
    @BeforeTest
    fun start() {
        SingletonImageLoader.setUnsafe(
            buildAmethystImageLoader(
                context = PlatformContext.INSTANCE,
                diskCache = { null },
                memoryCache = { null },
                callFactory = { OkHttpClient() },
                blossomServerResolver = null,
                readAuth = null,
            ),
        )
    }

    @AfterTest
    @OptIn(DelicateCoilApi::class)
    fun stop() = SingletonImageLoader.reset()

    /** A solid-colour PNG on disk, so tiles show a picture without the network. */
    private fun fixtureImage(i: Int): String {
        val file = File(out, "fixture-$i.png")
        if (!file.exists()) {
            val surface = SkSurface.makeRasterN32Premul(64, 64)
            val hue = (i * 47) % 360
            surface.canvas.clear(Color.makeRGB(80 + (hue % 150), 120 + (hue * 3 % 120), 200 - (hue % 120)))
            surface.canvas.drawCircle(32f, 32f, 14f, Paint().apply { color = Color.WHITE })
            file.writeBytes(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        return file.absolutePath
    }

    private fun rows(pending: Boolean): List<BlobRow> =
        (0 until 36).map { i ->
            val hash = i.toString(16).padStart(64, '0')
            val missing = i % 3 == 0
            val type =
                when (i % 7) {
                    5 -> "application/pdf"
                    6 -> "application/vnd.apple.mpegurl"
                    else -> "image/png"
                }
            BlobRow(
                hash = hash,
                url = if (type == "image/png") fixtureImage(i) else null,
                size = 1000L * i,
                type = type,
                servers =
                    servers.mapIndexed { s, server ->
                        val state =
                            when {
                                !missing || s < 2 -> PresenceState.PRESENT
                                pending -> PresenceState.PENDING
                                else -> PresenceState.MISSING
                            }
                        ServerPresence(server, server.removePrefix("https://").trimEnd('/'), state)
                    },
            )
        }

    private fun render(
        name: String,
        widthDp: Int,
        heightDp: Int,
        sync: BlossomSyncState?,
        pending: Boolean,
        tile: Int,
    ) {
        val blobs = rows(pending)
        val scene =
            ImageComposeScene(width = widthDp, height = heightDp, density = Density(1f)) {
                AmethystPreviewTheme(dark = false) {
                    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                        BlobGallery(
                            blobs = blobs,
                            syncState = sync,
                            tileMinSize = tile.dp,
                            onWidthClass = {},
                            onSyncAll = {},
                            onCancelSync = {},
                            onDismissSync = {},
                            onOpen = {},
                        )
                    }
                }
            }
        try {
            var image: Image? = null
            repeat(30) {
                image = scene.render(System.nanoTime())
                Thread.sleep(50)
            }
            val file = File(out, "$name.png")
            file.writeBytes(image!!.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            assertTrue(file.length() > 10_000, "nothing rendered to $file")
        } finally {
            scene.close()
        }
    }

    @Test
    fun rendersEverySyncStateWideAndCompact() {
        val running = BlossomSyncState(total = 106, done = 31, failed = 16, running = true)
        val finished = BlossomSyncState(total = 106, done = 106, failed = 16, running = false)
        render("wide-gaps", 1040, 760, null, pending = false, tile = 180)
        render("wide-running", 1040, 760, running, pending = true, tile = 180)
        render("wide-finished", 1040, 760, finished, pending = false, tile = 180)
        render("wide-zoomed", 1040, 760, null, pending = false, tile = 320)
        render("compact-running", 400, 760, running, pending = true, tile = 104)
    }
}
