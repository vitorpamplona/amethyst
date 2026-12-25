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
package com.vitorpamplona.claudecode.protocol

import com.vitorpamplona.agents.ContentBlock
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class ClaudeContentTest {
    @Test
    fun aSavedImageKeepsItsBytes() {
        val block = ClaudeContent.parse(Json.parseToJsonElement("""{"type":"image","source":{"type":"base64","data":"iVBORw0K","media_type":"image/png"}}"""))
        val image = assertIs<ContentBlock.Image>(block)
        assertEquals("image/png", image.mediaType)
        assertEquals("iVBORw0K", image.base64)
    }

    @Test
    fun anImageByUrlHasNoBytes() {
        val block = ClaudeContent.parse(Json.parseToJsonElement("""{"type":"image","source":{"type":"url","url":"https://example.com/a.png"}}"""))
        assertNull(assertIs<ContentBlock.Image>(block).base64)
    }
}
