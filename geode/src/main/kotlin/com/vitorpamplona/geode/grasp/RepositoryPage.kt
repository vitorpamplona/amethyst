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
package com.vitorpamplona.geode.grasp

import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent

/** What a browser sees at a repository's clone URL: its name, how to clone it, and where to browse it. */
internal object RepositoryPage {
    fun html(repository: GitRepositoryEvent): String {
        val address = NAddress.createOrNull(repository.kind, repository.pubKey, repository.dTag(), repository.relaysNorm().firstOrNull())
        // An identifier too long for an naddr has no link to offer.
        val browse = address?.let { """<p>Browse it in a Nostr git client: <a href="https://gitworkshop.dev/$it">gitworkshop.dev</a>, <a href="nostr:$it">nostr:</a></p>""" }.orEmpty()
        val name = escape(repository.name()?.ifBlank { null } ?: repository.dTag())
        val description =
            repository
                .description()
                ?.ifBlank { null }
                ?.let { "<p>${escape(it)}</p>" }
                .orEmpty()
        val clones = repository.clones().joinToString("") { "<li><code>git clone ${escape(it)}</code></li>" }
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>$name</title></head>
            <body>
            <h1>$name</h1>
            $description
            <ul>$clones</ul>
            $browse
            </body>
            </html>
            """.trimIndent()
    }

    /** The announcement is whatever its author wrote: none of it may become markup. */
    private fun escape(text: String): String =
        buildString {
            for (char in text) {
                when (char) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(char)
                }
            }
        }
}
