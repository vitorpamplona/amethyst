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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.lobby

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip53LiveActivities.LiveActivitiesChannel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** The lobby card above a room's chat: Join while it runs, the recording once it has ended. */
class NestJoinCardUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val host = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val now = TimeUtils.now()

    /** LocalCache holds channels weakly: kept here so they outlive a collection. */
    private val held = ArrayList<LiveActivitiesChannel>()

    private fun consume(
        seed: Char,
        dTag: String,
        status: String,
        recording: String? = null,
        hosted: Boolean = true,
        createdAt: Long = now,
    ): LiveActivitiesChannel {
        val event =
            MeetingSpaceEvent(
                id = "d$seed".repeat(32),
                pubKey = host,
                createdAt = createdAt,
                tags =
                    listOfNotNull(
                        arrayOf("d", dTag),
                        arrayOf("title", ROOM),
                        arrayOf("status", status),
                        if (hosted) arrayOf("service", "https://nests.example.com") else null,
                        if (hosted) arrayOf("endpoint", "https://moq.example.com") else null,
                        recording?.let { arrayOf("recording", it) },
                    ).toTypedArray(),
                content = "",
                sig = "0".repeat(128),
            )
        val channel = LocalCache.getOrCreateLiveChannel(event.address())
        held += channel
        LocalCache.justConsume(event, null, wasVerified = true)
        return channel
    }

    private fun show(channel: LiveActivitiesChannel) {
        val nav = mockk<INav>(relaxed = true)
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                NestJoinCard(channel, mockAccountViewModel(), nav)
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun assertCard(
        card: Boolean,
        join: Boolean,
        listen: Boolean,
    ) = assertEquals(Triple(card, join, listen), Triple(shown(ROOM), shown(JOIN), shown(LISTEN)), "card, join, listen")

    @Test
    fun liveRoomOffersJoin() {
        show(consume('1', "live", "live"))
        assertCard(card = true, join = true, listen = false)
    }

    @Test
    fun endedRoomOffersItsRecording() {
        show(consume('2', "recorded", "ended", RECORDING))
        assertCard(card = true, join = false, listen = true)
    }

    @Test
    fun endedRoomWithoutRecordingHasNoButton() {
        show(consume('3', "unrecorded", "ended"))
        assertCard(card = true, join = false, listen = false)
    }

    @Test
    fun recordingNeedsNoAudioServer() {
        show(consume('4', "no-server", "ended", RECORDING, hosted = false))
        assertCard(card = true, join = false, listen = true)
    }

    @Test
    fun roomEndingWhileOpenSwapsJoinForTheRecording() {
        show(consume('5', "ending", "live", createdAt = now - 10))
        assertCard(card = true, join = true, listen = false)
        consume('6', "ending", "ended", RECORDING)
        compose.waitForIdle()
        assertCard(card = true, join = false, listen = true)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    companion object {
        private const val ROOM = "Friday room"
        private const val JOIN = "Join nest"
        private const val LISTEN = "Listen to recording"
        private const val RECORDING = "https://example.com/room.mp3"

        // The buttons are found by their English text, whatever language the machine runs in.
        private val savedLocale = Locale.getDefault()

        // The preview account launches on Dispatchers.Main, which a headless JVM lacks. Set for the
        // whole class: the compose rule closes its scene after per-test @After methods run.
        @JvmStatic
        @BeforeClass
        fun setUp() {
            Locale.setDefault(Locale.US)
            Dispatchers.setMain(Dispatchers.Unconfined)
        }

        @JvmStatic
        @AfterClass
        fun tearDown() {
            Dispatchers.resetMain()
            Locale.setDefault(savedLocale)
        }
    }
}
