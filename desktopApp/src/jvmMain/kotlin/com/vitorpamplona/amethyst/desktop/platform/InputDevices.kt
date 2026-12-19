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
import java.io.IOException

/**
 * What the kernel says is plugged in, from `/sys/class/input`: each `event*` device's properties and
 * capabilities are world-readable bitmaps, inside a Flatpak too, and need no display connection.
 */
internal object InputDevices {
    /**
     * A phone or a tablet: a touchscreen and neither a mouse nor a touchpad. A laptop with a
     * touchscreen has a touchpad, and a phone docked with a mouse has the mouse.
     */
    fun isTouchOnly(root: File = SYS_INPUT): Boolean {
        val devices = devices(root)
        return devices.any(::isTouchscreen) && devices.none(::isPointer)
    }

    fun hasTouchscreen(root: File = SYS_INPUT): Boolean = devices(root).any(::isTouchscreen)

    private fun devices(root: File): List<File> =
        root
            .listFiles { f -> f.name.startsWith("event") }
            .orEmpty()
            .map { File(it, "device") }

    // Both as udev's input_id tells them apart: not every driver sets the property bits, and then
    // the finger tool, which only touchpads report, decides.
    private fun isTouchscreen(device: File) =
        (device.has("capabilities/abs", ABS_MT_POSITION_X) || device.has("capabilities/abs", ABS_X)) &&
            device.has("capabilities/key", BTN_TOUCH) &&
            !device.has("capabilities/key", BTN_TOOL_PEN) &&
            !device.has("properties", INPUT_PROP_POINTER) &&
            (device.has("properties", INPUT_PROP_DIRECT) || !device.has("capabilities/key", BTN_TOOL_FINGER))

    private fun isPointer(device: File) =
        device.has("properties", INPUT_PROP_POINTER) ||
            (device.has("capabilities/rel", REL_X) && device.has("capabilities/key", BTN_LEFT)) ||
            (device.has("capabilities/key", BTN_TOOL_FINGER) && !device.has("properties", INPUT_PROP_DIRECT))

    private fun File.has(
        bitmap: String,
        bit: Int,
    ): Boolean =
        try {
            hasBit(File(this, bitmap).readText(), bit)
        } catch (_: IOException) {
            false
        }

    /** The kernel prints a bitmap as 64-bit hex words, the highest first, without leading zeros. */
    internal fun hasBit(
        bitmap: String,
        bit: Int,
    ): Boolean {
        val words = bitmap.trim().split(' ')
        val word = words.getOrNull(words.size - 1 - bit / Long.SIZE_BITS)?.toULongOrNull(16) ?: return false
        return (word shr (bit % Long.SIZE_BITS)) and 1uL == 1uL
    }

    private val SYS_INPUT = File("/sys/class/input")

    // linux/input-event-codes.h
    private const val INPUT_PROP_POINTER = 0x00
    private const val INPUT_PROP_DIRECT = 0x01
    private const val REL_X = 0x00
    private const val BTN_LEFT = 0x110
    private const val BTN_TOOL_PEN = 0x140
    private const val BTN_TOOL_FINGER = 0x145
    private const val BTN_TOUCH = 0x14a
    private const val ABS_X = 0x00
    private const val ABS_MT_POSITION_X = 0x35
}
