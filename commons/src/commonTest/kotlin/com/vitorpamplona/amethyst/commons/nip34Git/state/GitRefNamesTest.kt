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
package com.vitorpamplona.amethyst.commons.nip34Git.state

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GitRefNamesTest {
    @Test
    fun dropsTheRefPrefix() {
        assertEquals("main", GitRefNames.shortOrNull("refs/heads/main"))
        assertEquals("v1.0", GitRefNames.shortOrNull("refs/tags/v1.0"))
        assertEquals("feat/a-b", GitRefNames.shortOrNull("feat/a-b"))
    }

    @Test
    fun refusesWhatGitOrAShellCouldMisread() {
        for (name in listOf("", "-f", "a b", "a..b", "a//b", "a/", "a.", "a.lock", "a/.b", "a;b", "a:b", "refs/heads/")) {
            assertNull(GitRefNames.shortOrNull(name), name)
        }
    }
}
