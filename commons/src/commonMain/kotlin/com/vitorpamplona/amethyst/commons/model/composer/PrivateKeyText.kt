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
package com.vitorpamplona.amethyst.commons.model.composer

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.Nip01Crypto
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip19Bech32.bech32.bechToBytes
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import kotlinx.coroutines.CancellationException

/** Finds `nsec1…` private keys pasted into a text that is about to be signed. */
object PrivateKeyText {
    /** `nsec1` codes are this long, all of them. */
    private const val KEY_LENGTH = 63
    private const val PREFIX = "nsec1"

    /** The `npub1…` of a valid `nsec1…`, or null. Says nothing of a bad one: it may be a mistyped key. */
    fun npubOf(nsec: String): String? {
        if (nsec.length != KEY_LENGTH) return null
        return try {
            Nip01Crypto.pubKeyCreate(nsec.bechToBytes()).toNpub()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** [text] with every valid `nsec1…`, wherever it is, replaced by its `npub1…`; the same instance when there is none. */
    fun withPublicKeys(text: String): String {
        var at = text.indexOf(PREFIX, ignoreCase = true)
        if (at < 0) return text
        val clean = StringBuilder(text.length)
        var copied = 0
        while (at >= 0) {
            val end = at + KEY_LENGTH
            val npub = if (end <= text.length) npubOf(text.substring(at, end)) else null
            if (npub != null) {
                clean.append(text, copied, at).append(npub)
                copied = end
            }
            at = text.indexOf(PREFIX, if (npub != null) end else at + PREFIX.length, ignoreCase = true)
        }
        return if (copied == 0) text else clean.append(text, copied, text.length).toString()
    }
}

/**
 * This template with every private key in its content and tags (a title, a content warning, a poll
 * option, a tag added by hand) replaced by its public key: the last step before signing, so that no
 * field can be forgotten.
 */
fun <T : Event> EventTemplate<T>.withoutPrivateKeys(): EventTemplate<T> {
    val cleanContent = PrivateKeyText.withPublicKeys(content)
    var changed = cleanContent !== content
    val cleanTags =
        Array(tags.size) { index ->
            val tag = tags[index]
            if (tag.none { it.contains("nsec1", ignoreCase = true) }) {
                tag
            } else {
                changed = true
                Array(tag.size) { PrivateKeyText.withPublicKeys(tag[it]) }
            }
        }
    return if (changed) EventTemplate(createdAt, kind, cleanTags, cleanContent) else this
}
