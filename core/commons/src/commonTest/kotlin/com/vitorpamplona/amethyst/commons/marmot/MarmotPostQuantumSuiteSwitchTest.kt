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
package com.vitorpamplona.amethyst.commons.marmot

import com.vitorpamplona.amethyst.commons.model.marmot.MarmotCiphersuites
import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.util.platformTempDirectory
import okio.Path
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The account's post-quantum setting: on by default, kept across a restart, and its suites. */
class MarmotPostQuantumSuiteSwitchTest {
    private val root: Path = platformTempDirectory / "MarmotPostQuantumSuiteSwitchTest-${Random.nextLong().toULong()}"

    @AfterTest
    fun cleanUp() {
        platformFileSystem.deleteRecursivelyQuietly(root)
    }

    @Test
    fun onByDefaultOffSurvivesARestartAndOnAgain() {
        platformFileSystem.createDirectories(root)
        assertTrue(MarmotPostQuantumSuiteSwitch(root).isEnabled())
        MarmotPostQuantumSuiteSwitch(root).setEnabled(false)
        assertFalse(MarmotPostQuantumSuiteSwitch(root).isEnabled())
        // Turning it off twice is not an error.
        MarmotPostQuantumSuiteSwitch(root).setEnabled(false)
        assertFalse(MarmotPostQuantumSuiteSwitch(root).isEnabled())
        MarmotPostQuantumSuiteSwitch(root).setEnabled(true)
        assertTrue(MarmotPostQuantumSuiteSwitch(root).isEnabled())
        assertFalse(platformFileSystem.exists(root / MarmotPostQuantumSuiteSwitch.FILE_NAME))
    }

    @Test
    fun theSettingPicksTheSuites() {
        assertEquals(MarmotCiphersuites.DEFAULT, MarmotCiphersuites.of(postQuantum = true))
        assertEquals(MarmotCiphersuites.CLASSICAL_ONLY, MarmotCiphersuites.of(postQuantum = false))
        assertTrue(MarmotCiphersuites.isPostQuantum(MarmotCiphersuites.DEFAULT))
        assertFalse(MarmotCiphersuites.isPostQuantum(MarmotCiphersuites.CLASSICAL_ONLY))
    }
}
