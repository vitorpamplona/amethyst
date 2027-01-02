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
package com.vitorpamplona.amethyst.commons.media

import com.vitorpamplona.amethyst.commons.util.parseJsonObjectOrNull
import com.vitorpamplona.amethyst.commons.util.stringOrNull
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.nip94FileMetadata.FileMetadataEvent

/**
 * Keys a client may use for a human-facing caption when it stuffs a JSON object into a
 * kind-1063 `content` (e.g. gifdex's `{"title": …, "queryKey": …, "pageUrl": …}`), best first.
 */
private val JSON_CAPTION_KEYS = listOf("title", "description", "caption", "summary", "alt", "name")

/**
 * The text a kind-1063 `content` should show to a person, or null when it has none.
 *
 * NIP-94 says `content` is a plain-text description, but some clients publish a JSON object
 * there. Showing that raw is noise, so a JSON object yields its first caption-like field
 * ([JSON_CAPTION_KEYS]) and otherwise nothing: raw JSON is never returned.
 */
fun readableFileDescription(content: String): String? {
    val trimmed = content.trim()
    if (trimmed.isEmpty()) return null
    if (!trimmed.startsWith('{') || !trimmed.endsWith('}')) return trimmed

    val json = parseJsonObjectOrNull(trimmed) ?: return trimmed
    return JSON_CAPTION_KEYS.firstNotNullOfOrNull { key -> json.stringOrNull(key)?.trim()?.ifEmpty { null } }
}

/** The human-facing name of the file: the readable `content` when present, else the `alt` tag. */
fun FileMetadataEvent.fileDescription(): String? = readableFileDescription(content) ?: alt()?.trim()?.ifEmpty { null }
