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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.preview

/**
 * Decodes with the browser's `TextDecoder`, which knows every charset of the web's Encoding Standard
 * (UTF-8, UTF-16, the ISO-8859 and Windows families, the Chinese, Japanese and Korean ones). It has no
 * UTF-32, so that falls back to UTF-8, as any unknown name does.
 */
actual fun decodeBytes(
    bytes: ByteArray,
    charsetName: String?,
): String {
    if (bytes.isEmpty()) return ""
    val label = charsetName?.let { decoderLabel(it, bytes) } ?: return bytes.decodeToString()
    // Kotlin decodes UTF-8 itself: no copy into JavaScript.
    if (label.equals("utf-8", ignoreCase = true) || !hasDecoder(label)) return bytes.decodeToString()

    val copy = newByteArray(bytes.size)
    for (i in bytes.indices) setByte(copy, i, bytes[i])
    return decodeWith(label, copy) ?: bytes.decodeToString()
}

actual fun isSupportedCharset(charsetName: String): Boolean = hasDecoder(decoderLabel(charsetName, ByteArray(0)))

/**
 * The `TextDecoder` label for [charsetName]. Only a bare UTF-16 differs from Java's reading: the
 * byte order mark decides and big-endian is the default, where a browser takes it for little-endian.
 */
private fun decoderLabel(
    charsetName: String,
    bytes: ByteArray,
): String {
    val name = charsetName.trim()
    return when (name.uppercase()) {
        "UTF-16", "UTF16" -> if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) "utf-16le" else "utf-16be"
        else -> name
    }
}

@Suppress("UNUSED_PARAMETER")
private fun hasDecoder(label: String): Boolean = js("{ try { new TextDecoder(label); return true; } catch (e) { return false; } }")

@Suppress("UNUSED_PARAMETER")
private fun decodeWith(
    label: String,
    bytes: JsAny,
): String? = js("{ try { return new TextDecoder(label).decode(bytes); } catch (e) { return null; } }")

@Suppress("UNUSED_PARAMETER")
private fun newByteArray(size: Int): JsAny = js("new Uint8Array(size)")

@Suppress("UNUSED_PARAMETER")
private fun setByte(
    bytes: JsAny,
    index: Int,
    value: Byte,
): Unit = js("{ bytes[index] = value; }")
