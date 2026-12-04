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
package com.vitorpamplona.amethyst.commons.service.uploads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Security review 2026-12-04: share intents must not make Amethyst attach its own files. */
class SharedUriPolicyTest {
    private val own = "com.vitorpamplona.amethyst"

    @Test
    fun anotherAppsContentUriIsAccepted() {
        assertTrue(SharedUriPolicy.isAcceptable("content://com.android.providers.media.documents/document/image%3A12", own))
        assertTrue(SharedUriPolicy.isAcceptable("content://media/external/images/media/42", own))
        // An app whose name merely starts like ours is someone else.
        assertTrue(SharedUriPolicy.isAcceptable("content://com.vitorpamplona.amethystfan.provider/x", own))
    }

    @Test
    fun fileUrisAreRejected() {
        assertFalse(SharedUriPolicy.isAcceptable("file:///data/data/com.vitorpamplona.amethyst/shared_prefs/keys.xml", own))
        assertFalse(SharedUriPolicy.isAcceptable("FILE:///sdcard/x.jpg", own))
        assertFalse(SharedUriPolicy.isAcceptable("/data/data/com.vitorpamplona.amethyst/databases/x", own))
    }

    @Test
    fun ourOwnProvidersAreRejected() {
        assertFalse(SharedUriPolicy.isAcceptable("content://com.vitorpamplona.amethyst.provider/cache/secret.db", own))
        assertFalse(SharedUriPolicy.isAcceptable("content://COM.VITORPAMPLONA.AMETHYST.PROVIDER/files/x", own))
        assertFalse(SharedUriPolicy.isAcceptable("content://10@com.vitorpamplona.amethyst.provider/files/x", own))
        assertFalse(SharedUriPolicy.isAcceptable("content://com.vitorpamplona.amethyst/x", own))
        assertFalse(SharedUriPolicy.isAcceptable("content://com.vitorpamplona.amethyst.debug.provider/x", "com.vitorpamplona.amethyst.debug"))
    }

    @Test
    fun filterKeepsOnlyTheAcceptableOnes() {
        val shared = listOf("content://media/external/images/media/1", "file:///etc/hosts", "content://com.vitorpamplona.amethyst.provider/a")
        assertEquals(listOf("content://media/external/images/media/1"), SharedUriPolicy.filter(shared, own))
    }
}
