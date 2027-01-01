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
package com.vitorpamplona.amethyst.commons.nip99Classifieds

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

/**
 * The listing's pictures that are drawn. Anybody can write a listing, so one at an address of the
 * reader's own device or network counts as missing: drawing it would send a request there.
 */
fun ClassifiedsEvent.shownImageMetas() = imageMetas().filter { isPublicPicture(it.url) }

/** The addresses of [shownImageMetas], for a tile that draws only the first. */
fun ClassifiedsEvent.shownImages(): List<String> = images().filter(::isPublicPicture)

/** Whether [shownImages] has any, without looking at them all. */
fun ClassifiedsEvent.hasShownImage(): Boolean = images().any { it.isNotBlank() && isPublicPicture(it) }

/**
 * Whether [url] is a picture on the public internet, or one that no address is asked for (inline
 * data, a `blossom:` blob). False for loopback, private, link-local and shared IP ranges, in any
 * spelling, and for names that only mean something on a LAN. It judges the address alone: a public
 * name can still resolve to a private one, or redirect there.
 */
fun isPublicPicture(url: String): Boolean {
    val trimmed = url.trim()
    val scheme = trimmed.substringBefore(':', "")
    if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) return true
    // An HTTP client takes any number of slashes, either way round, before the host.
    val host = trimmed.substring(scheme.length + 1).trimStart('/', '\\').takeWhile { it != '/' && it != '?' && it != '#' }
    // A login, a backslash or an escape can hide which host is asked.
    if (host.any { it in "@\\%" || it.isWhitespace() }) return false
    return RelayUrlNormalizer.isDialableFromOthers("http://$host/")
}
