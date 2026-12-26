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
package com.vitorpamplona.amethyst.commons.softwareapps

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.nip01Core.tags.references.ReferenceTag
import com.vitorpamplona.quartz.nip51Lists.tags.DescriptionTag

/**
 * What an app page shows of a NIP-82 app (kind 32267) whose publisher does not follow the spec to
 * the letter. NIP-82 puts the markdown description in `content` and the website in `url`, but
 * Iris Games' "haps" package heads put a JSON manifest (`haps.package-head.v1`) in `content`, the
 * markdown in a `description` tag and their links in `r` tags. Rendered as is, the card showed the
 * JSON and no link to the game.
 */
object SoftwareAppTexts {
    /**
     * The markdown body: `content` unless it is a JSON document, else the `description` tag.
     * Empty when there is neither.
     */
    fun description(app: SoftwareApplicationEvent): String {
        val content = app.content.trim()
        if (content.isNotEmpty() && !looksLikeJson(content)) return content
        return app.tags
            .firstNotNullOfOrNull(DescriptionTag::parse)
            ?.trim()
            .orEmpty()
    }

    /** The app's website: its `url` tag, else its first web `r` tag that is not its repository. */
    fun website(app: SoftwareApplicationEvent): String? = app.url() ?: webReferences(app).firstOrNull()

    /** The web links in `r` tags other than [website] and the repository, in tag order, without repeats. */
    fun otherLinks(app: SoftwareApplicationEvent): List<String> {
        val links = webReferences(app)
        val url = app.url() ?: return links.drop(1)
        return links.filter { it != url }
    }

    // One pass over the tags: web `r` links, deduplicated, minus the repository (shown on its own row).
    private fun webReferences(app: SoftwareApplicationEvent): List<String> {
        val repository = app.repository()
        return app.tags
            .mapNotNull(ReferenceTag::parse)
            .filter { (it.startsWith("https://") || it.startsWith("http://")) && it != repository }
            .distinct()
    }

    // A JSON object, not markdown that happens to open with a brace: both ends and a `"key":` pair.
    internal fun looksLikeJson(text: String): Boolean = text.startsWith('{') && text.endsWith('}') && text.contains("\":")
}
