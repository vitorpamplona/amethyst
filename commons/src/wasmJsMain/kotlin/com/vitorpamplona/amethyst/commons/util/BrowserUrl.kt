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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.util

/** The browser's parsed `URL`: every part in canonical form (lowercase host, escaped path). */
internal external interface BrowserUrl : JsAny {
    val href: String

    /** The scheme with its colon: `https:`. */
    val protocol: String
    val hostname: String
    val username: String
    val password: String
}

/** [url] parsed by the browser, against [base] when there is one, or null when it isn't a URL. */
@Suppress("UNUSED_PARAMETER")
internal fun parseBrowserUrl(
    url: String,
    base: String?,
): BrowserUrl? = js("{ try { return base === null ? new URL(url) : new URL(url, base); } catch (e) { return null; } }")

/**
 * [url] when it is an absolute URL as written. The browser's parser repairs what `java.net.URI`
 * refuses (spaces, backslashes, `https:host`, which it reads as `https://host`), so those are refused
 * here first, and so is a scheme `java.net.URL` doesn't know.
 */
internal fun parseAbsoluteUrl(url: String): BrowserUrl? {
    if (url.any { it <= ' ' || it == '\u007F' || it in REFUSED_CHARACTERS }) return null
    val parsed = parseBrowserUrl(url, null) ?: return null
    return when (parsed.protocol) {
        in HOST_SCHEMES -> parsed.takeIf { it.hostname.isNotEmpty() && url.startsWith(it.protocol + "//", ignoreCase = true) }
        "file:" -> parsed
        else -> null
    }
}

private val HOST_SCHEMES = setOf("http:", "https:", "ftp:")

private const val REFUSED_CHARACTERS = "\"<>\\^`{|}"
