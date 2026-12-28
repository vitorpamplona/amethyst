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
package com.vitorpamplona.amethyst.commons.nip34Git.repository

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GitPublicUrlsTest {
    @Test
    fun aLoginNeverStaysInAnHttpUrl() {
        assertEquals("https://github.com/u/r.git", GitPublicUrls.withoutCredentials("https://user:ghp_SECRET@github.com/u/r.git"))
        // A token is often the user name itself, and a password may hold an @ of its own.
        assertEquals("https://github.com/u/r.git", GitPublicUrls.withoutCredentials("https://ghp_SECRET@github.com/u/r.git"))
        assertEquals("HTTPS://host:8443", GitPublicUrls.withoutCredentials("HTTPS://user:p@ss@host:8443"))
        assertTrue(GitPublicUrls.hasCredentials("http://token@host/r"))
    }

    @Test
    fun theUserStaysWhereItIsPartOfTheAddress() {
        assertEquals("ssh://git@host:22/r.git", GitPublicUrls.withoutCredentials("ssh://git:secret@host:22/r.git"))
        for (url in listOf("ssh://git@host/r.git", "git@github.com:u/r.git", "https://host/@scope/pkg", "https://host/r?at=a@b", "nostr://npub1x/r", "")) {
            assertFalse(GitPublicUrls.hasCredentials(url), url)
        }
    }
}
