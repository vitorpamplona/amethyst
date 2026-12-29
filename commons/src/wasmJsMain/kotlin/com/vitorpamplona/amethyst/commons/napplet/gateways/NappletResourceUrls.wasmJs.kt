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
package com.vitorpamplona.amethyst.commons.napplet.gateways

import com.vitorpamplona.amethyst.commons.util.parseBrowserUrl

internal actual fun safeHttpsResourceUrl(url: String): String? =
    parseBrowserUrl(url, null)
        ?.takeIf { it.protocol == "https:" && it.hostname.isNotEmpty() && it.username.isEmpty() && it.password.isEmpty() }
        ?.href

/**
 * Only resolves the text. A browser never shows a script where a response redirects: with redirects
 * off, `fetch` answers with status 0 and no `Location`, which the fetcher reports as a network error,
 * so a redirected resource is refused rather than followed unchecked.
 */
internal actual fun resolveResourceRedirect(
    base: String,
    location: String,
): String? {
    if (parseBrowserUrl(base, null) == null) return null
    return parseBrowserUrl(location, base)?.takeIf { it.protocol == "http:" || it.protocol == "https:" }?.href
}
