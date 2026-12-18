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
package com.vitorpamplona.androiddevice.emulator

import com.vitorpamplona.devicecore.clipboard.DeviceClipboard
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * The emulator's clipboard, over its gRPC endpoint. Only an emulator has one to share: since
 * Android 10 a phone lets no one but the app in front (or the keyboard) read it, adb included.
 */
class EmulatorClipboard(
    private val controller: EmulatorController,
) : DeviceClipboard {
    override suspend fun set(text: String) = controller.setClipboard(text)

    override fun copies(): Flow<String> =
        flow {
            // The stream opens with what is there already, but only when there is something.
            val before = controller.clipboard()
            var first = true
            controller.clipboards().collect { text ->
                val old = first && text == before
                first = false
                if (!old && text.isNotEmpty()) emit(text)
            }
        }
}
