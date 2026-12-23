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
package com.vitorpamplona.amethyst.commons.service.http

import com.vitorpamplona.crypto.random.RandomInstance
import okio.Buffer
import okio.Source
import okio.Timeout

/**
 * A `multipart/form-data` body (RFC 7578) of text [fields] and one [file] part, streamed: the file
 * is read from [HttpBody.open] between the parts' headers, never held whole. Its progress is the
 * file's own ([HttpBody.onProgress]).
 */
object MultipartForm {
    fun of(
        fields: List<Pair<String, String>>,
        fileField: String,
        fileName: String,
        file: HttpBody,
        boundary: String = "amethyst-" + RandomInstance.randomChars(24),
    ): HttpBody {
        val prefix =
            buildString {
                fields.forEach { (name, value) ->
                    append("--").append(boundary).append(CRLF)
                    append("Content-Disposition: form-data; name=\"")
                        .append(quote(name))
                        .append('"')
                        .append(CRLF)
                        .append(CRLF)
                    append(value).append(CRLF)
                }
                append("--").append(boundary).append(CRLF)
                append("Content-Disposition: form-data; name=\"")
                    .append(quote(fileField))
                    .append("\"; filename=\"")
                    .append(quote(fileName))
                    .append('"')
                    .append(CRLF)
                file.contentType?.let { append("Content-Type: ").append(it).append(CRLF) }
                append("Content-Length: ").append(file.length).append(CRLF)
                append(CRLF)
            }.encodeToByteArray()
        val suffix = "$CRLF--$boundary--$CRLF".encodeToByteArray()
        return HttpBody("multipart/form-data; boundary=$boundary", prefix.size + file.length + suffix.size) {
            Concatenated(listOf({ Buffer().write(prefix) }, { file.openCounting() }, { Buffer().write(suffix) }))
        }
    }

    private const val CRLF = "\r\n"

    private fun quote(value: String) = value.replace("\"", "%22").replace("\r", "%0D").replace("\n", "%0A")

    /** The sources [parts] open, one after the other, each opened when the last one ends. */
    private class Concatenated(
        private val parts: List<() -> Source>,
    ) : Source {
        private var index = 0
        private var current: Source? = null

        override fun read(
            sink: Buffer,
            byteCount: Long,
        ): Long {
            while (index < parts.size) {
                val source = current ?: parts[index]().also { current = it }
                val read = source.read(sink, byteCount)
                if (read != -1L) return read
                source.close()
                current = null
                index++
            }
            return -1L
        }

        override fun timeout(): Timeout = Timeout.NONE

        override fun close() {
            current?.close()
            current = null
            index = parts.size
        }
    }
}
