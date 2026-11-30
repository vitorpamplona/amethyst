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
package com.vitorpamplona.amethyst.ui.broadcast

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.Density
import androidx.core.graphics.Insets
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.pow_mining_title
import com.vitorpamplona.amethyst.commons.service.AppServices
import com.vitorpamplona.amethyst.commons.service.pow.PoWJobPhase
import com.vitorpamplona.amethyst.commons.service.pow.PoWJobState
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.amethyst.commons.ui.broadcast.DisplaySnack
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Sending a DM leaves the IME open. The mining banner is hosted over the full app window rather
 * than inside the chat's IME-padded scaffold, so navigation-bar padding alone leaves it under the
 * keyboard until navigation closes the IME.
 */
@RunWith(AndroidJUnit4::class)
class DisplayBroadcastProgressTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var view: View
    private lateinit var density: Density
    private var viewportHeight = 0

    private val miningTitle = runBlocking { loadStringRes(Res.string.pow_mining_title) }

    @Test
    fun miningBannerMovesAboveTheOpenKeyboard() {
        setBannerContent()
        val keyboardHeight = viewportHeight * 2 / 5

        dispatchIme(0)
        val closedKeyboardBottom = rule.onNodeWithContentDescription(miningTitle).getUnclippedBoundsInRoot().bottom

        dispatchIme(keyboardHeight)

        val bannerBottom = rule.onNodeWithContentDescription(miningTitle).getUnclippedBoundsInRoot().bottom
        val keyboardTop = with(density) { (viewportHeight - keyboardHeight).toDp() }
        assertTrue(
            "Mining banner bottom ($bannerBottom) must be above the IME top ($keyboardTop); " +
                "it stayed at $closedKeyboardBottom when the keyboard opened",
            bannerBottom <= keyboardTop,
        )

        dispatchIme(0)
        assertEquals(
            "Closing the IME must restore the banner's original clearance",
            closedKeyboardBottom,
            rule.onNodeWithContentDescription(miningTitle).getUnclippedBoundsInRoot().bottom,
        )
    }

    private fun setBannerContent() {
        val powQueue = mockk<PoWPublishQueue>(relaxed = true)
        val appServices = mockk<AppServices>()
        val accountViewModel = mockk<AccountViewModel>(relaxed = true)
        every { appServices.powPublishQueue } returns powQueue

        rule.setContent {
            view = LocalView.current
            density = LocalDensity.current
            CompositionLocalProvider(LocalAppServices provides appServices) {
                AmethystPreviewTheme(dark = false) {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { viewportHeight = it.size.height }) {
                        DisplaySnack(
                            activeBroadcasts = persistentListOf(),
                            miningJobs =
                                persistentListOf(
                                    PoWJobState(
                                        id = "dm-send",
                                        kind = 4,
                                        difficulty = 20,
                                        phase = PoWJobPhase.QUEUED,
                                    ),
                                ),
                            onTap = {},
                            accountViewModel = accountViewModel,
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun dispatchIme(bottom: Int) {
        val insets =
            WindowInsetsCompat
                .Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, bottom))
                .setVisible(WindowInsetsCompat.Type.ime(), bottom > 0)
                .build()
        val listener = listenerFor(view) as OnApplyWindowInsetsListener
        rule.runOnUiThread { listener.onApplyWindowInsets(view, insets) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
    }

    /** The same public listener surface Compose's private WindowInsetsHolder exposes to the window. */
    private fun listenerFor(view: View): Any {
        val holderClass = Class.forName("androidx.compose.foundation.layout.WindowInsetsHolder")
        val companion =
            holderClass.getDeclaredField("Companion").run {
                isAccessible = true
                get(null)
            }
        val holder =
            companion.javaClass
                .getDeclaredMethod("getOrCreateFor", View::class.java)
                .run {
                    isAccessible = true
                    invoke(companion, view)
                }
        return holderClass.getDeclaredField("insetsListener").run {
            isAccessible = true
            get(holder)!!
        }
    }
}
