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
package com.vitorpamplona.amethyst.commons.content

/**
 * Where a labelled link really goes, when its label would mislead.
 *
 * A document draws `[label](destination)` as its label alone, and the label is the author's: a
 * `[https://paypal.com](https://evil.example)` reads as PayPal, and a `[Sign in](nostrconnect://…)`
 * pairs a signer under a false name. A renderer adds what [revealOf] returns after such a label,
 * so the reader sees where the link goes before tapping it. Ordinary links (`[read more](https://…)`,
 * a label naming the destination's own site, `nostr:` mentions) get nothing.
 */
object MaskedLinks {
    /**
     * What to show after a link drawn as [label] that opens [destination], or null when the label
     * does not mislead: the destination's host when the label names another site, the
     * destination's scheme when it is not a web, mail or `nostr:` link the label already shows.
     */
    fun revealOf(
        label: String,
        destination: String,
    ): String? {
        val target = destination.trim()
        val text = label.trim()
        if (text.equals(target, ignoreCase = true)) return null
        val scheme = schemeOf(target) ?: return null
        return when (scheme) {
            "http", "https" -> {
                val named = hostNamedBy(text) ?: return null
                val actual = hostOf(target) ?: return target
                if (sameSite(named, actual)) null else actual
            }
            "nostr", "mailto" -> null
            else -> if (text.startsWith("$scheme:", ignoreCase = true)) null else "$scheme:"
        }
    }

    /** The lower-cased scheme of [uri], or null for a relative link or a document anchor. */
    private fun schemeOf(uri: String): String? {
        val colon = uri.indexOf(':')
        if (colon <= 0) return null
        if (!uri[0].isAsciiLetter()) return null
        for (i in 1 until colon) {
            val c = uri[i]
            if (!c.isAsciiLetter() && c !in '0'..'9' && c != '+' && c != '-' && c != '.') return null
        }
        return uri.substring(0, colon).lowercase()
    }

    /** The host [label] names, when it reads as a web address (`https://x.com/a`, `x.com`, `www.x.com/a`). */
    private fun hostNamedBy(label: String): String? {
        if (label.any { it.isWhitespace() }) return null
        val schemeEnd = label.indexOf("://")
        val rest = if (schemeEnd >= 0) label.substring(schemeEnd + 3) else label
        val host = hostPart(rest) ?: return null
        if (schemeEnd >= 0) return host
        // Without a scheme, only a name with a dot and a top-level domain of letters reads as an address.
        val tld = host.substringAfterLast('.', "")
        return if (host.contains('.') && tld.length >= 2 && tld.all { it.isLetter() }) host else null
    }

    /** The host of an http(s) [uri], or null when it has none. */
    private fun hostOf(uri: String): String? {
        val start = uri.indexOf("://")
        if (start < 0) return null
        return hostPart(uri.substring(start + 3))
    }

    /** The host at the start of [authorityAndPath]: no user, no port, lower-cased, without a final dot. */
    private fun hostPart(authorityAndPath: String): String? {
        val authority = authorityAndPath.substringBefore('/').substringBefore('?').substringBefore('#')
        val host =
            authority
                .substringAfterLast('@')
                .substringBefore(':')
                .trimEnd('.')
                .lowercase()
        if (host.isEmpty() || host.any { !it.isLetterOrDigit() && it != '.' && it != '-' }) return null
        return host
    }

    /** The same site: the same host, either one with or without `www.`, or [actual] under [named]. */
    private fun sameSite(
        named: String,
        actual: String,
    ): Boolean {
        val a = named.removePrefix("www.")
        val b = actual.removePrefix("www.")
        return a == b || b.endsWith(".$a")
    }

    private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'
}
