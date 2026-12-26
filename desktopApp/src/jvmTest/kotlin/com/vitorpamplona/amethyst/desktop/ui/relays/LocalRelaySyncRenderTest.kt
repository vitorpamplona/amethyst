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
package com.vitorpamplona.amethyst.desktop.ui.relays

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.localRelays.LocalRelaySync
import com.vitorpamplona.amethyst.commons.model.localRelays.LocalRelaySync.RelayProgress
import com.vitorpamplona.amethyst.commons.model.localRelays.LocalRelaySync.RelayStatus
import com.vitorpamplona.amethyst.commons.model.localRelays.LocalRelaySync.Source
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.local.LocalRelaySyncBody
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.local.LocalRelaySyncEntryCard
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the local relay sync screen and its entry card in every state, both themes. Checks that
 * each drew something; set LOCAL_RELAY_SYNC_RENDER_DIR to also write the PNGs for a human to look at.
 */
class LocalRelaySyncRenderTest {
    private fun url(u: String): NormalizedRelayUrl = RelayUrlNormalizer.normalizeOrNull(u)!!

    private val local = url("ws://127.0.0.1:4869")
    private val outbox = listOf("wss://relay.damus.io", "wss://nos.lol", "wss://relay.primal.net", "wss://relay.mostr.pub", "wss://relay.nos.social", "wss://nostr.wine").map(::url)
    private val inbox = listOf("wss://relay.damus.io", "wss://relay.primal.net", "wss://nostr.bitcoiner.social").map(::url)
    private val dm = listOf("wss://auth.example.com", "wss://inbox.nostr.wine").map(::url)
    private val plan = mapOf(Source.OUTBOX to outbox.toSet(), Source.INBOX to inbox.toSet(), Source.DM to dm.toSet())
    private val now = TimeUtils.now()

    private fun progress(status: (Source, Int) -> Pair<RelayStatus, Int>): List<RelayProgress> =
        plan.flatMap { (source, relays) ->
            relays.mapIndexed { i, relay ->
                val (s, n) = status(source, i)
                RelayProgress(relay, local, source, s, n)
            }
        }

    private val running =
        LocalRelaySync.State.Running(
            now - 20,
            progress { source, i ->
                when {
                    source == Source.OUTBOX && i < 2 -> RelayStatus.Done(paged = i == 1) to (i + 1) * 431
                    source == Source.OUTBOX && i < 4 -> RelayStatus.Syncing to i * 977
                    else -> RelayStatus.Waiting to 0
                }
            },
        )

    private val finished =
        LocalRelaySync.State.Finished(
            now - 400,
            now - 180,
            progress { source, i ->
                when {
                    source == Source.DM && i == 1 -> RelayStatus.Failed("auth required") to 0
                    else -> RelayStatus.Done(paged = i % 2 == 1) to (i + 1) * if (source == Source.INBOX) 18_211 else 377
                }
            },
        )

    private val failed = LocalRelaySync.State.Failed(now, LocalRelaySync.Reason.LOCAL_RELAY_UNREACHABLE, "127.0.0.1:4869")

    private val screens =
        listOf(
            "ready" to LocalRelaySync.State.Idle,
            "running" to running,
            "finished" to finished,
            "failed" to failed,
        )

    private fun render(
        name: String,
        dark: Boolean,
        widthDp: Int,
        heightDp: Int,
        content: @Composable () -> Unit,
    ): Int {
        val density = 2f
        val scene =
            ImageComposeScene(width = (widthDp * density).toInt(), height = (heightDp * density).toInt(), density = Density(density)) {
                // The app draws these inside a Scaffold, whose Surface sets the content color.
                AmethystPreviewTheme(dark = dark) { Surface(color = MaterialTheme.colorScheme.background) { content() } }
            }
        return try {
            // Two frames: the first lays out, the second runs the first animation step.
            scene.render(0)
            val frame = scene.render(700_000_000)
            renderDir?.let { dir ->
                File(dir, "local-relay-sync-$name-$widthDp-${if (dark) "dark" else "light"}.png").writeBytes(frame.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            val image = frame.toComposeImageBitmap().toAwtImage()
            val seen = mutableSetOf<Int>()
            for (x in 0 until image.width step 4) for (y in 0 until image.height step 4) seen += image.getRGB(x, y)
            seen.size
        } finally {
            scene.close()
        }
    }

    private val renderDir: String? = System.getenv("LOCAL_RELAY_SYNC_RENDER_DIR")

    /**
     * Each state in the narrow light and the wide dark layout, so every state, theme and width is
     * drawn once; with LOCAL_RELAY_SYNC_RENDER_DIR set, every combination, for a human to look at.
     */
    private val layouts: List<Pair<Boolean, Int>> =
        if (renderDir != null) listOf(false to 400, false to 720, true to 400, true to 720) else listOf(false to 400, true to 720)

    @Test
    fun everyScreenStateRenders() {
        for ((name, state) in screens) {
            for ((dark, width) in layouts) {
                val colours =
                    render(name, dark, width, 1500) {
                        LocalRelaySyncBody(
                            state = state,
                            plan = plan,
                            localRelays = persistentListOf(local),
                            lastFinishedAt = if (name == "ready") now - 7200 else 0,
                            onStart = {},
                            onCancel = {},
                            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                        )
                    }
                assertTrue(colours > 20, "$name drew $colours colours")
            }
        }
    }

    @Test
    fun everyEntryCardStateRenders() {
        for (dark in listOf(false, true)) {
            val colours =
                render("entry", dark, 400, 520) {
                    Column(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LocalRelaySyncEntryCard(LocalRelaySync.State.Idle, 0, {}, {}, {})
                        LocalRelaySyncEntryCard(running, 0, {}, {}, {})
                        LocalRelaySyncEntryCard(finished, 0, {}, {}, {})
                        LocalRelaySyncEntryCard(failed, 0, {}, {}, {})
                        LocalRelaySyncEntryCard(LocalRelaySync.State.Failed(now, LocalRelaySync.Reason.CANCELLED), now - 7200, {}, {}, {})
                    }
                }
            assertTrue(colours > 20, "entry drew $colours colours")
        }
    }
}
