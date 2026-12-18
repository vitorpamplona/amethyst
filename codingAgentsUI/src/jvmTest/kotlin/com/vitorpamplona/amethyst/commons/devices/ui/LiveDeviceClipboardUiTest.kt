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
package com.vitorpamplona.amethyst.commons.devices.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.devices.DeviceDriver
import com.vitorpamplona.amethyst.commons.devices.HostClipboard
import com.vitorpamplona.devicecore.clipboard.DeviceClipboard
import com.vitorpamplona.devicecore.input.DeviceKey
import com.vitorpamplona.devicecore.screen.DeviceScreen
import com.vitorpamplona.devicecore.screen.PixelFormat
import com.vitorpamplona.devicecore.screen.PointerAction
import com.vitorpamplona.devicecore.screen.ScreenFrame
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import org.junit.Rule
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals

/** The panel's side of the clipboard: a click on the device, the window's focus, and the copy and paste keys. */
class LiveDeviceClipboardUiTest {
    @get:Rule
    val compose = createComposeRule()

    private class FakeHost : HostClipboard {
        @Volatile
        var held = "from the computer"

        override suspend fun text() = held

        override suspend fun set(text: String) {
            held = text
        }
    }

    private class FakeClipboard : DeviceClipboard {
        val given = CopyOnWriteArrayList<String>()
        val copied = MutableSharedFlow<String>(extraBufferCapacity = 8)

        override suspend fun set(text: String) {
            given += text
        }

        override fun copies(): Flow<String> = copied
    }

    private class FakeScreen : DeviceScreen {
        val keys = CopyOnWriteArrayList<DeviceKey>()
        override val streams = true

        override fun frames(
            maxWidth: Int,
            maxHeight: Int,
        ): Flow<ScreenFrame> =
            flow {
                emit(ScreenFrame(9, 20, PixelFormat.RGBA8888, ByteArray(9 * 20 * 4), 0))
                awaitCancellation()
            }

        override suspend fun pointer(
            action: PointerAction,
            fx: Float,
            fy: Float,
            frame: ScreenFrame,
        ) = Unit

        override suspend fun key(key: DeviceKey) {
            keys += key
        }

        override suspend fun type(text: String) = Unit
    }

    private val host = FakeHost()
    private val clipboard = FakeClipboard()
    private val phone = FakeScreen()
    private val elsewhere = FocusRequester()
    private var windowFocused by mutableStateOf(true)

    private fun show() {
        val driver =
            mockk<DeviceDriver>(relaxed = true) {
                every { serial } returns "fake-clipboard"
                every { clipboard } returns this@LiveDeviceClipboardUiTest.clipboard
                coEvery { screen() } returns phone
            }
        val window =
            object : WindowInfo {
                override val isWindowFocused get() = windowFocused
            }
        compose.setContent {
            CompositionLocalProvider(LocalWindowInfo provides window) {
                Column {
                    Box(Modifier.size(10.dp).focusRequester(elsewhere).focusable())
                    LiveDeviceScreen(driver, emptyFlow(), "Claude", Modifier.size(180.dp, 400.dp).testTag("device"), host)
                }
            }
        }
        // The stream is decoded off the test's clock: a click counts once there is a frame.
        compose.waitUntil(5_000) { compose.runOnIdle { true } && clipboard.copied.subscriptionCount.value > 0 }
    }

    private fun clickDevice() {
        compose.waitUntil(5_000) {
            compose.onNodeWithTag("device").performMouseInput { click() }
            compose.waitForIdle()
            clipboard.given.isNotEmpty()
        }
    }

    @Test
    fun clickingTheDeviceBringsTheClipboardAndItsCopiesComeBack() {
        show()
        assertEquals(emptyList(), clipboard.given.toList(), "nothing goes to a device nobody clicked")
        clipboard.copied.tryEmit("an agent's")
        compose.waitForIdle()
        assertEquals("from the computer", host.held)

        clickDevice()
        assertEquals(listOf("from the computer"), clipboard.given.toList())

        clipboard.copied.tryEmit("from the device")
        compose.waitUntil(5_000) { host.held == "from the device" }
    }

    @Test
    fun comingBackToTheWindowBringsWhatWasCopiedOutside() {
        show()
        clickDevice()
        compose.runOnIdle { windowFocused = false }
        compose.waitForIdle()
        host.held = "copied in another program"
        assertEquals(1, clipboard.given.size)
        compose.runOnIdle { windowFocused = true }
        compose.waitUntil(5_000) { clipboard.given.lastOrNull() == "copied in another program" }

        compose.runOnIdle { elsewhere.requestFocus() }
        compose.waitForIdle()
        host.held = "copied in this window"
        clickDevice()
        compose.waitUntil(5_000) { clipboard.given.lastOrNull() == "copied in this window" }
    }

    @Test
    fun theCopyAndPasteKeysReachTheDevice() {
        show()
        clickDevice()
        compose.onRoot().performKeyInput {
            withKeyDown(Key.MetaLeft) {
                pressKey(Key.C)
                pressKey(Key.X)
                pressKey(Key.V)
            }
        }
        compose.waitUntil(5_000) { phone.keys.size == 3 }
        assertEquals(listOf(DeviceKey.COPY, DeviceKey.CUT, DeviceKey.PASTE), phone.keys.toList())
    }

    @Test
    fun altGrLettersAreNotShortcuts() {
        show()
        clickDevice()
        // AltGr reports Ctrl+Alt on Windows: a Polish "ź" (AltGr+X) must not cut the selection.
        compose.onRoot().performKeyInput {
            withKeyDown(Key.CtrlLeft) { withKeyDown(Key.AltRight) { pressKey(Key.X) } }
            withKeyDown(Key.CtrlLeft) { pressKey(Key.C) }
        }
        compose.waitUntil(5_000) { DeviceKey.COPY in phone.keys }
        assertEquals(listOf(DeviceKey.COPY), phone.keys.toList())
    }
}
