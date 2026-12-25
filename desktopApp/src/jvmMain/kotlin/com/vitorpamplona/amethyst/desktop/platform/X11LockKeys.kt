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

import com.vitorpamplona.quartz.utils.Log
import java.awt.Toolkit
import java.awt.event.KeyEvent

/**
 * Stops every mouse event from asking the X server about the lock keys.
 *
 * Compose reads Caps, Num and Scroll Lock from the toolkit on each mouse move and wheel notch
 * (`getKeyboardModifiers` in its `ComposeSceneMediator`). macOS and Windows answer from memory. On X11
 * the JDK asks the server each time (`XToolkit.getModifierState`: `XGetModifierMapping`, then
 * `XQueryPointer`, per key), and the UI thread waits for each answer: five round trips an event, thousands
 * a second under a fast mouse, on the one thread that serves every app on the desktop.
 *
 * Nothing in the app reads a lock key from a pointer event. So the JDK's table gets a key symbol no
 * keyboard has for these three keys: Xlib looks it up in its own copy of the keymap, finds no key, and
 * the JDK answers "off" without asking the server. Typing is unaffected: key events carry their own state
 * and don't read this table.
 */
internal object X11LockKeys {
    private val LOCK_KEYS = listOf(KeyEvent.VK_CAPS_LOCK, KeyEvent.VK_NUM_LOCK, KeyEvent.VK_SCROLL_LOCK)

    // Not `NoSymbol` (0), which Xlib finds on any key with an empty slot.
    internal const val NO_SUCH_KEYSYM = 0x1FFFFFFEL

    /** Needs `--add-opens java.desktop/sun.awt.X11` (set in the build). */
    fun stopAskingTheServer() {
        try {
            if (Toolkit.getDefaultToolkit().javaClass.name != "sun.awt.X11.XToolkit") return
            hideLockKeys()
        } catch (e: Exception) {
            Log.w("X11LockKeys", "Could not stop the lock key queries; mouse moves cost more", e)
        }
    }

    internal fun hideLockKeys() {
        @Suppress("UNCHECKED_CAST")
        val keysyms =
            Class
                .forName("sun.awt.X11.XKeysym")
                .getDeclaredField("javaKeycode2KeysymHash")
                .apply { isAccessible = true }
                .get(null) as MutableMap<Int, Long>
        LOCK_KEYS.forEach { keysyms[it] = NO_SUCH_KEYSYM }
    }
}
