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

/** URLs as an announcement may carry them: everyone reads it, so a login kept in one is a login given away. */
object GitPublicUrls {
    private const val SCHEME_END = "://"

    /**
     * [url] without what signs its user in: all of `user:token@` in an http(s) URL (a token is often
     * the user name itself), only the password anywhere else, where the user (`ssh://git@…`) is
     * part of the address. The `git@host:path` form carries no password and is left as it is.
     */
    fun withoutCredentials(url: String): String {
        val schemeEnd = url.indexOf(SCHEME_END)
        if (schemeEnd < 0) return url
        val start = schemeEnd + SCHEME_END.length
        val end = url.indexOfAny(charArrayOf('/', '?', '#'), start).let { if (it < 0) url.length else it }
        val at = url.lastIndexOf('@', end - 1)
        if (at < start) return url
        val scheme = url.substring(0, schemeEnd).trim().lowercase()
        val user = if (scheme == "http" || scheme == "https") "" else url.substring(start, at).substringBefore(':') + "@"
        return url.substring(0, start) + user + url.substring(at + 1)
    }

    fun hasCredentials(url: String): Boolean = withoutCredentials(url) != url
}
