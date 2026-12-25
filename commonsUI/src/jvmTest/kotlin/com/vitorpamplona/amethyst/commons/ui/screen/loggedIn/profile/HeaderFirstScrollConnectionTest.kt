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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The profile's header collapses before its page scrolls, by drag and by fling. */
@OptIn(ExperimentalTestApi::class)
class HeaderFirstScrollConnectionTest {
    // The pointer goes down at y = 390, on the page just under the header, and moves up.
    private lateinit var outer: ScrollState
    private lateinit var list: LazyListState

    private fun ComposeUiTest.profileLike() {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                outer = rememberScrollState()
                list = remember { LazyListState() }
                val statusBar = remember { mutableIntStateOf(0) }
                // A 400 px window: a 300 px header over a page as tall as the window.
                Box(Modifier.height(400.dp)) {
                    Column(
                        Modifier
                            .verticalScroll(outer)
                            .nestedScroll(HeaderFirstScrollConnection(outer, statusBar)),
                    ) {
                        Box(Modifier.fillMaxWidth().height(300.dp))
                        LazyColumn(Modifier.fillMaxWidth().height(400.dp), state = list) {
                            items(200) { Text("row $it", Modifier.height(50.dp)) }
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    @Test
    fun aDragCollapsesTheHeaderFirstThenScrollsThePage() =
        runComposeUiTest {
            profileLike()
            assertEquals(300, outer.maxValue)

            onRoot().performTouchInput { swipeUp(startY = 350f, endY = 250f, durationMillis = 1000) }
            waitForIdle()
            // All of a slow drag goes to the header while it has room (touch slop aside).
            assertTrue(outer.value in 60..100, "header at ${outer.value}")
            assertEquals(0, list.firstVisibleItemIndex)
            assertEquals(0, list.firstVisibleItemScrollOffset)

            onRoot().performTouchInput { swipeUp(startY = 390f, endY = 10f, durationMillis = 1000) }
            waitForIdle()
            assertEquals(300, outer.value)
            // What the header had no room for moved the page.
            val pageMoved = list.firstVisibleItemIndex * 50 + list.firstVisibleItemScrollOffset
            assertTrue(pageMoved > 100, "page moved $pageMoved")
        }

    @Test
    fun aFlingCollapsesTheHeaderAndCarriesOnIntoThePage() =
        runComposeUiTest {
            profileLike()
            onRoot().performTouchInput { swipeUp(startY = 390f, endY = 290f, durationMillis = 30) }
            waitForIdle()
            assertEquals(300, outer.value)
            val pageMoved = list.firstVisibleItemIndex * 50 + list.firstVisibleItemScrollOffset
            // The drag was 100 px; the fling carried the header the rest of the way and the page past it.
            assertTrue(pageMoved > 0, "page moved $pageMoved")
        }
}
