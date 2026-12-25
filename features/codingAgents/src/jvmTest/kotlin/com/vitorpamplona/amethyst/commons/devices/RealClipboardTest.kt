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

import com.vitorpamplona.amethyst.commons.devices.android.AndroidBackend
import com.vitorpamplona.amethyst.commons.devices.ios.SimulatorConnection
import com.vitorpamplona.devicecore.ProcessCommandRunner
import com.vitorpamplona.devicecore.input.DeviceKey
import com.vitorpamplona.iossimulator.XcodeTools
import com.vitorpamplona.iossimulator.idb.HidStep
import com.vitorpamplona.iossimulator.idb.IdbCompanion
import com.vitorpamplona.iossimulator.simctl.Simctl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The clipboard against devices that run now, with a text field focused on each:
 * `CLIPBOARD_IT_ANDROID=<emulator serial> CLIPBOARD_IT_IOS=<booted udid> ./gradlew
 * :features:codingAgents:test --tests '*RealClipboardTest*'`. Skipped without them. A stand-in plays the
 * computer's clipboard, so the real one is never touched. Leaves the field filled.
 */
class RealClipboardTest {
    private class FakeHost(
        text: String,
    ) : HostClipboard {
        val held = MutableStateFlow(text)

        override suspend fun text() = held.value

        override suspend fun set(text: String) {
            held.value = text
        }
    }

    private suspend fun roundTrip(
        connection: DeviceDriver,
        scope: CoroutineScope,
        text: String,
        selectAll: suspend () -> Unit,
    ) {
        val host = FakeHost(text)
        val sync = ClipboardSync(connection.clipboard!!, host)
        scope.launch { sync.followDevice() }
        delay(3_000)

        sync.focus()
        // Over whatever the field holds, so it can run again.
        selectAll()
        delay(500)
        sync.paste(connection.screen())
        delay(1_500)
        // Typed after it, so what comes back isn't just what went in.
        connection.type("z")
        delay(1_000)
        selectAll()
        delay(1_000)
        connection.press(DeviceKey.COPY)
        val started = System.nanoTime()
        val back = withTimeout(10_000) { host.held.first { it != text } }
        println("${connection.platform}: the device's copy came back in ${(System.nanoTime() - started) / 1_000_000} ms")
        assertEquals(text + "z", back.trim())
    }

    @Test
    fun anEmulatorsClipboardGoesBothWays() {
        val serial = System.getenv("CLIPBOARD_IT_ANDROID") ?: return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            runBlocking {
                val connection = AndroidBackend(scope = scope).androidConnection(serial)
                roundTrip(connection, scope, "gm \u00fcn\u00ef \ud83e\udee1 ${System.currentTimeMillis()}") { connection.adb.shell(serial, "input", "keycombination", "113", "29") }
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aSimulatorsClipboardGoesBothWays() {
        val udid = System.getenv("CLIPBOARD_IT_IOS") ?: return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val tools = XcodeTools()
        val log = File.createTempFile("idb-", ".log").also { it.deleteOnExit() }
        try {
            runBlocking {
                // Its own companion, and no IosBackend: that one looks after the copies it finds.
                IdbCompanion.start(tools.idbCompanion!!, udid, log).use { companion ->
                    val connection = SimulatorConnection(udid, companion.client, Simctl(File("/usr/bin/xcrun"), ProcessCommandRunner), companion.client.describe())
                    val selectAll = suspend { companion.client.hid(listOf(HidStep.Key(227, true), HidStep.Key(4, true), HidStep.Key(4, false), HidStep.Key(227, false))) }
                    // What the panel types: for the rest iOS asks, and someone has to answer.
                    roundTrip(connection, scope, "gm${System.currentTimeMillis()}", selectAll)
                    // The longest line the panel types: every key of it has to arrive.
                    roundTrip(connection, scope, (0 until 60).joinToString("") { "%04dx".format(it) }, selectAll)
                }
            }
        } finally {
            scope.cancel()
        }
    }
}
