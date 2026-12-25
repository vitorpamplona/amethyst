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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.publicChannels.nip53LiveActivities.header

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip53LiveActivities.LiveActivitiesChannel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent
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

/** The details under the top bar: short for a voice room, unchanged for a stream. */
class LongLiveActivityChannelHeaderUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val author = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val other = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
    private val third = "82341f882b6eabcd2ba7f1ef90aad961cf074af15b9ef44a09f9d2a8fbfbe6a2"

    /** LocalCache holds channels weakly: kept here so they outlive a collection. */
    private val held = ArrayList<LiveActivitiesChannel>()

    private fun room(
        seed: Char,
        vararg tags: Array<String>,
    ) = consume(MeetingSpaceEvent("e$seed".repeat(32), author, TimeUtils.now(), arrayOf(arrayOf("d", "header-$seed"), arrayOf("title", "Room"), *tags), "", SIG))

    private fun stream(
        seed: Char,
        vararg tags: Array<String>,
    ) = consume(LiveActivitiesEvent("e$seed".repeat(32), author, TimeUtils.now(), arrayOf(arrayOf("d", "header-$seed"), arrayOf("title", "Stream"), *tags), "", SIG))

    private fun consume(event: Event): LiveActivitiesChannel {
        val channel = LocalCache.getOrCreateLiveChannel(Address(event.kind, event.pubKey, event.tags.first { it[0] == "d" }[1]))
        held += channel
        LocalCache.justConsume(event, null, wasVerified = true)
        return channel
    }

    private fun show(channel: LiveActivitiesChannel) {
        val nav = mockk<INav>(relaxed = true)
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                Column { LongLiveActivityChannelHeader(channel, accountViewModel = mockAccountViewModel(), nav = nav) }
            }
        }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun waitFor(text: String) = compose.waitUntil(5_000) { count(text) > 0 }

    @Test
    fun roomLabelsOnlyItsAuthorAsHost() {
        show(room('1', arrayOf("p", other, "", "Host"), arrayOf("p", third, "", "speaker")))
        // Participants load in the background: the speaker comes after the tagged host.
        waitFor("Speaker")
        assertEquals(1, count(HOST))
        assertEquals(0, count(OWNER))
    }

    @Test
    fun roomDoesNotListItsAuthorTwice() {
        show(room('2', arrayOf("p", author, "", "speaker"), arrayOf("p", third, "", "moderator")))
        waitFor("Moderator")
        assertEquals(1, count(HOST))
        assertEquals(0, count("Speaker"))
    }

    @Test
    fun roomLeavesOutTheDateAndTheEmptyDescription() {
        show(room('3', arrayOf("summary", " ")))
        waitFor(HOST)
        assertEquals(0, count(CREATED))
        assertEquals(0, count(NO_DESCRIPTION))
    }

    @Test
    fun streamKeepsOwnerDateAndTaggedHost() {
        show(stream('4', arrayOf("p", other, "", "Host")))
        waitFor(HOST)
        assertEquals(1, count(OWNER))
        assertEquals(1, count(CREATED))
        assertEquals(1, count(NO_DESCRIPTION))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    companion object {
        private val SIG = "0".repeat(128)
        private const val HOST = "Host"
        private const val OWNER = "Owner"
        private const val CREATED = "Created at"
        private const val NO_DESCRIPTION = "This group does not have a description or rules. Talk to the owner to add one"

        // Labels are found by their English text, whatever language the machine runs in.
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
