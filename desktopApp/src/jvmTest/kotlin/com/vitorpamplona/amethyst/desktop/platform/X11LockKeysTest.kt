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

import org.junit.Assume.assumeTrue
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The JDK internals [X11LockKeys] rests on: fails if a new runtime renames or replaces them. */
class X11LockKeysTest {
    /** The lookup `XToolkit.getLockingKeyState` starts from; a key symbol no key has ends it there. */
    private fun keysymOf(keyCode: Int): Long =
        Class
            .forName("sun.awt.X11.XKeysym")
            .getDeclaredMethod("javaKeycode2Keysym", Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(null, keyCode) as Long

    @Test
    fun theLockKeysHaveNoKeyToAskTheServerAbout() {
        assumeTrue(PlatformInfo.host.isLinux)
        val kana = keysymOf(KeyEvent.VK_KANA_LOCK)
        assertNotEquals(0L, kana)

        X11LockKeys.hideLockKeys()

        listOf(KeyEvent.VK_CAPS_LOCK, KeyEvent.VK_NUM_LOCK, KeyEvent.VK_SCROLL_LOCK).forEach {
            assertEquals(X11LockKeys.NO_SUCH_KEYSYM, keysymOf(it))
        }
        assertEquals(kana, keysymOf(KeyEvent.VK_KANA_LOCK), "other keys keep theirs")
    }
}
