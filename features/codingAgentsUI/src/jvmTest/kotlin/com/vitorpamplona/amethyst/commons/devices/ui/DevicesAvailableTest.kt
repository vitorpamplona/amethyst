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

import com.vitorpamplona.amethyst.commons.devices.DeviceInfo
import com.vitorpamplona.amethyst.commons.devices.DeviceKind
import com.vitorpamplona.amethyst.commons.devices.DevicePlatform
import com.vitorpamplona.amethyst.commons.devices.DeviceStatus
import com.vitorpamplona.amethyst.commons.devices.DevicesState
import com.vitorpamplona.amethyst.commons.devices.StartableDevice
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When the Devices panel's icon is on the strip and the rail. */
class DevicesAvailableTest {
    @Test
    fun noSdkNoXcodeNoDevicesHidesIt() {
        assertFalse(hasDevicesToShow(DevicesState(loaded = true), emptyMap()))
    }

    @Test
    fun anInstalledEmulatorShowsIt() {
        val avd = StartableDevice(id = "Pixel_9", platform = DevicePlatform.ANDROID, name = "Pixel 9", detail = "API 36", rank = "36")
        assertTrue(hasDevicesToShow(DevicesState(startable = listOf(avd), loaded = true), emptyMap()))
    }

    @Test
    fun aPluggedInPhoneShowsIt() {
        val phone = DeviceInfo(serial = "R58N", name = "Galaxy", platform = DevicePlatform.ANDROID, kind = DeviceKind.entries.last(), status = DeviceStatus.entries.last())
        assertTrue(hasDevicesToShow(DevicesState(devices = listOf(phone), loaded = true), emptyMap()))
    }

    @Test
    fun aChatWorkingOnADeviceKeepsIt() {
        // Its device may be gone from the last look (stopped, unplugged): the chat still points at it.
        assertTrue(hasDevicesToShow(DevicesState(loaded = true), mapOf("chat-1" to "emulator-5554")))
    }
}
