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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.quartz.nip01Core.core.Event

/**
 * Keeps one MCP result to what an agent can read. It all lands in the agent's context, and a stranger
 * wrote it: one event can be megabytes long. Whatever is cut or left out is said in the result.
 */
internal object McpResultSize {
    const val RESULT_CHARS = 80_000
    const val EVENT_CHARS = 40_000
    private const val FIELD_CHARS = 2_000

    fun event(event: Event): Map<String, Any?> {
        val whole = fieldsOf(event, event.tags.map { it.toList() }, event.content)
        if (sizeOf(whole) <= EVENT_CHARS) return whole

        var tags = event.tags.map { it.toList() }
        var content = event.content
        while (true) {
            if (sizeOf(content) >= sizeOf(tags)) content = shortTo(content, content.length / 2) else tags = tags.take(tags.size / 2)
            val note = "too long: the first ${content.length} of ${event.content.length} characters and ${tags.size} of ${event.tags.size} tags"
            val cut = fieldsOf(event, tags, content) + ("cut" to note)
            if (sizeOf(cut) <= EVENT_CHARS || (content.isEmpty() && tags.isEmpty())) return cut
        }
    }

    /** [items] under [name], as many as fit. */
    fun list(
        name: String,
        items: List<Map<String, Any?>>,
    ): Map<String, Any?> {
        var used = 0
        val kept =
            items.takeWhile { item ->
                used += sizeOf(item)
                used <= RESULT_CHARS
            }
        val rest = items.size - kept.size
        return mapOf(name to kept) + if (rest == 0) emptyMap() else mapOf("left_out" to "$rest of ${items.size}: the result was too long. Ask for less")
    }

    fun shorten(
        text: String?,
        most: Int = FIELD_CHARS,
    ): String? = if (text == null || text.length <= most) text else shortTo(text, most) + "…"

    private fun fieldsOf(
        event: Event,
        tags: List<List<String>>,
        content: String,
    ): Map<String, Any?> =
        mapOf(
            "id" to event.id,
            "pubkey" to event.pubKey,
            "kind" to event.kind,
            "created_at" to event.createdAt,
            "tags" to tags,
            "content" to content,
        )

    private fun sizeOf(value: Any?): Int = CliJson.encode(value).length

    /** The first [length] characters of [text], without half an emoji at the end. */
    private fun shortTo(
        text: String,
        length: Int,
    ): String = text.take(length).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
}
