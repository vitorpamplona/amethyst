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

/**
 * Whether a file another app shared with us (ACTION_SEND / SEND_MULTIPLE `EXTRA_STREAM`) may be
 * read. Only `content://` URIs of another app's provider are: a `file://` path is read with our own
 * file permissions, and a `content://` URI of one of our own providers (the FileProvider among
 * them) is too, so either would let the sharing app make us attach and upload our private files
 * (keys, databases, caches). The multi-user form `content://10@authority/…` names the same
 * provider and is judged by its authority.
 */
object SharedUriPolicy {
    fun isAcceptable(
        uri: String,
        ownPackage: String,
    ): Boolean {
        val trimmed = uri.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return false
        if (!trimmed.substring(0, schemeEnd).equals("content", ignoreCase = true)) return false
        val authority =
            trimmed
                .substring(schemeEnd + 3)
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('@')
                .substringBefore(':')
                .lowercase()
        if (authority.isEmpty()) return false
        val own = ownPackage.lowercase()
        return authority != own && !authority.startsWith("$own.")
    }

    fun filter(
        uris: List<String>,
        ownPackage: String,
    ): List<String> = uris.filter { isAcceptable(it, ownPackage) }
}
