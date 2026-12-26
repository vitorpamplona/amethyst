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
package com.vitorpamplona.amethyst.commons.ui

import kotlin.io.encoding.Base64

/**
 * The strings of one language by key, read from the files compose-resources compiles each
 * `strings.xml` into (`values-xx/strings.commonMain.cvr`): one `string|key|base64` line each. A
 * later file wins, so pass the default, the language and the region in that order. Plurals and arrays
 * are left out, and a file that isn't one of these (a host's error page) adds nothing.
 */
class CompiledStrings(
    files: List<ByteArray>,
) {
    private val encoded = HashMap<String, String>()

    init {
        for (file in files) {
            val lines = file.decodeToString()
            if (!lines.startsWith(HEADER)) continue
            for (line in lines.lineSequence()) {
                if (!line.startsWith(STRING)) continue
                val end = line.indexOf('|', STRING.length)
                if (end > 0) encoded[line.substring(STRING.length, end)] = line.substring(end + 1)
            }
        }
    }

    val isEmpty: Boolean get() = encoded.isEmpty()

    /** Decoded on each call: [stringRes] keeps what it shows. */
    operator fun get(key: String): String? = encoded[key]?.let { Base64.decode(it).decodeToString() }

    private companion object {
        const val HEADER = "version:0"
        const val STRING = "string|"
    }
}
