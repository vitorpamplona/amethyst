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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.vitorpamplona.amethyst.commons.notifications.NotificationSummaryPeriod
import com.vitorpamplona.amethyst.commons.notifications.NotificationTypeFilter
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.notifications.NotificationSummaryPeriodToggleContent
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.junit.Rule
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UserReactionsRowFilterUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun summaryRowPlacesChartToggleOnLeftAndTogglesFiltersIndependently() {
        var selectedFilter by mutableStateOf(NotificationTypeFilter.ALL)
        var showChart by mutableStateOf(false)
        var chartToggles = 0

        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                Box(modifier = Modifier.width(360.dp).testTag("summary_row")) {
                    UserReactionsRowContent(
                        replyCount = "94",
                        boostCount = "28",
                        reactionCount = "243",
                        zapAmount = "912",
                        showChart = showChart,
                        selectedFilter = selectedFilter,
                        onSelectFilter = { selectedFilter = it },
                        onToggleChart = {
                            chartToggles++
                            showChart = !showChart
                        },
                    )
                }
            }
        }

        val rowBounds = compose.onNodeWithTag("summary_row").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(
            rowBounds.height <= 48.dp,
            "Expected compact single-row summary bar, got height=${rowBounds.height}",
        )

        val chartNode = compose.onNodeWithContentDescription("Toggle 7-day activity chart").assertIsDisplayed()
        val repliesNode = compose.onNodeWithContentDescription("Replies").assertIsDisplayed()
        val repostsNode = compose.onNodeWithContentDescription("Reposts").assertIsDisplayed()
        val reactionsNode = compose.onNodeWithContentDescription("Reactions").assertIsDisplayed()
        val zapsNode = compose.onNodeWithContentDescription("Zaps").assertIsDisplayed()

        // All five controls sit on the same horizontal line.
        val chartBounds = chartNode.getUnclippedBoundsInRoot()
        val chartCenterY = (chartBounds.top.value + chartBounds.bottom.value) / 2f
        val filterNodes = listOf(repliesNode, repostsNode, reactionsNode, zapsNode)
        filterNodes.forEach { node ->
            val bounds = node.getUnclippedBoundsInRoot()
            val centerY = (bounds.top.value + bounds.bottom.value) / 2f
            assertTrue(
                abs(centerY - chartCenterY) <= 4f,
                "Expected filter control ($centerY) on same row as chart button ($chartCenterY)",
            )
            node.assertIsNotSelected()
        }

        // Verify left-to-right non-overlapping order: chart button on left, then the 4 filters.
        val orderedBounds = (listOf(chartNode) + filterNodes).map { it.getUnclippedBoundsInRoot() }
        for (i in 0 until orderedBounds.lastIndex) {
            assertTrue(
                orderedBounds[i].right <= orderedBounds[i + 1].left,
                "Control $i (${orderedBounds[i].right}) overlaps control ${i + 1} (${orderedBounds[i + 1].left})",
            )
        }
        assertTrue(
            orderedBounds.last().right <= rowBounds.right,
            "Last pill (${orderedBounds.last().right}) extends past row right (${rowBounds.right})",
        )

        // Every count text sits fully inside its pill without clipping.
        listOf(
            "94" to repliesNode,
            "28" to repostsNode,
            "243" to reactionsNode,
            "912" to zapsNode,
        ).forEach { (countText, pillNode) ->
            val textBounds = compose.onNodeWithText(countText, useUnmergedTree = true).getUnclippedBoundsInRoot()
            val pillBounds = pillNode.getUnclippedBoundsInRoot()
            assertTrue(
                textBounds.right <= pillBounds.right,
                "Count '$countText' (${textBounds.right}) clipped past pill right (${pillBounds.right})",
            )
        }

        // Clicking the chart button toggles the chart without selecting a filter.
        chartNode.assertIsOff()
        chartNode.performClick()
        compose.waitForIdle()
        assertEquals(1, chartToggles)
        assertTrue(showChart)
        chartNode.assertIsOn()
        assertEquals(NotificationTypeFilter.ALL, selectedFilter)

        // Clicking each filter selects it without toggling the chart.
        repliesNode.performClick()
        compose.waitForIdle()
        assertEquals(NotificationTypeFilter.REPLIES, selectedFilter)
        assertEquals(1, chartToggles)
        repliesNode.assertIsSelected()
        zapsNode.assertIsNotSelected()

        zapsNode.performClick()
        compose.waitForIdle()
        assertEquals(NotificationTypeFilter.ZAPS, selectedFilter)
        assertEquals(1, chartToggles)
        zapsNode.assertIsSelected()
        repliesNode.assertIsNotSelected()

        repostsNode.performClick()
        compose.waitForIdle()
        assertEquals(NotificationTypeFilter.REPOSTS, selectedFilter)
        repostsNode.assertIsSelected()

        reactionsNode.performClick()
        compose.waitForIdle()
        assertEquals(NotificationTypeFilter.REACTIONS, selectedFilter)
        reactionsNode.assertIsSelected()

        // Clicking the active filter toggles back to ALL.
        reactionsNode.performClick()
        compose.waitForIdle()
        assertEquals(NotificationTypeFilter.ALL, selectedFilter)
        reactionsNode.assertIsNotSelected()
        assertEquals(1, chartToggles)
    }

    @Test
    fun largeCountsFitWithoutClippingInsideDefaultSidePanelWidth() {
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                Box(modifier = Modifier.width(360.dp).testTag("summary_row")) {
                    UserReactionsRowContent(
                        replyCount = "1.2k",
                        boostCount = "450",
                        reactionCount = "2.3k",
                        zapAmount = "21.5k",
                        selectedFilter = NotificationTypeFilter.REACTIONS,
                        onSelectFilter = {},
                        onToggleChart = {},
                    )
                }
            }
        }

        val rowBounds = compose.onNodeWithTag("summary_row").getUnclippedBoundsInRoot()
        val chartBounds = compose.onNodeWithContentDescription("Toggle 7-day activity chart").getUnclippedBoundsInRoot()
        listOf(
            "1.2k" to "Replies",
            "450" to "Reposts",
            "2.3k" to "Reactions",
            "21.5k" to "Zaps",
        ).forEach { (countText, description) ->
            val pillBounds = compose.onNodeWithContentDescription(description).getUnclippedBoundsInRoot()
            val textBounds = compose.onNodeWithText(countText, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue(
                pillBounds.left >= chartBounds.right,
                "Filter '$description' (${pillBounds.left}) overlaps left chart button (${chartBounds.right})",
            )
            assertTrue(
                textBounds.right <= pillBounds.right,
                "Large count '$countText' (${textBounds.right}) clipped past pill right (${pillBounds.right})",
            )
            assertTrue(
                pillBounds.right <= rowBounds.right,
                "Filter '$description' (${pillBounds.right}) clipped past row right (${rowBounds.right})",
            )
        }
    }

    @Test
    fun periodToggleSwitchesBetween24hAnd7d() {
        var period by mutableStateOf(NotificationSummaryPeriod.LAST_24H)

        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                NotificationSummaryPeriodToggleContent(
                    selectedPeriod = period,
                    onSelectPeriod = { period = it },
                )
            }
        }

        val p24h = compose.onNodeWithContentDescription("Last 24 hours").assertIsDisplayed()
        val p7d = compose.onNodeWithContentDescription("Last 7 days").assertIsDisplayed()

        p24h.assertIsSelected()
        p7d.assertIsNotSelected()

        p7d.performClick()
        compose.waitForIdle()
        assertEquals(NotificationSummaryPeriod.LAST_7D, period)
        p7d.assertIsSelected()
        p24h.assertIsNotSelected()

        p24h.performClick()
        compose.waitForIdle()
        assertEquals(NotificationSummaryPeriod.LAST_24H, period)
        p24h.assertIsSelected()
    }

    @Test
    fun clickingStatSlotFallsBackToChartToggleWhenFilterCallbackIsNull() {
        var chartToggles = 0

        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                Box(modifier = Modifier.width(360.dp)) {
                    UserReactionsRowContent(
                        replyCount = "4",
                        boostCount = "2",
                        reactionCount = "12",
                        zapAmount = "21k",
                        onSelectFilter = null,
                        onToggleChart = { chartToggles++ },
                    )
                }
            }
        }

        compose.onNodeWithText("21k").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, chartToggles)
    }
}
