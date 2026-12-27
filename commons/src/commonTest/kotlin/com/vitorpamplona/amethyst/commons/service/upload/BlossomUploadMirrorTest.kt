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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import kotlin.test.Test
import kotlin.test.assertEquals

class BlossomUploadMirrorTest {
    @Test
    fun mirrorsToTheOtherConfiguredServersOnly() {
        val configured = listOf("https://blossom.primal.net", "https://cdn.satellite.earth/", "https://nostr.download", "https://cdn.satellite.earth/")

        assertEquals(
            listOf("https://cdn.satellite.earth/", "https://nostr.download"),
            BlossomUploadMirror.targets("https://blossom.primal.net/", configured),
        )
    }

    @Test
    fun theSameDomainIsTheSameServerWhateverThePath() {
        assertEquals(
            listOf("https://other.example"),
            BlossomUploadMirror.targets("https://files.example/", listOf("https://FILES.example/upload", "https://other.example")),
        )
    }

    @Test
    fun anotherPortIsAnotherServer() {
        assertEquals(
            listOf("http://localhost:3001"),
            BlossomUploadMirror.targets("http://localhost:3000/abc", listOf("http://localhost:3000", "http://localhost:3001")),
        )
        assertEquals(emptyList(), BlossomUploadMirror.targets("https://files.example", listOf("https://files.example:443/")))
    }
}
