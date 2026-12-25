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
package com.vitorpamplona.agents

/**
 * An image sent with a prompt, as the Messages API takes it: base64 data and its media type.
 * [name] is for the host to show; it is not sent. Reading and shrinking a file or a screenshot is
 * desktop-only: `ImageInput.fromFile` and `ImageInput.fromImage` in `ImageFiles.kt` (jvmMain).
 */
class ImageInput(
    val name: String,
    val mediaType: String,
    val base64: String,
) {
    companion object {
        /** The API refuses an image over 5 MB of base64; this many bytes stay under it. */
        const val MAX_BYTES = 3_750_000

        /** The longest side the API takes; past it the image is refused. */
        const val MAX_SIDE = 8_000

        /**
         * The longest side worth sending: the API scales anything larger down to about this
         * before the model sees it, so a shrunk image loses nothing.
         */
        const val SHRINK_TO = 1_568

        val EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp")

        /** The media type from the file's first bytes, or null for anything else. */
        fun mediaTypeOf(bytes: ByteArray): String? {
            fun starts(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
            return when {
                starts(0x89, 0x50, 0x4E, 0x47) -> "image/png"
                starts(0xFF, 0xD8, 0xFF) -> "image/jpeg"
                starts(0x47, 0x49, 0x46, 0x38) -> "image/gif"
                bytes.size >= 12 && starts(0x52, 0x49, 0x46, 0x46) && bytes.decodeToString(8, 12) == "WEBP" -> "image/webp"
                else -> null
            }
        }
    }
}
