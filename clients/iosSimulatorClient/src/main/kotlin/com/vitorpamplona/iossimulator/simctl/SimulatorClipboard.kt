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
package com.vitorpamplona.iossimulator.simctl

import com.vitorpamplona.devicecore.clipboard.DeviceClipboard
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.mapNotNull
import java.io.IOException

/** One simulator's pasteboard, through simctl. */
class SimulatorClipboard(
    private val simctl: Simctl,
    private val udid: String,
) : DeviceClipboard {
    /** "… would like to paste from CoreSimulatorBridge": a Cmd+V sent in isn't the user's to iOS; its own Paste menu is. */
    override val asksToPaste = true

    override suspend fun set(text: String) = simctl.setPasteboard(udid, text)

    // Reading it takes simctl half a second: of copies made meanwhile, only the last is read.
    override fun copies(): Flow<String> =
        simctl
            .pasteboardChanges(udid)
            .conflate()
            .mapNotNull {
                try {
                    simctl.pasteboard(udid)
                } catch (_: IOException) {
                    // One copy missed, not the rest: a simulator that is gone ends the changes itself.
                    null
                }
            }
}
