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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

/** A listing named in a message being written: [link] as it stands in the text. */
@Immutable
data class ListingLink(
    val link: String,
    val address: Address,
)

private val NADDR = Regex("""(?:nostr:)?(naddr1[02-9ac-hj-np-z]+)""")

/** The first listing [text] links to, or null. */
fun listingLinkIn(text: String): ListingLink? =
    NADDR.findAll(text).firstNotNullOfOrNull { match ->
        NAddress.parse(match.groupValues[1])?.takeIf { it.kind == ClassifiedsEvent.KIND }?.let { ListingLink(match.value, it.address()) }
    }

/** [text] without [link] and the blank lines it leaves behind. */
fun withoutListingLink(
    text: String,
    link: ListingLink,
): String {
    val at = text.indexOf(link.link)
    if (at < 0) return text
    val before = text.substring(0, at).trimEnd()
    val after = text.substring(at + link.link.length).trimStart()
    return listOf(before, after).filter { it.isNotEmpty() }.joinToString("\n\n")
}
