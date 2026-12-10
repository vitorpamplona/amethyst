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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.ContentBlock
import com.vitorpamplona.agents.ImageInput
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A prompt with the user's pictures: sent with them, saved without them. */
class OnlineAgentBackendPicturesTest {
    private val picture = ImageInput("cat.jpg", "image/jpeg", "AAAA")

    @Test
    fun sendsTheTextAndEachPictureAsADataUrl() {
        val wire = wireMessage(promptMessage("What is this?", listOf(picture, picture)))
        val parts = wire["content"] as JsonArray
        assertEquals(3, parts.size)
        assertEquals("What is this?", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals(
            "data:image/jpeg;base64,AAAA",
            parts[1]
                .jsonObject["image_url"]!!
                .jsonObject["url"]!!
                .jsonPrimitive.content,
        )
        // The app's own marks never reach the endpoint.
        assertEquals(setOf("role", "content"), wire.keys)
    }

    @Test
    fun savesTheTextAndANoteInsteadOfThePictures() {
        val saved = withoutPictures(promptMessage("What is this?", listOf(picture)))
        assertEquals("What is this?\n\n[The user attached a picture here; it isn't kept.]", (saved["content"] as JsonPrimitive).content)
        assertFalse(saved.toString().contains("AAAA"))
    }

    @Test
    fun picturesWithoutTextSaveOnlyTheNote() {
        val message = promptMessage("", listOf(picture, picture))
        assertEquals(2, (message["content"] as JsonArray).size)
        assertEquals("[The user attached 2 pictures here; they aren't kept.]", (withoutPictures(message)["content"] as JsonPrimitive).content)
    }

    private fun message(vararg pairs: Pair<String, Any>) =
        JsonObject(
            pairs.associate { (k, v) ->
                k to
                    when (v) {
                        is String -> JsonPrimitive(v)
                        is JsonArray -> v
                        else -> error("unexpected $v")
                    }
            },
        )

    @Test
    fun aPicturePromptAnswersTheCallsTheUserStopped() {
        // The model asked for c1, the user stopped it, then sent a prompt with a picture.
        val call = JsonObject(mapOf("id" to JsonPrimitive("c1"), "type" to JsonPrimitive("function")))
        val history =
            listOf(
                message("role" to "user", "content" to "find my last note"),
                message("role" to "assistant", "content" to "", "tool_calls" to JsonArray(listOf(call))),
                promptMessage("what about this?", listOf(picture)),
            )
        val roles = answered(history).map { (it["role"] as JsonPrimitive).content }
        // The stopped call's answer comes right after the call, before the new prompt.
        assertEquals(listOf("user", "assistant", "tool", "user"), roles)
    }

    @Test
    fun aRestoredPromptShowsWhatTheUserWrote() {
        val saved = withoutPictures(promptMessage("What is this?", listOf(picture)))
        val restored = OnlineSession("s", null, "/", 0, null, listOf(saved)).transcript().single()
        assertEquals("What is this?", (restored.content.single() as ContentBlock.Text).text)
        // The model still reads the line about the picture, and none of the app's marks.
        val wire = wireMessage(saved)
        assertEquals(setOf("role", "content"), wire.keys)
        assertTrue((wire["content"] as JsonPrimitive).content.endsWith("[The user attached a picture here; it isn't kept.]"))
    }

    @Test
    fun aPlainMessageIsSavedAsItIs() {
        val plain = JsonObject(mapOf("role" to JsonPrimitive("user"), "content" to JsonPrimitive("hi")))
        assertTrue(withoutPictures(plain) === plain)
    }
}
