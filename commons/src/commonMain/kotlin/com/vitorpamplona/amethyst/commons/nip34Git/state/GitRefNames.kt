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
package com.vitorpamplona.amethyst.commons.nip34Git.state

import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag

/** Branch and tag names a person typed or an event carried. */
object GitRefNames {
    private val NAME = Regex("[A-Za-z0-9_][A-Za-z0-9_./+-]*")

    /** [name] without its `refs/heads/` or `refs/tags/`, or null for one git refuses or a shell or a URL could misread. */
    fun shortOrNull(name: String): String? {
        val short = name.removePrefix(RefTag.PREFIX_HEADS).removePrefix(RefTag.PREFIX_TAGS)
        val ok = NAME.matches(short) && ".." !in short && "//" !in short && !short.endsWith("/") && !short.endsWith(".") && !short.endsWith(".lock") && "/." !in short
        return if (ok) short else null
    }
}
