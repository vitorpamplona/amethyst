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
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.IOException
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** This computer's clipboard, as text. */
interface HostClipboard {
    /** Its text, or null when it holds none (or another program has it open). */
    suspend fun text(): String?

    suspend fun set(text: String)
}

object SystemHostClipboard : HostClipboard {
    private const val TAG = "HostClipboard"

    override suspend fun text(): String? =
        withContext(Dispatchers.IO) {
            try {
                val clipboard = Toolkit.getDefaultToolkit().systemClipboard
                if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) clipboard.getData(DataFlavor.stringFlavor) as? String else null
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Another program has the clipboard", e)
                null
            } catch (e: UnsupportedFlavorException) {
                Log.w(TAG, "The clipboard changed while it was read", e)
                null
            } catch (e: IOException) {
                Log.w(TAG, "Could not read the clipboard", e)
                null
            }
        }

    override suspend fun set(text: String) =
        withContext(Dispatchers.IO) {
            try {
                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Another program has the clipboard", e)
            }
        }
}

/**
 * Keeps one device's clipboard and this computer's in step while the user works on the device, so a
 * copy on either side pastes on the other.
 *
 * The user's focus decides the direction. Going to the device ([focus]) brings the computer's text
 * along; a copy made on the device goes to the computer only while the user is there, or has just
 * left. An agent copying on a device nobody is using never touches the user's clipboard.
 */
class ClipboardSync(
    private val device: DeviceClipboard,
    private val host: HostClipboard = SystemHostClipboard,
    private val time: TimeSource = TimeSource.Monotonic,
) {
    private val lock = Mutex()

    /** The text on the device's clipboard, when this knows it: it needn't be sent again, nor sent back. */
    private var onDevice: String? = null

    /**
     * Set while the device holds something of its own that isn't text (a picture the user copied
     * there): the computer's text as it was then, which must not replace it.
     */
    private var passedOver: PassedOver? = null

    private class PassedOver(
        val hostText: String?,
    )

    @Volatile
    private var focused = false

    @Volatile
    private var leftAt: TimeMark? = null

    private fun justLeft() = leftAt?.let { it.elapsedNow() < JUST_LEFT } == true

    /** The user went to the device: its clipboard becomes the computer's. */
    suspend fun focus() {
        focused = true
        try {
            lock.withLock {
                val text = host.text()
                if (text != onDevice && !deviceKeepsItsOwn(text) && sendable(text)) send(text)
            }
        } catch (e: IOException) {
            Log.w(TAG, "The device didn't take the clipboard", e)
        }
    }

    /** The user left the device. */
    fun blur() {
        if (focused) leftAt = time.markNow()
        focused = false
    }

    /**
     * Pastes the computer's text into what is focused on the device, seen as [screen]. With the paste
     * key, so a line break in it doesn't press Enter; where the key would have the device ask first
     * ([DeviceClipboard.asksToPaste]), a key or an id goes in typed instead ([typesAsIs]).
     */
    suspend fun paste(screen: DeviceScreen) {
        val typed =
            lock.withLock {
                val text = host.text()
                when {
                    deviceKeepsItsOwn(text) -> null

                    !sendable(text) -> return

                    device.asksToPaste && typesAsIs(text) && screen.canType(text) -> text

                    // Sent even when it should be there: a device that was reset lost it without saying.
                    else -> null.also { send(text) }
                }
            }
        if (typed != null) screen.type(typed) else screen.key(DeviceKey.PASTE)
    }

    private fun deviceKeepsItsOwn(hostText: String?) = passedOver?.let { it.hostText == hostText } == true

    @OptIn(ExperimentalContracts::class)
    private fun sendable(text: String?): Boolean {
        contract { returns(true) implies (text != null) }
        if (text.isNullOrEmpty()) return false
        if (text.length <= MAX_CHARS) return true
        Log.w(TAG) { "Not sending a clipboard of ${text.length} characters to the device" }
        return false
    }

    /**
     * Whether [text] comes out as it is when typed: iOS corrects words as they are typed ("gm" and a
     * space became "Gmail"), but leaves a run of letters and digits alone, as an npub or a hex key is.
     */
    private fun typesAsIs(text: String) = text.length <= MAX_TYPED && text.any { it in '0'..'9' } && text.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }

    private suspend fun send(text: String) {
        var sent = false
        try {
            device.set(text)
            sent = true
        } finally {
            // Failed or cut short (the user left meanwhile), it may hold either text.
            onDevice = if (sent) text else null
            passedOver = null
        }
    }

    /** Brings the copies made on the device over, for as long as it runs: while the device is shown. */
    suspend fun followDevice() {
        while (true) {
            try {
                device.copies().collect { text -> lock.withLock { copied(text) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Log.w(TAG, "The device's clipboard can't be followed now", e)
            }
            delay(RETRY)
        }
    }

    private suspend fun copied(text: String) {
        val before = onDevice
        if (text.isEmpty()) {
            onDevice = null
            passedOver = if (focused || justLeft()) PassedOver(host.text()) else null
            return
        }
        if (text == before) return
        onDevice = text
        passedOver = null
        // One that arrives after the user left gives way to what they copied since.
        if (focused || (justLeft() && host.text().let { it == null || it == before })) host.set(text)
    }

    companion object {
        private const val TAG = "ClipboardSync"

        /** A simulator's copy takes about a second to read: one made just before leaving still counts. */
        private val JUST_LEFT = 3.seconds
        private val RETRY = 10.seconds

        /**
         * Longer than this, answering the device's question is quicker than watching it type: a
         * simulator takes about 10 ms a key. An npub or a hex key fits.
         */
        private const val MAX_TYPED = 300

        /** Android refuses a clipboard past about a megabyte (a binder transaction). */
        private const val MAX_CHARS = 250_000
    }
}
