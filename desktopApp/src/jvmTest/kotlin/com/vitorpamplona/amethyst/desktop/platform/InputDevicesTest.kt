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
package com.vitorpamplona.amethyst.desktop.platform

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InputDevicesTest {
    private val root = createTempDirectory("input-devices").toFile()

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun aPhoneIsTouchOnly() {
        touchscreen()
        powerKey()
        assertTrue(InputDevices.isTouchOnly(root))
    }

    @Test
    fun aDockedPhoneWithAMouseIsNot() {
        touchscreen()
        mouse()
        assertFalse(InputDevices.isTouchOnly(root))
    }

    @Test
    fun aTouchscreenLaptopIsNot() {
        touchscreen()
        touchpad()
        assertFalse(InputDevices.isTouchOnly(root))
        assertTrue(InputDevices.hasTouchscreen(root))
    }

    @Test
    fun aTouchscreenWhoseDriverSetsNoPropertyCounts() {
        touchscreen(properties = "0")
        assertTrue(InputDevices.isTouchOnly(root))
    }

    @Test
    fun aTouchpadWhoseDriverSetsNoPropertyIsAPointer() {
        touchscreen()
        touchpad(properties = "0")
        assertFalse(InputDevices.isTouchOnly(root))
    }

    @Test
    fun noTouchscreenIsNot() {
        powerKey()
        assertFalse(InputDevices.isTouchOnly(root))
        assertFalse(InputDevices.hasTouchscreen(root))
    }

    @Test
    fun noInputFolderIsNot() {
        assertFalse(InputDevices.isTouchOnly(File(root, "missing")))
    }

    // As /sys prints them, from real devices.
    private fun touchscreen(properties: String = "2") = device("event0", properties = properties, rel = "0", key = "400 0 0 0 0 0", abs = "260800000000003")

    private fun powerKey() = device("event1", properties = "0", rel = "0", key = "10000000000000 0", abs = "0")

    private fun mouse() = device("event2", properties = "0", rel = "903", key = "1f0000 0 0 0 0", abs = "0")

    private fun touchpad(properties: String = "5") = device("event3", properties = properties, rel = "0", key = "e520 10000 0 0 0 0", abs = "2e0800000000003")

    private fun device(
        name: String,
        properties: String,
        rel: String,
        key: String,
        abs: String,
    ) {
        val device = File(root, "$name/device")
        val capabilities = File(device, "capabilities")
        check(capabilities.mkdirs())
        File(device, "properties").writeText("$properties\n")
        File(capabilities, "rel").writeText("$rel\n")
        File(capabilities, "key").writeText("$key\n")
        File(capabilities, "abs").writeText("$abs\n")
    }
}
