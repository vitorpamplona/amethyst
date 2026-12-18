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
package com.vitorpamplona.amethyst.commons.devices

import com.vitorpamplona.devicecore.clipboard.DeviceClipboard
import com.vitorpamplona.devicecore.input.DeviceKey
import com.vitorpamplona.devicecore.screen.DeviceScreen
import com.vitorpamplona.devicecore.screen.PointerAction
import com.vitorpamplona.devicecore.screen.ScreenFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Which side's text goes where, and when the user's clipboard is left alone. */
@OptIn(ExperimentalCoroutinesApi::class)
class ClipboardSyncTest {
    private class FakeHost(
        var text: String?,
    ) : HostClipboard {
        override suspend fun text() = text

        override suspend fun set(text: String) {
            this.text = text
        }
    }

    /** Echoes what it is given as a copy of its own, as both real ones may. */
    private class FakeDevice : DeviceClipboard {
        val given = mutableListOf<String>()
        val copied = MutableSharedFlow<String>(extraBufferCapacity = 8)
        var failing = false
        var brokenStreams = 0
        override var asksToPaste = false

        override suspend fun set(text: String) {
            if (failing) throw IOException("gone")
            given += text
            copied.emit(text)
        }

        override fun copies(): Flow<String> = if (brokenStreams-- > 0) flow { throw IOException("not now") } else copied
    }

    private class FakeScreen : DeviceScreen {
        val did = mutableListOf<String>()
        override val streams = true

        override fun frames(
            maxWidth: Int,
            maxHeight: Int,
        ): Flow<ScreenFrame> = emptyFlow()

        override suspend fun pointer(
            action: PointerAction,
            fx: Float,
            fy: Float,
            frame: ScreenFrame,
        ) = Unit

        override suspend fun key(key: DeviceKey) {
            did += key.name
        }

        override fun canType(text: String) = text.all { it.code < 0x7f }

        override suspend fun type(text: String) {
            did += "type $text"
        }
    }

    private val screen = FakeScreen()
    private val device = FakeDevice()
    private val host = FakeHost("from the computer")

    private fun TestScope.sync() =
        ClipboardSync(device, host, testScheduler.timeSource).also {
            backgroundScope.launch { it.followDevice() }
            runCurrent()
        }

    @Test
    fun goingToTheDeviceBringsTheComputersText() =
        runTest {
            val sync = sync()
            assertEquals(emptyList(), device.given)
            sync.focus()
            assertEquals(listOf("from the computer"), device.given)
            // Coming back with nothing new sends nothing; with something new, it goes.
            sync.blur()
            sync.focus()
            assertEquals(1, device.given.size)
            sync.blur()
            host.text = "newer"
            sync.focus()
            assertEquals(listOf("from the computer", "newer"), device.given)
        }

    @Test
    fun aCopyOnTheDeviceReachesTheComputerAndIsNotSentBack() =
        runTest {
            val sync = sync()
            sync.focus()
            device.copied.emit("from the device")
            runCurrent()
            assertEquals("from the device", host.text)
            sync.blur()
            sync.focus()
            assertEquals(listOf("from the computer"), device.given)
        }

    @Test
    fun aCopyJustBeforeLeavingStillCounts() =
        runTest {
            val sync = sync()
            sync.focus()
            sync.blur()
            advanceTimeBy(1_000)
            device.copied.emit("read late")
            runCurrent()
            assertEquals("read late", host.text)
        }

    @Test
    fun aCopyOnADeviceNobodyUsesLeavesTheComputerAlone() =
        runTest {
            val sync = sync()
            device.copied.emit("an agent's, before anyone came")
            runCurrent()
            assertEquals("from the computer", host.text)

            sync.focus()
            sync.blur()
            advanceTimeBy(10_000)
            device.copied.emit("an agent's, after")
            runCurrent()
            assertEquals("from the computer", host.text)
            // The device holds something else now, so the computer's text goes again.
            sync.focus()
            assertEquals(listOf("from the computer", "from the computer"), device.given)
        }

    @Test
    fun pastingSendsWhatTheDeviceDoesNotHoldYet() =
        runTest {
            val sync = sync()
            sync.focus()
            sync.paste(screen)
            assertEquals(1, device.given.size)
            host.text = "copied meanwhile"
            sync.paste(screen)
            assertEquals("copied meanwhile", device.given.last())
            assertEquals(listOf("PASTE", "PASTE"), screen.did)
            host.text = null
            sync.paste(screen)
            host.text = "x".repeat(1_000_000)
            sync.paste(screen)
            assertEquals(2, device.given.size)
            assertEquals(2, screen.did.size)
        }

    @Test
    fun aDeviceThatAsksGetsTypedWhatCanBeAndPastedTheRest() =
        runTest {
            device.asksToPaste = true
            val sync = sync()
            sync.paste(screen)
            host.text = "two\nlines"
            sync.paste(screen)
            host.text = "\u00fc"
            sync.paste(screen)
            assertEquals(listOf("type from the computer", "PASTE", "PASTE"), screen.did)
            // Its own Paste menu works either way.
            assertEquals(listOf("from the computer", "two\nlines", "\u00fc"), device.given)
        }

    @Test
    fun aFailedSendIsTriedAgain() =
        runTest {
            val sync = sync()
            device.failing = true
            sync.focus()
            assertFailsWith<IOException> { sync.paste(screen) }
            device.failing = false
            sync.paste(screen)
            assertEquals(listOf("from the computer"), device.given)
        }

    @Test
    fun aStreamThatFailsIsFollowedAgain() =
        runTest {
            device.brokenStreams = 1
            val sync = sync()
            sync.focus()
            advanceTimeBy(11_000)
            device.copied.emit("after it came back")
            runCurrent()
            assertEquals("after it came back", host.text)
        }
}
