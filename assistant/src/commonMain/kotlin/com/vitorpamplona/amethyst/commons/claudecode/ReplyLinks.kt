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
package com.vitorpamplona.amethyst.commons.claudecode

/**
 * The assistant's replies, made ready for the app's Nostr-aware Markdown: a bare `npub1…`,
 * `nprofile1…`, `note1…`, `nevent1…` or `naddr1…` gets its `nostr:` scheme, so the reply shows the
 * person's name or the note, linked, as a note would. Code (fenced or inline) and references already
 * in a link or a URL are left as written.
 */
object ReplyLinks {
    /** A bech32 reference standing on its own: not right after a letter, digit, `:`, `/`, `=`, `@` or `_`. */
    private val BARE = Regex("(?<![A-Za-z0-9:/=@_])((?:npub|nprofile|note|nevent|naddr)1[02-9ac-hj-np-z]{6,})")

    /** Fenced code blocks and inline code spans, which keep every character. */
    private val CODE = Regex("```[\\s\\S]*?(?:```|$)|`[^`\\n]*`")

    fun linked(text: String): String {
        if (!text.contains("1")) return text
        val out = StringBuilder(text.length + 16)
        var at = 0
        CODE.findAll(text).forEach { code ->
            out.append(prefixed(text.substring(at, code.range.first)))
            out.append(code.value)
            at = code.range.last + 1
        }
        out.append(prefixed(text.substring(at)))
        return out.toString()
    }

    private fun prefixed(text: String): String = BARE.replace(text) { "nostr:" + it.groupValues[1] }
}
