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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.eventsync

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyRefusals
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyTargetState
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync.LiveSyncActivity
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync.LiveSyncActivity.ConnectionStatus
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync.LiveSyncActivity.DestinationRelayInfo
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync.LiveSyncActivity.SourceRelayInfo
import com.vitorpamplona.amethyst.commons.relays.eventsync.SyncDates
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.EncodedImageFormat
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Renders the Relay Sync screen in each of its states from made-up data. Checks that each draws; set
 * EVENT_SYNC_RENDER_DIR to also write the PNGs for a human to look at.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EventSyncRenderTest {
    /** The rows collect their relay's live counts on Main; without one, the error surfaces in whichever test runs next. */
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun url(s: String): NormalizedRelayUrl = RelayUrlNormalizer.normalize(s)

    private val damus = url("wss://relay.damus.io/")
    private val nos = url("wss://nos.lol/")
    private val inbox = url("wss://inbox.nostr.wine/")

    private val finished =
        listOf(
            SourceRelayInfo(url("wss://relay.primal.net/"), ConnectionStatus.Completed, 13_500, 3_498),
            SourceRelayInfo(url("wss://nostr.bitcoiner.social/"), ConnectionStatus.Completed, 15, 0),
            SourceRelayInfo(url("wss://unreachable.relay.xyz/"), ConnectionStatus.Error("connection failed"), 0, 0),
            SourceRelayInfo(url("wss://members.example.com/"), ConnectionStatus.Stopped(ConnectionStatus.Stopped.Why.CLOSED, "restricted: members only"), 0, 0),
            SourceRelayInfo(url("wss://login.example.com/"), ConnectionStatus.Stopped(ConnectionStatus.Stopped.Why.LOGIN, null), 0, 0),
            SourceRelayInfo(url("wss://silent.example.com/"), ConnectionStatus.Stopped(ConnectionStatus.Stopped.Why.SILENT, null), 420, 12),
        ) + List(200) { SourceRelayInfo(url("wss://relay$it.example.com/"), ConnectionStatus.Completed, 0, 0) }

    private fun activity(
        running: Boolean,
        state: CopyTargetState,
    ) = LiveSyncActivity(
        runningRelays =
            if (running) {
                listOf(
                    SourceRelayInfo(damus, ConnectionStatus.Querying, 11_247, 891, 1_741_000_000),
                    SourceRelayInfo(url("wss://nostr.mom/"), ConnectionStatus.Connecting, 0, 0),
                )
            } else {
                emptyList()
            },
        completedRelays = finished,
        outboxTargets = listOf(DestinationRelayInfo(nos, 13_247, 10_891, state), DestinationRelayInfo(damus, 892, 45)),
        inboxTargets = listOf(DestinationRelayInfo(nos, 500, 500, state)),
        dmTargets = listOf(DestinationRelayInfo(inbox, 1_204, 892, refusals = CopyRefusals(312, mapOf("restricted: pay 21 sats at inbox.nostr.wine to write here" to 312)))),
    )

    private val done = EventSync.SyncState.Done(20_000, 18_432, 14_891, 187_000)
    private val resumable = EventSyncActions(onResume = {})

    private fun assertDraws(
        name: String,
        state: EventSync.SyncState,
        activity: LiveSyncActivity = LiveSyncActivity(),
        actions: EventSyncActions = EventSyncActions(),
        dark: Boolean = true,
        isMetered: Boolean = false,
    ) {
        val density = 2f
        val scene =
            ImageComposeScene(width = (400 * density).toInt(), height = (900 * density).toInt(), density = Density(density)) {
                AmethystPreviewTheme(dark = dark) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        EventSyncContent(
                            state = state,
                            activity = activity,
                            actions = actions,
                            relayIcon = { Box(Modifier.fillMaxSize().background(Color(0xFF00897B))) },
                            isMetered = isMetered,
                        )
                    }
                }
            }
        try {
            var time = 0L
            var image = scene.render(time)

            fun settle() =
                repeat(6) {
                    Thread.sleep(60)
                    time += 100_000_000L
                    image = scene.render(time)
                }
            settle()
            val png = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
            System.getenv("EVENT_SYNC_RENDER_DIR")?.let { dir ->
                File(dir).mkdirs()
                File(dir, "$name.png").writeBytes(png)
            }
            val colours = ImageIO.read(ByteArrayInputStream(png)).distinctColours()
            assertTrue(colours > 20, "$name drew $colours colours")
        } finally {
            scene.close()
        }
    }

    private fun BufferedImage.distinctColours(): Int {
        val seen = mutableSetOf<Int>()
        for (x in 0 until width step 3) {
            for (y in 0 until height step 3) seen += getRGB(x, y)
        }
        return seen.size
    }

    @Test
    fun offlineSyncRenders() = assertDraws("6-offline", EventSync.SyncState.Done(0, 0, 0, 1_000, isOffline = true), actions = resumable)

    @Test
    fun idleRenders() = assertDraws("idle", EventSync.SyncState.Idle)

    @Test
    fun idleOnMobileDataRenders() = assertDraws("idle-metered", EventSync.SyncState.Idle, dark = false, isMetered = true)

    @Test
    fun idleWithASyncToResumeRenders() = assertDraws("idle-resume", EventSync.SyncState.Idle, actions = resumable)

    @Test
    fun runningRenders() = assertDraws("running", EventSync.SyncState.Running(1047, 1224, 4_821, 10_000, 1_200), activity(true, CopyTargetState.LATER))

    @Test
    fun completeRenders() = assertDraws("complete", done, activity(false, CopyTargetState.RECEIVING))

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aPresetIsOneTapAndTheSliderIsOnlyForCustomDates() =
        runComposeUiTest {
            var dates by mutableStateOf<SyncDates>(SyncDates.ALL_TIME)
            setContent {
                AmethystPreviewTheme(dark = true) {
                    EventSyncContent(done, LiveSyncActivity(), EventSyncActions(onDatesChange = { dates = it }), relayIcon = {}, dates = dates)
                }
            }

            fun tap(text: String) {
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText(text).performClick()
                waitForIdle()
            }
            tap("Date Range")
            tap("Last 30 days")
            assertEquals(SyncDates.Last(30), dates)
            onNodeWithText("Now").assertDoesNotExist()

            tap("Custom")
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Now").fetchSemanticsNodes().isNotEmpty() }
            assertNotNull((dates as SyncDates.Range).since)

            // The end of the slider says it too.
            onAllNodesWithText("All time")[0].performClick()
            waitForIdle()
            assertEquals<SyncDates>(SyncDates.ALL_TIME, dates)
            onNodeWithText("Now").assertDoesNotExist()
        }

    @Test
    fun incompleteRenders() =
        assertDraws(
            "incomplete",
            done.copy(missedTargets = setOf(nos), unfinishedSources = setOf(damus)),
            activity(false, CopyTargetState.NOT_ANSWERING),
            resumable,
        )

    @Test
    fun stoppedRenders() =
        assertDraws(
            "stopped",
            done.copy(interrupted = true),
            // The relay it was reading when it was stopped is among the finished ones.
            LiveSyncActivity(emptyList(), listOf(SourceRelayInfo(damus, ConnectionStatus.Querying, 11_247, 891, 1_741_000_000)) + finished, emptyList(), emptyList(), emptyList()),
            resumable,
            dark = false,
        )

    @Test
    fun errorRenders() = assertDraws("error", EventSync.SyncState.Error("No outbox, inbox, or DM relays configured."))
}
