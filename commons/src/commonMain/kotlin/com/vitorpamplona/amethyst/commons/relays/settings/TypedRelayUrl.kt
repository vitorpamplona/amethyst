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
package com.vitorpamplona.amethyst.commons.relays.settings

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer

private const val MAX_HOST = 253
private const val MAX_LABEL = 63

/**
 * The relay a person typed or pasted, or null when [text] is no relay address. Stricter than
 * [RelayUrlNormalizer], which also reads what others wrote and only has to keep one relay under one
 * name: a host no resolver takes (`<script>`, a 300-letter label) would be published in the user's
 * lists. The scheme may come in any case, as keyboards and other apps write it.
 */
fun typedRelayUrlOrNull(text: String): NormalizedRelayUrl? {
    val typed = text.trim()
    val schemeEnd = typed.indexOf("://")
    val url = if (schemeEnd > 0) typed.substring(0, schemeEnd).lowercase() + typed.substring(schemeEnd) else typed
    if (hasEmptyLabel(url)) return null
    return RelayUrlNormalizer.normalizeOrNull(url)?.takeIf { hasResolvableHost(it.url) }
}

/**
 * Whether the host as typed misses a label, as in `relay..example.com`. Asked before the normalizer
 * runs: Quartz 2.42.0 repairs that one to `example.com`, which is another server.
 */
private fun hasEmptyLabel(url: String): Boolean {
    val host =
        url
            .substringAfter("://")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringBefore(':')
            .trimEnd('.')
    return host.startsWith('.') || ".." in host
}

private fun hasResolvableHost(url: String): Boolean {
    val authority =
        url
            .substringAfter("://")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
    // An IPv6 address: the normalizer parsed it already.
    if (authority.startsWith('[')) return true
    val host = authority.substringBefore(':').removeSuffix(".")
    return host.length in 1..MAX_HOST &&
        host.split('.').all { label -> label.length in 1..MAX_LABEL && label.all { it.isLetterOrDigit() || it == '-' || it == '_' } }
}
