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
package com.vitorpamplona.amethyst.commons.tor

import kotlin.test.Test
import kotlin.test.assertEquals

class TorProgressNoticeTest {
    @Test
    fun `opted out hides the notification whatever Tor is doing`() {
        assertEquals(TorProgressNotice.Hidden, TorProgressNotice.from(false, TorServiceStatus.Connecting, -1))
        assertEquals(TorProgressNotice.Hidden, TorProgressNotice.from(false, TorServiceStatus.Bootstrapping(9050), 500))
        assertEquals(TorProgressNotice.Hidden, TorProgressNotice.from(false, TorServiceStatus.Active(9050), 1000))
    }

    @Test
    fun `tor off hides the notification`() {
        assertEquals(TorProgressNotice.Hidden, TorProgressNotice.from(true, TorServiceStatus.Off, -1))
    }

    @Test
    fun `connecting shows the starting phase`() {
        assertEquals(TorProgressNotice.Starting, TorProgressNotice.from(true, TorServiceStatus.Connecting, -1))
    }

    @Test
    fun `bootstrapping turns permille into a percentage`() {
        assertEquals(TorProgressNotice.Downloading(0), TorProgressNotice.from(true, TorServiceStatus.Bootstrapping(9050), 0))
        assertEquals(TorProgressNotice.Downloading(42), TorProgressNotice.from(true, TorServiceStatus.Bootstrapping(9050), 427))
        assertEquals(TorProgressNotice.Downloading(100), TorProgressNotice.from(true, TorServiceStatus.Bootstrapping(9050), 1000))
    }

    @Test
    fun `bootstrapping with no reported progress is indeterminate`() {
        assertEquals(TorProgressNotice.Downloading(null), TorProgressNotice.from(true, TorServiceStatus.Bootstrapping(9050), -1))
    }

    @Test
    fun `out-of-range progress is clamped`() {
        assertEquals(TorProgressNotice.Downloading(100), TorProgressNotice.from(true, TorServiceStatus.Bootstrapping(9050), 1500))
    }

    @Test
    fun `an error from a backend without progress hides the notification`() {
        assertEquals(TorProgressNotice.Hidden, TorProgressNotice.from(true, TorServiceStatus.Error("no route"), -1))
    }

    @Test
    fun `active shows ready`() {
        assertEquals(TorProgressNotice.Ready, TorProgressNotice.from(true, TorServiceStatus.Active(9050), 1000))
    }

    @Test
    fun `gate hides ongoing notice when backgrounded and resumes when visible again`() {
        val gate = TorProgressNoticeGate()

        assertEquals(
            TorProgressNotice.Downloading(15),
            gate.next(enabled = true, status = TorServiceStatus.Bootstrapping(17392), permille = 150, visible = true),
        )
        assertEquals(
            TorProgressNotice.Hidden,
            gate.next(enabled = true, status = TorServiceStatus.Bootstrapping(17392), permille = 150, visible = false),
        )
        assertEquals(
            TorProgressNotice.Downloading(15),
            gate.next(enabled = true, status = TorServiceStatus.Bootstrapping(17392), permille = 150, visible = true),
        )
    }

    @Test
    fun `gate keeps Ready across concurrent Active emissions while visible`() {
        val gate = TorProgressNoticeGate()

        // TorService writes bootstrapProgress and status to two StateFlows; combine can observe
        // Active with 950 permille followed microseconds later by Active with 1000 permille.
        assertEquals(
            TorProgressNotice.Ready,
            gate.next(enabled = true, status = TorServiceStatus.Active(17392), permille = 950, visible = true),
        )
        assertEquals(
            TorProgressNotice.Ready,
            gate.next(enabled = true, status = TorServiceStatus.Active(17392), permille = 1000, visible = true),
        )
    }

    @Test
    fun `gate does not re-emit Ready after backgrounding while already Active`() {
        val gate = TorProgressNoticeGate()

        assertEquals(
            TorProgressNotice.Ready,
            gate.next(enabled = true, status = TorServiceStatus.Active(17392), permille = 1000, visible = true),
        )
        assertEquals(
            TorProgressNotice.Hidden,
            gate.next(enabled = true, status = TorServiceStatus.Active(17392), permille = 1000, visible = false),
        )
        assertEquals(
            TorProgressNotice.Hidden,
            gate.next(enabled = true, status = TorServiceStatus.Active(17392), permille = 1000, visible = true),
        )
    }

    @Test
    fun `gate delivers Ready once when Tor finishes while hidden or after reconnecting`() {
        val gate = TorProgressNoticeGate()

        // Started in foreground, backgrounded mid-download, finished before freeze, then reopened.
        assertEquals(
            TorProgressNotice.Downloading(40),
            gate.next(enabled = true, status = TorServiceStatus.Bootstrapping(17392), permille = 400, visible = true),
        )
        assertEquals(
            TorProgressNotice.Hidden,
            gate.next(enabled = true, status = TorServiceStatus.Bootstrapping(17392), permille = 400, visible = false),
        )
        assertEquals(
            TorProgressNotice.Hidden,
            gate.next(enabled = true, status = TorServiceStatus.Active(17392), permille = 1000, visible = false),
        )
        assertEquals(
            TorProgressNotice.Ready,
            gate.next(enabled = true, status = TorServiceStatus.Active(17392), permille = 1000, visible = true),
        )
        // Re-entering again while still Active stays hidden.
        assertEquals(
            TorProgressNotice.Hidden,
            gate.next(enabled = true, status = TorServiceStatus.Active(17392), permille = 1000, visible = false),
        )
        assertEquals(
            TorProgressNotice.Hidden,
            gate.next(enabled = true, status = TorServiceStatus.Active(17392), permille = 1000, visible = true),
        )
        // A fresh reconnect re-arms Ready.
        assertEquals(
            TorProgressNotice.Starting,
            gate.next(enabled = true, status = TorServiceStatus.Connecting, permille = -1, visible = true),
        )
        assertEquals(
            TorProgressNotice.Ready,
            gate.next(enabled = true, status = TorServiceStatus.Active(17392), permille = 1000, visible = true),
        )
    }
}
