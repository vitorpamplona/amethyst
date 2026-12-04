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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.muteSets

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.toImmutableList
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the hub draws for each kind of row, from plain data. */
class MuteSetsListUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val me = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val curator = "7fa56f5d6962ab1e3cd424e758c3002b8665f7b0d8dcee9fe9e288d7751ac194"

    private fun owned(
        dTag: String,
        title: String?,
        words: Int,
    ) = OwnedMuteSet(MuteSetEvent.createAddress(me, dTag), title, null, List(words) { "w$it" }, TimeUtils.now() - 2 * TimeUtils.ONE_DAY)

    private fun subscribed(
        dTag: String,
        title: String?,
        words: Int,
        state: SubscribedMuteSet.State,
    ) = SubscribedMuteSet(
        address = MuteSetEvent.createAddress(curator, dTag),
        relayHint = null,
        title = title,
        description = null,
        words = List(words) { "w$it" },
        rawWordCount = words,
        createdAt = if (state == SubscribedMuteSet.State.Unavailable) null else TimeUtils.now() - 3 * TimeUtils.ONE_HOUR,
        state = state,
    )

    private val openedOwned = mutableListOf<String>()
    private val openedSubscribed = mutableListOf<String>()
    private val removed = mutableListOf<String>()

    private fun show(
        owned: List<OwnedMuteSet>,
        subscribed: List<SubscribedMuteSet>,
    ) {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MuteSetsList(owned.toImmutableList(), subscribed.toImmutableList(), onOpenOwned = { openedOwned += it.identifier }) { set ->
                    SubscribedMuteSetRow(
                        set = set,
                        curatorName = { "Curator" },
                        curatorPicture = { Box {} },
                        onOpen = { openedSubscribed += set.address.dTag },
                        onRemove = { removed += set.address.dTag },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun emptyHubShowsOnlyTheHint() {
        show(emptyList(), emptyList())
        assertTrue(shown(HINT))
        assertFalse(shown("Your lists"))
        assertFalse(shown("Subscribed"))
    }

    @Test
    fun ownListsOnly() {
        show(listOf(owned("a", "Crypto giveaway spam", 23), owned("b", null, 1)), emptyList())
        assertTrue(shown("Your lists"))
        assertFalse(shown("Subscribed"))
        assertTrue(shown("Crypto giveaway spam"))
        assertTrue(shown("23 words · updated 2d"))
        assertTrue(shown("Untitled list"))
        assertTrue(shown("1 word · updated 2d"), "a single word takes the singular")
        assertTrue(shown(HINT))

        compose.onNodeWithText("Crypto giveaway spam").performClick()
        assertEquals(listOf("a"), openedOwned)
    }

    @Test
    fun subscribedRowsInEveryState() {
        show(
            emptyList(),
            listOf(
                subscribed("loaded", "Phishing domains", 142, SubscribedMuteSet.State.Loaded),
                subscribed("remembered", "Engagement bait", 31, SubscribedMuteSet.State.Remembered),
                subscribed("over", "Every word ever", 900, SubscribedMuteSet.State.OverLimit),
                subscribed("missing", null, 0, SubscribedMuteSet.State.Unavailable),
            ),
        )
        assertFalse(shown("Your lists"))
        assertTrue(shown("Subscribed"))
        assertTrue(shown("by Curator · 142 words · updated 3h"))
        assertTrue(shown("by Curator · 31 words · updated 3h"))
        assertTrue(shown("Every word ever"))
        assertTrue(shown("by Curator · Not applied: word limit reached"))
        assertFalse(shown("900 words"), "an over-limit set shows the warning in place of its count")
        assertTrue(shown("Unavailable list"))
        assertTrue(shown("Deleted by its owner, or not found"))
        assertTrue(shown("by Curator · missing"), "an unavailable row names its curator and its d tag")

        compose.onNodeWithText("Phishing domains").performClick()
        compose.onNodeWithText("Unavailable list").performClick()
        assertEquals(listOf("loaded"), openedSubscribed, "an unavailable row is not a tap target")

        compose.onNodeWithText("Remove").performClick()
        assertEquals(listOf("missing"), removed)
    }

    @Test
    fun twoUnavailableSetsByOneCuratorReadDifferently() {
        show(
            emptyList(),
            listOf(
                subscribed("seed-missing", null, 0, SubscribedMuteSet.State.Unavailable),
                subscribed("airdrop-domains", null, 0, SubscribedMuteSet.State.Unavailable),
            ),
        )
        assertEquals(2, compose.onAllNodesWithText("Unavailable list").fetchSemanticsNodes().size)
        assertTrue(shown("by Curator · seed-mis"), "the d tag is cut to its first 8 characters")
        assertTrue(shown("by Curator · airdrop-"))
        assertFalse(shown("seed-missing"), "the whole d tag is not shown")
    }

    @Test
    fun aSubscriptionToAnOwnListShowsInBothSections() {
        val own = owned("mine", "Mine", 3)
        val sub = SubscribedMuteSet(own.address, null, "Mine", null, own.words, 3, own.createdAt, SubscribedMuteSet.State.Loaded)
        show(listOf(own), listOf(sub))
        assertEquals(2, compose.onAllNodesWithText("Mine").fetchSemanticsNodes().size)
    }

    companion object {
        const val HINT = "To subscribe to a list, open one that someone has shared and tap Subscribe."
    }
}
